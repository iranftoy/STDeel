# 思谛 STDeel

0.11.0 的 Android 和桌面客户端使用 Kotlin Multiplatform 与 Compose。主工程位于 [kmp](kmp)，构建步骤见 [docs/BUILD.md](docs/BUILD.md)。旧版 Dart 源码保留用于核对数据契约和回归测试。

默认使用 Material 3。在「设置 → 外观」中可开启液态玻璃。没有配置模型时，可以点首页方程离线试用。联网解题请在「设置 → 模型配置」填入可信的兼容 OpenAI 的 HTTPS 接口，处理图片时需要开启模型的图片识别能力。

Android 本地使用 `qa` 构建，与正式版隔离。导入备份会合并数据并按用户名尝试绑定账号，导出的 JSON 包含模型 API 密钥，请勿公开分享。
