package com.example.llama

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {
    private lateinit var sourceSpinner: Spinner
    private lateinit var targetSpinner: Spinner
    private lateinit var sourceInput: EditText
    private lateinit var outputText: TextView
    private lateinit var statusText: TextView
    private lateinit var translateButton: Button
    private var tts: TextToSpeech? = null
    private var conversationMode = false
    private var conversationSource = 0
    private var conversationTarget = 3
    private var aiEndpoint: String = ""

    private data class Language(val label: String, val code: String, val locale: String)
    private val languages = listOf(
        Language("中文（简体）", "zh-CN", "zh-CN"),
        Language("中文（繁体）", "zh-TW", "zh-TW"),
        Language("英语", "en", "en-US"),
        Language("巴西葡萄牙语", "pt-BR", "pt-BR"),
        Language("欧洲葡萄牙语", "pt-PT", "pt-PT"),
        Language("西班牙语", "es", "es-ES"),
        Language("法语", "fr", "fr-FR"),
        Language("德语", "de", "de-DE"),
        Language("意大利语", "it", "it-IT"),
        Language("日语", "ja", "ja-JP"),
        Language("韩语", "ko", "ko-KR"),
        Language("俄语", "ru", "ru-RU"),
        Language("阿拉伯语", "ar", "ar-SA"),
        Language("印地语", "hi", "hi-IN"),
        Language("泰语", "th", "th-TH"),
        Language("越南语", "vi", "vi-VN"),
        Language("印尼语", "id", "id-ID"),
        Language("土耳其语", "tr", "tr-TR"),
        Language("荷兰语", "nl", "nl-NL"),
        Language("波兰语", "pl", "pl-PL")
    )

    private val speechResult = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                if (conversationMode) translateConversationTurn(spoken) else sourceInput.setText(spoken)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        aiEndpoint = getSharedPreferences("github_translate", MODE_PRIVATE).getString("ai_endpoint", "").orEmpty()
        findViewById<Button>(R.id.navHome).setOnClickListener { showPage(R.id.pageHome) }
        findViewById<Button>(R.id.navText).setOnClickListener { showPage(R.id.pageText) }
        findViewById<Button>(R.id.navConversation).setOnClickListener { showPage(R.id.pageConversation) }
        findViewById<Button>(R.id.navPhoto).setOnClickListener { showPage(R.id.pagePhoto) }
        findViewById<Button>(R.id.aiSettingsButton).setOnClickListener { configureAiEndpoint() }
        sourceSpinner = findViewById(R.id.sourceSpinner)
        targetSpinner = findViewById(R.id.targetSpinner)
        sourceInput = findViewById(R.id.sourceInput)
        outputText = findViewById(R.id.outputText)
        statusText = findViewById(R.id.modelStatus)
        translateButton = findViewById(R.id.translateButton)
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, languages.map { it.label }).also {
            it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        sourceSpinner.adapter = adapter
        targetSpinner.adapter = adapter
        sourceSpinner.setSelection(0)
        targetSpinner.setSelection(3)
        translateButton.setOnClickListener { translate() }
        findViewById<Button>(R.id.listenButton).setOnClickListener { startSpeechInput() }
        findViewById<Button>(R.id.speakButton).setOnClickListener { speakTranslation() }
        findViewById<Button>(R.id.copyButton).setOnClickListener { copyResult() }
        findViewById<Button>(R.id.clearButton).setOnClickListener {
            sourceInput.text.clear()
            outputText.text = "翻译结果将在这里显示。"
        }
        findViewById<Button>(R.id.cameraButton).setOnClickListener { takePhotoForOcr() }
        findViewById<Button>(R.id.galleryButton).setOnClickListener { imagePicker.launch("image/*") }
        findViewById<Button>(R.id.chineseTalkButton).setOnClickListener {
            conversationMode = true; conversationSource = 0; conversationTarget = 3
            startConversationSpeech(0)
        }
        findViewById<Button>(R.id.portugueseTalkButton).setOnClickListener {
            conversationMode = true; conversationSource = 3; conversationTarget = 0
            startConversationSpeech(3)
        }
        findViewById<Button>(R.id.stopConversationButton).setOnClickListener {
            conversationMode = false; statusText.text = "已退出对话翻译模式。"
        }
        tts = TextToSpeech(this, this)
        statusText.text = if (aiEndpoint.isBlank()) "轻量模式 · AI云端接口尚未配置" else "AI云端接口已配置 · 在线翻译"
        showPage(R.id.pageHome)
    }

    private fun translate() {
        val text = sourceInput.text.toString().trim()
        if (text.isEmpty()) { toast("请先输入要翻译的内容。"); return }
        val source = languages[sourceSpinner.selectedItemPosition]
        val target = languages[targetSpinner.selectedItemPosition]
        if (source.code == target.code) { toast("源语言和目标语言不能相同。"); return }
        translateButton.isEnabled = false
        statusText.text = "正在联网翻译…"
        outputText.text = ""
        lifecycleScope.launch {
            try {
                val translated = withContext(Dispatchers.IO) { translateText(text, source.code, target.code, "text") }
                outputText.text = translated
                statusText.text = "翻译完成（在线服务）。"
            } catch (e: Exception) {
                statusText.text = "翻译失败：" + (e.message ?: "请检查网络后重试")
            } finally { translateButton.isEnabled = true }
        }
    }


    private fun showPage(pageId: Int) {
        val pages = listOf(R.id.pageHome, R.id.pageText, R.id.pageConversation, R.id.pagePhoto)
        pages.forEach { findViewById<android.view.View>(it).visibility = if (it == pageId) android.view.View.VISIBLE else android.view.View.GONE }
        findViewById<Button>(R.id.navHome).isSelected = pageId == R.id.pageHome
        findViewById<Button>(R.id.navText).isSelected = pageId == R.id.pageText
        findViewById<Button>(R.id.navConversation).isSelected = pageId == R.id.pageConversation
        findViewById<Button>(R.id.navPhoto).isSelected = pageId == R.id.pagePhoto
    }

    private fun configureAiEndpoint() {
        val input = EditText(this).apply {
            setSingleLine(true)
            hint = "https://你的安全AI接口地址/translate"
            setText(aiEndpoint)
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("配置云端 AI")
            .setMessage("填写你自己的安全代理接口地址。AI 服务密钥应保存在服务器端，不要填写或嵌入 APK。接口接收 text、source、target、mode，返回 translation。")
            .setView(input)
            .setNegativeButton("取消", null)
            .setNeutralButton("清除") { _, _ ->
                aiEndpoint = ""
                getSharedPreferences("github_translate", MODE_PRIVATE).edit().remove("ai_endpoint").apply()
                statusText.text = "AI接口未配置，使用基础在线翻译。"
            }
            .setPositiveButton("保存") { _, _ ->
                val value = input.text.toString().trim()
                if (value.startsWith("https://")) {
                    aiEndpoint = value
                    getSharedPreferences("github_translate", MODE_PRIVATE).edit().putString("ai_endpoint", value).apply()
                    statusText.text = "AI云端接口已保存。"
                } else toast("请填写有效的 HTTPS 接口地址。")
            }.show()
    }

    private fun translateText(text: String, source: String, target: String, mode: String): String {
        if (aiEndpoint.isBlank()) return requestTranslation(text, source, target)
        val connection = (URL(aiEndpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 12000
            readTimeout = 30000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        try {
            val payload = JSONObject().put("text", text).put("source", source)
                .put("target", target).put("mode", mode).toString()
            connection.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            if (code !in 200..299) throw IllegalStateException("AI接口 HTTP $code")
            val result = JSONObject(body).optString("translation")
            if (result.isBlank()) throw IllegalStateException("AI接口没有返回 translation 字段")
            return result
        } finally { connection.disconnect() }
    }

    private fun requestTranslation(text: String, source: String, target: String): String {
        val query = URLEncoder.encode(text, "UTF-8")
        val pair = URLEncoder.encode("$source|$target", "UTF-8")
        val connection = (URL("https://api.mymemory.translated.net/get?q=$query&langpair=$pair").openConnection() as HttpURLConnection).apply {
            connectTimeout = 12000
            readTimeout = 20000
            setRequestProperty("User-Agent", "PortuBridge-Android/2.0")
        }
        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            if (code !in 200..299) throw IllegalStateException("在线服务 HTTP $code")
            val json = JSONObject(body)
            if (json.optInt("responseStatus", 200) != 200) {
                throw IllegalStateException(json.optString("responseDetails", "在线翻译服务暂不可用"))
            }
            val result = json.optJSONObject("responseData")?.optString("translatedText").orEmpty()
            if (result.isBlank()) throw IllegalStateException("服务没有返回译文")
            return result
        } finally { connection.disconnect() }
    }

    private fun startSpeechInput() {
        val language = languages[sourceSpinner.selectedItemPosition]
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, language.locale)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, language.locale)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "请开始说话")
        }
        try { speechResult.launch(intent) } catch (_: Exception) { toast("手机没有可用的语音识别服务。") }
    }


    private val cameraResult = registerForActivityResult(ActivityResultContracts.TakePicturePreview()) { bitmap ->
        if (bitmap != null) recognizeImage(InputImage.fromBitmap(bitmap, 0))
    }
    private val imagePicker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) try { recognizeImage(InputImage.fromFilePath(this, uri)) }
        catch (e: Exception) { toast("无法读取图片：" + (e.message ?: "未知错误")) }
    }
    private fun takePhotoForOcr() {
        try { cameraResult.launch(null) } catch (_: Exception) { toast("无法启动相机。") }
    }
    private fun recognizeImage(image: InputImage) {
        statusText.text = "正在识别图片文字…"
        val latin = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val chinese = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        latin.process(image).addOnSuccessListener { latinResult ->
            chinese.process(image).addOnSuccessListener { chineseResult ->
                val text = chineseResult.text.ifBlank { latinResult.text }
                if (text.isBlank()) statusText.text = "没有识别到文字，请换一张清晰图片。"
                else { sourceInput.setText(text); statusText.text = "图片识别完成，请检查文字后点击开始翻译。"; showPage(R.id.pageText) }
                latin.close(); chinese.close()
            }.addOnFailureListener { e ->
                sourceInput.setText(latinResult.text)
                statusText.text = if (latinResult.text.isBlank()) "图片识别失败：" + (e.message ?: "") else "已完成基础文字识别。"
                latin.close(); chinese.close()
            }
        }.addOnFailureListener { e ->
            statusText.text = "图片识别失败：" + (e.message ?: "请重试")
            latin.close(); chinese.close()
        }
    }
    private fun startConversationSpeech(sourceIndex: Int) {
        val language = languages[sourceIndex]
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, language.locale)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, language.locale)
            putExtra(RecognizerIntent.EXTRA_PROMPT, if (sourceIndex == 0) "请说中文" else "Fale em português")
        }
        statusText.text = if (sourceIndex == 0) "对话模式：请说中文…" else "Modo conversa: fale português…"
        try { speechResult.launch(intent) } catch (_: Exception) { toast("手机没有可用的语音识别服务。") }
    }
    private fun translateConversationTurn(spoken: String) {
        val source = languages[conversationSource]
        val target = languages[conversationTarget]
        statusText.text = "正在翻译对话…"
        sourceInput.setText(spoken)
        lifecycleScope.launch {
            try {
                val translated = withContext(Dispatchers.IO) { translateText(spoken, source.code, target.code, "conversation") }
                outputText.text = translated
                findViewById<TextView>(R.id.conversationOutput).text = translated
                statusText.text = "翻译完成。请让对方点击另一种语言按钮继续。"
                val result = tts?.setLanguage(Locale.forLanguageTag(target.locale))
                if (result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED)
                    tts?.speak(translated, TextToSpeech.QUEUE_FLUSH, null, "conversation-turn")
            } catch (e: Exception) { statusText.text = "对话翻译失败：" + (e.message ?: "请检查网络") }
        }
    }

    private fun speakTranslation() {
        val text = outputText.text.toString()
        if (text.isBlank() || text == "翻译结果将在这里显示。") { toast("请先翻译一段文字。"); return }
        val locale = Locale.forLanguageTag(languages[targetSpinner.selectedItemPosition].locale)
        val result = tts?.setLanguage(locale)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            toast("手机语音引擎暂不支持该语言，请安装对应语音数据。")
            return
        }
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "portubridge-result")
    }

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) statusText.text = "系统语音播报不可用，请检查手机 TTS 设置。"
    }

    private fun copyResult() {
        val result = outputText.text.toString()
        if (result.isBlank() || result == "翻译结果将在这里显示。") { toast("目前没有可复制的翻译结果。"); return }
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("PortuBridge translation", result))
        toast("翻译结果已复制。")
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}
