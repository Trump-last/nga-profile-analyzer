# NGA Profile Analyzer

面向 Android 的 NGA 用户公开言论画像工具。通过 UID、用户名或官方 NGA 个人主页悬浮入口采集主题与回复，并使用用户配置的 OpenAI 兼容模型生成行为画像。

## 下载

- [GitHub Releases](https://github.com/Trump-last/nga-profile-analyzer/releases)
- [下载 0.5.0-debug APK](https://github.com/Trump-last/nga-profile-analyzer/releases/download/v0.5.0-debug/NgaProfileAnalyzer-v0.5.0-debug.apk)

当前安装包为 debug 构建，支持 Android 6.0 及以上版本。

## 功能

- 支持输入 NGA UID 或完整用户名。
- 在官方 NGA 个人主页通过悬浮按钮识别 UID，支持本地中文 OCR。
- 分别采集和统计主题与回复，分析近期主题峰值、持续参与、版面活动和内容模式。
- 使用 OpenAI 兼容接口，支持手动配置 API 地址、API Key、自动获取模型列表和连接测试。
- 输出发帖员、疑似发帖员/串子、普通用户或样本不足，并提供定性判断依据。
- 支持 NGA 服务繁忙退避重试、从失败页继续和分析结果一键复制。

画像结果仅基于当前可见样本，用于辅助判断，不代表完整历史或用户的现实身份。

## 使用

1. 在 App 内完成 NGA 登录。
2. 在“LLM 设置”中填写 API 地址和 API Key，获取模型列表并验证连接。
3. 输入 UID 或用户名并开始分析；也可以在启用无障碍服务后，通过官方 NGA 个人主页的悬浮入口发起分析。
4. 查看分类与判断依据，需要时点击“复制结果”。

悬浮识别仅针对受支持的官方 NGA 个人主页，不会自动点击、滚动或持续截屏。

## 构建

环境要求：

- JDK 17
- Android SDK 34
- 本地可用的 Android SDK 路径，通过 `ANDROID_HOME` 或 `local.properties` 配置

```bash
git clone git@github.com:Trump-last/nga-profile-analyzer.git
cd nga-profile-analyzer
./gradlew assembleDebug
```

构建产物：

```text
app/build/outputs/apk/debug/app-debug.apk
```

运行 Lint：

```bash
./gradlew lint
```

环境工具、SDK、构建缓存、`local.properties`、签名文件和 API 配置均不提交到仓库。

## 隐私与数据边界

- NGA 登录会话仅用于 NGA 请求，不发送给模型后端。
- LLM API Key 仅用于用户配置的 OpenAI 兼容后端。
- 悬浮识别优先读取无障碍文字；需要截图时，仅处理 NGA 窗口顶部约三分之一区域。
- 原始截图和裁剪图即用即弃，不持久化，也不上传至 LLM。
- 发送给模型的内容仅包括分析所需的用户资料、公开言论样本和统计指标。

## 项目文档

- [画像提示词与分类规则](画像.md)
- [OpenSpec 能力规格](openspec/specs/)
- [历史变更设计记录](openspec/changes/archive/)

## 许可证

本项目使用 [Apache License 2.0](LICENSE)。
