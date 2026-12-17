# GitHub翻译云端 AI 代理

此 Worker 为 Android 应用提供轻量的 HTTPS AI 翻译接口。AI 服务密钥只保存在 Worker Secrets 中，不写入 APK。

## 配置
在 Cloudflare Workers 创建 Worker，将 `worker.js` 内容部署，然后设置以下环境变量/Secrets：

- `AI_BASE_URL`：OpenAI 兼容服务的 API 根地址（例如服务商提供的兼容 API 根地址）
- `AI_API_KEY`：服务商 API 密钥（使用 Secret）
- `AI_MODEL`：服务商提供的模型名称

Worker 会调用 `{AI_BASE_URL}/v1/chat/completions`。

## App 配置
部署后，复制 Worker 的 HTTPS 地址，在 GitHub翻译首页点击“云端 AI 设置”，填写：
`https://你的-worker域名/translate`

## 请求与响应
POST JSON:
```json
{"text":"你好","source":"zh-CN","target":"pt-BR","mode":"text"}
```
响应 JSON:
```json
{"translation":"Olá"}
```

支持的 mode：`text`、`conversation`。图片 OCR 在手机端识别后复用同一翻译接口。请在服务商控制台查看计费、速率限制和数据处理政策。
