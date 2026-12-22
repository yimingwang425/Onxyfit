# 订阅与付费墙

> 状态：已上线（默认**不强制**：`BILLING_ENFORCED=false` 时所有人都是 Pro，付费页显示"公测免费"）。
> 商店商品上架、RevenueCat 配好以后，把 `BILLING_ENFORCED` 改成 `true` 即开始收费。

## 1. 免费 / Pro 的边界

原则：**免费版要能完整地"按计划执行"**，否则用户留不下来，也就没人会升级；
**Pro 卖的是"计划自己保持正确"**——随使用时间积累、越用越准的那部分价值（见 product-strategy.md 的付费研究）。

| | 免费 | Pro |
|---|---|---|
| 个人计划（饮食 + 训练）、今日清单 | ✅ | ✅ |
| 饮食记录（拍照 / 文字）、训练逐组记录 | ✅ | ✅ |
| 动作指导、原创演示动图、摄像头动作检查 | ✅ | ✅ |
| 疼痛时避开关节（安全相关）、手动换动作 | ✅ | ✅ |
| 每周计划自适应（安全相关：热量过低、体重掉太快会被拉回） | ✅ | ✅ |
| 体重趋势、腰围、力量趋势 | ✅ | ✅ |
| **自动渐进**：下次重量 / 次数 / 进阶动作由引擎决定 | 重复上次（`pro_hold`），用户自己改重量 | ✅ |
| **一键修复**：吃多了重排一周饮食；时间不够 / 器械被占重排今天训练 | 可以看到修复预览，应用需 Pro | ✅ |
| **是否有效**：实测每日消耗（卡尔曼估计）和据此的判断 | 锁定，显示说明卡片 | ✅ |
| **每周回顾**：结论、个人规律、本周重点和进度 | ✅ | ✅ |
| **每周回顾里的原因**：没起效时，是吃得和计划不同还是计划要调 | 锁定；减重过快时除外（安全相关） | ✅ |
| **主动跟进**：教练主动提醒伤痛、称重、今天的训练 | ❌ | ✅ |
| **点菜助手**：读菜单并推荐 | 每天 1 次（读失败不算） | 每天 20 次 |
| **教练对话** | 每天 3 条（足够用一句话记录） | 每天 60 条。不宣传"不限次数" |

几个刻意的选择：

- **纠错不收费**：免费版仍然会因为连续两次做不到而减载、因为疼痛或吃得太少而保持——收费的只有"往上加"。
- **预览免费、应用收费**：用户能看到"修复会怎么改"，这是最好的付费说明。
- **教练的 3 条/天**：教练能做的修复也走同一个额度，免费用户能体验到完整能力，但不能当主力用。
- 新账号第一次打开 App（`GET /api/billing`）时开始 **7 天全功能试用，不用绑卡**。从未问过的账号按"试用中"处理，所以门控检查本身从不写库，可以放在只读事务里。

## 2. 定价

| 地区 | 月付 | 年付（主推） |
|---|---|---|
| 中国大陆 | ¥38 | ¥258（相当于 ¥21.5/月，省 43%） |
| 其他地区 | $12.99 | $79.99（相当于 $6.66/月，省 49%） |

付费页按设备时区判断显示人民币还是美元，只是展示价；实际扣款以商店结账页的当地货币为准。

## 3. 架构

```
App ──GET /api/billing──▶ 后端 ──(首次)──▶ 建 subscription 行：TRIAL，7 天，billing_id = 随机 UUID
 │
 ├─ 购买：打开 RevenueCat 的支付链接（Web Purchase Link / 之后接 App Store、Play 内购），带 billing_id
 │
RevenueCat ──POST /api/billing/revenuecat（Authorization: 共享密钥）──▶ 后端更新状态
```

- **billing_id 是随机 UUID**：支付方只知道这个 id，不知道用户的登录名、邮箱。
- **状态**：`TRIAL` / `ACTIVE` / `GRACE`（扣款失败、商店重试中，仍是 Pro）/ `EXPIRED`。
  读取时再按时间推算：试用过期读作 `EXPIRED`；`ACTIVE`/`GRACE` 超过到期时间 1 天仍没收到续费事件，也读作 `EXPIRED`
  （防止漏掉 webhook 时永久免费）。
