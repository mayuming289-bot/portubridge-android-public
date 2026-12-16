package com.example.llama

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.arm.aichat.AiChat
import com.arm.aichat.InferenceEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

class MainActivity : AppCompatActivity() {
    private lateinit var sourceSpinner: Spinner
    private lateinit var targetSpinner: Spinner
    private lateinit var sourceInput: EditText
    private lateinit var outputText: TextView
    private lateinit var modelStatus: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var translateButton: Button
    private lateinit var downloadButton: Button
    private lateinit var pickButton: Button
    private lateinit var engine: InferenceEngine

    private var engineReady = false
    private var modelReady = false
    private var activeJob: Job? = null

    private val languages = listOf(
        "中文（简体）",
        "葡萄牙语（巴西，pt-BR）",
        "葡萄牙语（欧洲，pt-PT）"
    )

    private val modelFileName = "qwen3-4b-instruct-2507-q4_K_M.gguf"
    private val modelUrl =
        "https://huggingface.co/fzhnk/qwen3-4b-instruct-2507-gguf/resolve/main/qwen3-4b-instruct-2507-q4_K_M.gguf"
    private val expectedSha256 =
        "85e4a5b7b8ef0e48af0e8658f5aaab9c2324c76c1641493f4d1e25fce54b18b9"

