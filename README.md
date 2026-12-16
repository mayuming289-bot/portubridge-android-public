# 葡桥 PortuBridge（Android）

面向中文、巴西葡萄牙语（pt-BR）和欧洲葡萄牙语（pt-PT）的本地翻译应用。

## 当前功能目标

- Android 原生中文界面。
- 语言方向可选：简体中文、巴西葡萄牙语、欧洲葡萄牙语。
- 使用 GGUF 模型在本机推理；翻译文本不发送到翻译服务器。
- 首次可在应用内下载 Qwen3-4B-Instruct-2507 Q4_K_M 模型（约 2.5GB），也可导入已有 GGUF 文件。
- 模型下载并加载完成后，可断网翻译。
- 手机端操作包括输入、翻译、复制结果、清空文本和切换语言方向。

## 设备和空间要求

- Android 13 / API 33 或更高。
- 构建目标包含 arm64-v8a 与 x86_64，重点面向 arm64 安卓手机。
- 建议预留至少 4GB 可用空间。首次下载模型需要网络。
- 12GB RAM 手机是本项目主要测试目标；实际速度、发热与内存表现仍须真机验证。

## 获取 APK

每次提交 main 分支后，GitHub Actions 自动编译 Debug APK：

1. 打开本仓库的 Actions（操作）页面。
2. 选择 “Build PortuBridge APK”。
3. 打开最新运行记录。
4. 在 Artifacts（构建产物）下载 `PortuBridge-debug-apk`。
5. 解压 ZIP 后安装 `PortuBridge-debug.apk`。

这是个人测试用 Debug APK，不是 Google Play 发布签名。

## 首次使用

1. 安装并打开葡桥。
2. 点击“下载翻译模型（约 2.5GB）”，等待下载和 SHA-256 校验完成。
3. 模型保存在应用私有目录。之后可直接离线使用。
4. 选择源语言和目标语言，输入文本并点击翻译。
5. 首次下载后，可开启飞行模式测试离线翻译。

模型文件：Qwen3-4B-Instruct-2507 Q4_K_M，约 2,497,280,480 字节。
模型文件镜像、文件大小和 SHA-256 信息：<https://huggingface.co/fzhnk/qwen3-4b-instruct-2507-gguf>。
该模型基于 Qwen3-4B-Instruct-2507，许可为 Apache-2.0。模型文件不打包进 APK。

## 构建方式

工作流检出本仓库，拉取固定版本的上游 `ggml-org/llama.cpp` Android 示例工程，将 `android-overlay/` 中的葡桥界面和构建配置覆盖进去，然后使用 Android SDK、NDK 与 CMake 编译。

- llama.cpp Android 示例：<https://github.com/ggml-org/llama.cpp/tree/master/examples/llama.android>
- 模型文件与校验信息：<https://huggingface.co/fzhnk/qwen3-4b-instruct-2507-gguf>

## 质量说明

pt-BR 与 pt-PT 使用不同的目标地区指令分别提示模型。模型本身不是声称分别针对巴西和葡萄牙地区专项微调的翻译模型；两种变体的最终质量仍需通过巴西和葡萄牙当地语料、母语者审校和目标手机实测。本项目不会把“支持葡萄牙语”误称为已经通过专业地区评测。
