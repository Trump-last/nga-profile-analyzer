# Proposal

## Why

真机验证 UID `67351176` 时，已保存 NGA 会话和有效 LLM 配置的 App 在采集阶段收到 HTTP 503，未能进入模型分析。同时，已有会话的用户点击“NGA 登录 / 切换”会被旧 Cookie 立即判定为登录成功并返回主界面，无法刷新会话或更换账号。这两个问题共同阻断了可靠的真实数据采集。

## What Changes

- 区分首次登录、账号切换和退出登录；已有 Cookie 不再被当成本次登录成功，取消切换时保留原会话，新登录成功后才替换会话。
- 将 NGA 历史采集切换到 App 内 WebView 的登录会话和浏览器网络栈，使用与登录页同域的 `ngabbs.com` 地址并复用现有 JSON 解析，解决直接 HTTP 请求持续返回 503 的问题。
- 为采集失败补充主题/回复类型、页码和错误类别，区分登录失效、访问限制、限流、服务异常及响应格式异常。
- 对 HTTP 200 中的 NGA 业务错误继续执行正文检查，避免将错误页误当成有效样本。
- 增加基于 ADB 的真机回归步骤，覆盖登录切换、取消切换、会话失效和真实 UID 采集。

## Capabilities

### New Capabilities

- `nga-session`: 管理 NGA 首次登录、已有会话下的账号切换、会话替换和退出登录。
- `nga-history-collection`: 使用有效 NGA 会话采集指定 UID 的公开主题与回复，并提供可诊断的传输与解析结果。

### Modified Capabilities

无现有能力规格需要修改。

## Impact

- 影响 `LoginActivity`、`MainActivity`、`SecureStore`、`NgaClient` 和 `Http`，并新增 WebView 采集组件。
- 可能影响 NGA 域名、Cookie 和 User-Agent 的请求配置，不改变 OpenAI 兼容后端协议。
- 不引入新的第三方依赖；验证使用现有 Gradle、Android Lint 和 ADB 真机环境。
- 本次不调整行为分类定义、LLM 提示词结构或分析结果页面。