    private val openModel = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let { importAndLoadModel(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        sourceSpinner = findViewById(R.id.sourceSpinner)
        targetSpinner = findViewById(R.id.targetSpinner)
        sourceInput = findViewById(R.id.sourceInput)
        outputText = findViewById(R.id.outputText)
        modelStatus = findViewById(R.id.modelStatus)
        progressBar = findViewById(R.id.progressBar)
        translateButton = findViewById(R.id.translateButton)
        downloadButton = findViewById(R.id.downloadButton)
        pickButton = findViewById(R.id.pickButton)

        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, languages).also {
            it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        sourceSpinner.adapter = adapter
        targetSpinner.adapter = adapter
        sourceSpinner.setSelection(0)
        targetSpinner.setSelection(1)

        translateButton.setOnClickListener { translateText() }
        downloadButton.setOnClickListener { downloadAndLoadModel() }
        pickButton.setOnClickListener { openModel.launch(arrayOf("*/*")) }
        findViewById<Button>(R.id.copyButton).setOnClickListener { copyResult() }
        findViewById<Button>(R.id.clearButton).setOnClickListener {
            sourceInput.text.clear()
            outputText.text = ""
        }

        initializeEngine()
    }

    private fun initializeEngine() {
        lifecycleScope.launch {
            try {
                engine = withContext(Dispatchers.IO) {
                    AiChat.getInferenceEngine(applicationContext)
                }
                engine.state.collect { state ->
                    when (state) {
                        is InferenceEngine.State.Initialized -> {
                            engineReady = true
                            setStatus("本地推理引擎已就绪。下载模型或选择已有 GGUF 文件即可开始。")
                            updateButtons()
                        }
                        is InferenceEngine.State.Initializing -> {
                            setStatus("正在初始化本地推理引擎…")
                        }
                        is InferenceEngine.State.LoadingModel -> {
                            setStatus("正在加载翻译模型，请稍候…")
                        }
                        is InferenceEngine.State.ModelReady -> {
                            engineReady = true
                            modelReady = true
                            setStatus("翻译模型已加载。现在可以离线翻译。")
                            updateButtons()
                        }
                        is InferenceEngine.State.Error -> {
                            modelReady = false
                            setStatus("引擎错误：" + (state.exception.message ?: "未知错误"))
                            updateButtons()
                        }
                        else -> Unit
                    }
                }
            } catch (e: Exception) {
                setStatus("初始化失败：" + (e.message ?: e.javaClass.simpleName))
            }
        }
    }

    private fun downloadAndLoadModel() {
        if (!engineReady) {
            toast("本地引擎还在初始化，请稍候。")
            return
        }
        activeJob?.cancel()
        activeJob = lifecycleScope.launch {
            setBusy(true)
            progressBar.visibility = View.VISIBLE
            progressBar.isIndeterminate = true
            try {
                setStatus("正在连接模型下载站点…首次下载约 2.5GB，请连接稳定的 Wi-Fi。")
                val file = downloadModel()
                setStatus("模型下载并校验完成，正在加载…")
                loadModel(file)
            } catch (e: Exception) {
                setStatus("模型下载或加载失败：" + (e.message ?: e.javaClass.simpleName))
                toast("操作失败：" + (e.message ?: "请重试"))
            } finally {
                progressBar.visibility = View.GONE
                setBusy(false)
            }
        }
    }

    private suspend fun downloadModel(): File = withContext(Dispatchers.IO) {
        val directory = File(filesDir, "models").apply { mkdirs() }
        val destination = File(directory, modelFileName)
        if (destination.exists() && destination.length() == 2497280480L) {
            setStatus("发现已下载模型，正在校验文件…")
            if (sha256(destination).equals(expectedSha256, ignoreCase = true)) {
                return@withContext destination
            }
            destination.delete()
        }

        val partial = File(directory, "$modelFileName.part")
        partial.delete()
        val connection = (URL(modelUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 30_000
            readTimeout = 120_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "PortuBridge-Android/1.0")
        }

        try {
            connection.connect()
            val code = connection.responseCode
            if (code !in 200..299) throw IOException("下载服务器返回 HTTP $code")
            val total = connection.contentLengthLong
            var downloaded = 0L
            var lastUpdate = 0L
            connection.inputStream.use { input ->
                FileOutputStream(partial).buffered(1024 * 1024).use { output ->
                    val buffer = ByteArray(1024 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        downloaded += count
                        val now = System.currentTimeMillis()
                        if (now - lastUpdate > 500) {
                            lastUpdate = now
                            val percent = if (total > 0) {
                                ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                            } else 0
                            withContext(Dispatchers.Main) {
                                progressBar.isIndeterminate = total <= 0
                                progressBar.progress = percent
                                val mb = downloaded / 1024 / 1024
                                val totalMb = if (total > 0) total / 1024 / 1024 else 0
                                setStatus(
                                    if (totalMb > 0) "正在下载模型：$mb / $totalMb MB（$percent%）"
                                    else "正在下载模型：已下载 $mb MB"
                                )
                            }
                        }
                    }
                }
            }
            if (downloaded != 2497280480L) {
                throw IOException("下载文件大小异常（$downloaded 字节），请检查网络后重试。")
            }
            withContext(Dispatchers.Main) {
                progressBar.isIndeterminate = true
                setStatus("下载完成，正在校验模型文件的 SHA-256…")
            }
            val actualHash = sha256(partial)
            if (!actualHash.equals(expectedSha256, ignoreCase = true)) {
                partial.delete()
                throw IOException("模型 SHA-256 校验失败，文件已删除，请重新下载。")
            }
            if (destination.exists()) destination.delete()
            if (!partial.renameTo(destination)) {
                partial.copyTo(destination, overwrite = true)
                partial.delete()
            }
            destination
        } finally {
            connection.disconnect()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered(1024 * 1024).use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(Locale.ROOT, it) }
    }

    private fun importAndLoadModel(uri: Uri) {
        if (!engineReady) {
            toast("本地引擎还在初始化，请稍候。")
            return
        }
        activeJob?.cancel()
        activeJob = lifecycleScope.launch {
            setBusy(true)
            try {
                setStatus("正在导入模型文件…")
                val model = withContext(Dispatchers.IO) {
                    val directory = File(filesDir, "models").apply { mkdirs() }
                    val destination = File(directory, "imported-model.gguf")
                    contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(destination).use { output -> input.copyTo(output) }
                    } ?: throw IOException("无法读取所选文件")
                    destination
                }
                loadModel(model)
            } catch (e: Exception) {
                setStatus("导入或加载失败：" + (e.message ?: e.javaClass.simpleName))
                toast("模型导入失败")
            } finally {
                setBusy(false)
            }
        }
    }