- **Webhook**：
  - 鉴权：RevenueCat 后台配置的 Authorization 头，常量时间比较；没配置时接口返回 503。
    这个路径不走 JWT 解析（`SecurityConfiguration.bearerTokenResolver`），否则 "Bearer xxx" 会被当成登录令牌拒绝。
  - 事件：购买 / 续费 / 换档 / 恢复订阅 / 延期 → `ACTIVE`；取消 → 只关自动续费，到期前仍是 Pro；扣款失败 → `GRACE`；过期 → `EXPIRED`。
  - **乱序**：比上一个已处理事件更旧的事件忽略。**沙盒**事件默认忽略（`BILLING_ACCEPT_SANDBOX=true` 时接受，用于测试环境）。
  - 找账号：`app_user_id`、`original_app_user_id`、`aliases` 任一匹配 billing_id 即可（RevenueCat 会合并匿名 id）。
  - 对认识的请求一律回 200（含忽略），避免 RevenueCat 对永远不会生效的事件反复重试。
- **门控在服务端**（前端只负责展示）：
  - REST 接口返回 **402** `{"type":"pro_required","feature":"repair"}`；前端拦截器统一打开付费页并带上 feature，付费页把这个功能放第一条。
  - 教练超额返回一条不入库的回复（`kind: "pro_required"`），带"了解 Pro"按钮。
  - 自动渐进：`Progression.next(..., autoProgress=false)` 把"往上加"的建议换成上次的重量和次数，原因 `pro_hold`。
  - 是否有效：`BodyTrend.insightLocked=true` 且不返回实测消耗；教练工具读到的也是同一份锁定后的数据。
- 删除账号时一并删除订阅行。

## 4. 配置（环境变量）

| 变量 | 默认 | 说明 |
|---|---|---|
| `BILLING_ENFORCED` | `false` | `true` 才开始限制免费版 |
| `REVENUECAT_WEBHOOK_AUTH` | 空 | 与 RevenueCat 后台 Webhook 的 Authorization 头完全一致，如 `Bearer 一串随机字符` |
| `BILLING_ACCEPT_SANDBOX` | `false` | 测试环境可设为 `true` |

前端：`environment.prod.ts` 的 `purchaseLinks.monthly / annual`，填 RevenueCat Web Purchase Link，`{id}` 会被替换成 billing_id。
为空时付费页按钮提示"购买即将开放"。

## 5. 上线步骤

1. App Store Connect / Google Play 建订阅商品：`onyxfit_pro_monthly`、`onyxfit_pro_annual`，按上面的定价设价格。7 天试用由我们自己的服务器管理，商店里不要再配免费试用（否则会叠成 14 天）。
2. RevenueCat 建项目、关联商店、建 entitlement `pro` 和 offering；开启 Web Billing（Stripe）拿到两个 Web Purchase Link。
3. RevenueCat → Integrations → Webhooks：URL 填 `https://<后端域名>/api/billing/revenuecat`，Authorization 填一个随机长串，
   同样的值配到后端的 `REVENUECAT_WEBHOOK_AUTH`。
4. 测试环境设 `BILLING_ACCEPT_SANDBOX=true` 走一遍沙盒购买 → 取消 → 过期。
5. 前端填 `purchaseLinks`，发版；后端设 `BILLING_ENFORCED=true`。
6. 国内微信 / 支付宝：RevenueCat 不支持，之后单独接（同一个 webhook 状态机即可复用）。

## 6. 测试

- `BillingIT`（11 个）：首次试用、过期后的 402 和保留的免费功能、教练额度、免费版不自动加重 / 购买后恢复、
  webhook 鉴权、购买-取消-乱序-宽限-过期全流程、沙盒 / 未知账号 / 别名、过期一天以上无事件也判过期、删号删订阅。
- `ProgressionSimulationTest.theFreePlanRepeatsLastSessionButStillCorrects`：免费版不加重，但减载仍然生效、不进阶。
- 前端：`billing.service.spec.ts`（定价、地区、试用天数、管理链接）、`auth.interceptor.spec.ts`（402 打开付费页）。
