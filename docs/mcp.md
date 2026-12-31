# MCP 服务器：让通用 AI 助手使用 OnyxFit

> 状态：已实现。用户在 App 的「我 → 连接 AI 助手」里生成令牌，然后在 Claude Code、Claude 桌面版或 Cursor 里使用。
> 网页版 claude.ai 和 ChatGPT 的连接器需要 OAuth，尚未支持。

## 1. 为什么做

我们不和通用助手比聊天（见 [product-strategy.md](product-strategy.md)）。既然用户本来就在用它们，就让它们成为 OnyxFit 的另一个入口：

- **助手负责听懂**："中午吃了碗牛肉面""卧推 60 公斤 8 次 3 组"。
- **OnyxFit 负责对**：计划状态、营养计算、下次重量、偏离修复、撤销，都由后端的确定性引擎完成。

这也正好说明了产品的边界：换掉前面的模型，计划和数据仍然在，仍然准。

## 2. 架构

```
Claude / Cursor ──POST /api/mcp（Bearer ofx_…）──▶ AgentTokenFilter ──▶ McpResource ──▶ McpService
                                                                                        │
                                       ┌────────────────────────────────────────────────┤
                                 CoachTools（App 内教练的同一套工具）   CoachService（确认 / 取消 / 撤销）   TrainingService（逐组记录）
```

- **协议**：Streamable HTTP，无状态。每个 JSON-RPC 请求回一个 JSON，没有会话，也没有 SSE。
  支持 `2025-06-18`、`2025-03-26`、`2024-11-05`；实现 `initialize`、`ping`、`tools/list`、`tools/call`。
- **复用而不是重写**：和 App 内教练共用校验、提案、确认、撤销。新增的只有协议层和参数整理
  （"昨天"、"Friday"、磅、斤、英寸、尺 → 日期、公斤、厘米）。
- **不经过我们的教练模型**：对话由用户自己的助手完成。只有 `log_food` 和 `swap_meal` 会调用我们的模型。

## 3. 工具（21 个）

| 类型 | 工具 | 行为 |
|---|---|---|
| 读 | `get_today` `get_week_plan` `get_progress` `explain_plan` `get_meal` `get_profile` | 只读（`readOnlyHint`） |
| 记录 | `log_checkin` `log_food` `log_sets` `finish_workout` `remember` `forget` | 立即生效。返回 `changeId` 的可以用 `undo_change` 撤销；和上次体重差太多时要先确认 |
| 改计划 | `swap_meal` `rebalance_today` `set_week_constraint` `adjust_today` `set_equipment` `update_preferences` | 只生成**提案**，`confirm_change` 之后才生效 |
| 处理提案 | `confirm_change` `cancel_change` `undo_change` | 只能操作自己的改动 |

Pro 功能（`rebalance_today`，以及 `adjust_today` 的时间和器械）和 App 内同一条规则；因疼痛避开关节始终免费。

## 4. 安全

- **令牌**：`ofx_` + 40 位随机字符。只存 SHA-256，明文只显示一次；每人最多 5 个，可随时撤销；删号时一并删除。
- **权限隔离**：令牌只对 `/api/mcp` 有效，不能访问账号、邮箱、密码、订阅接口；反过来，App 的登录令牌也不能用在 `/api/mcp`。
- **限额**：每人每天 500 次调用，其中会用到我们模型的 40 次。计数在内存里，重启清零；多实例部署时要换成共享存储。
- **信任边界，要说清楚的一点**：服务器能保证"改计划必须先提案再确认"，但**无法验证用户真的点了头**，
  因为 `confirm_change` 也是助手调用的。防线有三道：工具说明要求先征得同意；助手自己的工具授权弹窗；改动可以撤销。
- **数据去向**：连接后，用户的计划和记录会进入他所选助手的对话里，受那家服务的隐私条款约束。

## 5. 连接方法

App 里的页面会直接生成填好令牌的配置。

<img src="img/connect.png" width="300" alt="连接 AI 助手页面">

Claude Code：

```bash
claude mcp add --transport http onyxfit https://<后端域名>/api/mcp --header "Authorization: Bearer ofx_…"
```

Cursor（`~/.cursor/mcp.json`）：

```json
{ "mcpServers": { "onyxfit": { "url": "https://<后端域名>/api/mcp", "headers": { "Authorization": "Bearer ofx_…" } } } }
```

Claude 桌面版通过 `npx mcp-remote` 转接（需要 Node.js），配置见 App 页面。

## 6. 测试

- `McpIT`（10 个）：令牌生命周期和隔离、协议握手、读取、单位换算、提案与确认、撤销、Pro 门控、逐组记录、删号。
- `McpServiceTest`（6 个）：日期、计划周、单位、参数整理、每日限额、工具定义。
- 用官方 MCP Python SDK（2.4.0）的客户端连本地后端，跑通了握手、列工具、调用和错误返回。
- **还没做**：在 Claude Code、Claude 桌面版、Cursor 里各实际连一次（要等后端部署）；以及"外部助手选对工具"的评测。

## 7. 下一步

1. OAuth 2.1（授权码 + PKCE + 动态客户端注册），支持 claude.ai 和 ChatGPT 的一键连接。
2. 用现有教练评测集的说法，测外部模型对这 21 个工具的选择准确率。
3. 令牌分级：只读 / 可记录 / 可改计划。