    private suspend fun loadModel(file: File) {
        withContext(Dispatchers.Main) {
            setStatus("正在加载模型。首次加载可能需要一两分钟…")
        }
        engine.loadModel(file.absolutePath)
        engine.setSystemPrompt(
            "You are PortuBridge, a professional Chinese-Portuguese translation engine. " +
                "Translate faithfully and naturally. Preserve names, numbers, punctuation, lists, and formatting. " +
                "Never add explanations, commentary, labels, or quotation marks. " +
                "Do not reveal reasoning or produce a thinking trace. Return only the translated text."
        )
        modelReady = true
        withContext(Dispatchers.Main) {
            setStatus("翻译模型已加载。现在可以离线翻译。")
            updateButtons()
        }
    }

    private fun translateText() {
        if (!modelReady) {
            toast("请先下载或导入并加载翻译模型。")
            return
        }
        val text = sourceInput.text.toString().trim()
        if (text.isEmpty()) {
            toast("请先输入要翻译的内容。")
            return
        }
        val sourceIndex = sourceSpinner.selectedItemPosition
        val targetIndex = targetSpinner.selectedItemPosition
        if (sourceIndex == targetIndex) {
            toast("源语言和目标语言不能相同。")
            return
        }

        val source = languageDescription(sourceIndex)
        val target = languageDescription(targetIndex)
        val prompt = """
            Translate the following text.
            Source language: $source
            Target language: $target
            Requirements:
            - Use the specified Portuguese regional variety exactly when Portuguese is the target.
            - For Brazilian Portuguese (pt-BR), use natural standard usage in Brazil; do not use Portugal-specific vocabulary or spelling.
            - For European Portuguese (pt-PT), use natural standard usage in Portugal; do not use Brazilian-specific vocabulary or spelling.
            - If translating into Simplified Chinese, use natural Simplified Chinese.
            - Preserve meaning, tone, names, dates, numbers and line breaks.
            - Output only the translation, with no explanation or analysis.

            Text to translate:
            $text
        """.trimIndent()

        activeJob?.cancel()
        activeJob = lifecycleScope.launch {
            translateButton.isEnabled = false
            outputText.text = ""
            setStatus("正在本机翻译…请稍候。")
            try {
                withContext(Dispatchers.Default) {
                    engine.sendUserPrompt(prompt, predictLength = 768).collect { token ->
                        withContext(Dispatchers.Main) { outputText.append(token) }
                    }
                }
                setStatus("翻译完成。文本只在本机处理。")
            } catch (e: Exception) {
                setStatus("翻译失败：" + (e.message ?: e.javaClass.simpleName))
            } finally {
                translateButton.isEnabled = modelReady
            }
        }
    }

    private fun languageDescription(index: Int): String = when (index) {
        0 -> "Simplified Chinese (zh-CN)"
        1 -> "Brazilian Portuguese (pt-BR), the standard variety used in Brazil"
        else -> "European Portuguese (pt-PT), the standard variety used in Portugal"
    }

    private fun copyResult() {
        val result = outputText.text.toString()
        if (result.isBlank() || result == "翻译结果将在这里显示。") {
            toast("目前没有可复制的翻译结果。")
            return
        }
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("PortuBridge translation", result))
        toast("翻译结果已复制。")
    }

    private fun updateButtons() {
        translateButton.isEnabled = modelReady
        downloadButton.isEnabled = engineReady && !modelReady
        pickButton.isEnabled = engineReady && !modelReady
    }

    private fun setBusy(busy: Boolean) {
        downloadButton.isEnabled = !busy && engineReady && !modelReady
        pickButton.isEnabled = !busy && engineReady && !modelReady
        translateButton.isEnabled = !busy && modelReady
    }

    private fun setStatus(message: String) {
        runOnUiThread { modelStatus.text = message }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    override fun onDestroy() {
        activeJob?.cancel()
        if (::engine.isInitialized) runCatching { engine.destroy() }
        super.onDestroy()
    }
}
