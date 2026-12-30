# 思谛 STDeel

0.11.2 的 Android 和桌面客户端使用 Kotlin Multiplatform 与 Compose。主工程位于 [kmp](kmp)，构建步骤见 [docs/BUILD.md](docs/BUILD.md)。旧版 Dart 源码保留用于核对数据契约和回归测试。

在「设置 → 模型配置」填入可信的兼容 OpenAI 的 HTTPS 接口并启用图文模型。首页拍照或从相册选图，完成裁切后会将图片发给启用的图文模型，自动进入解题结果页。同一张图片里的小题可以分别查看、重答和反馈。未配置时保留本次图片，配置完成后可回到结果页重试。

默认使用 Material 3。在「设置 → 界面与主题」中可开启手机液态玻璃底栏。导航手势、转场和界面布局参考并改编自 [QPlayer](https://github.com/TIMER-err/qplayer/tree/39a7e4634401dcfda54c98f0a06ae74b038e9893)，详见[署名与修改说明](kmp/shared/src/commonMain/resources/third-party/qplayer/NOTICE.txt)和 [Apache 2.0 许可](kmp/shared/src/commonMain/resources/third-party/qplayer/LICENSE.md)。

「模型配置」可分别设置解题和答案册识别顺序。识别答案册会把 PDF 页面或 DOCX、TXT 正文发送给启用的模型，核对结果后再确认入库。历史记录支持重答、详解和错题筛选，知识点页可按学科查看掌握度。

在「设置 → 账号与后端」中可设置公网和内网 HTTPS 地址，验证后保存。手动同步会上传未同步的解题记录，并处理已确认归属的删除请求。可在「设置 → 存储与缓存」查看启动核查结果和故障记录。

Android 本地使用 `qa` 构建，与正式版隔离。导入备份会合并数据并按用户名尝试绑定账号，导出的 JSON 包含模型 API 密钥，请勿公开分享。
