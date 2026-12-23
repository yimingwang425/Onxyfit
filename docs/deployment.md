# 部署配置

| 服务 | 目录 | 平台 | 地址 |
|---|---|---|---|
| 前端 PWA | `mobile/app` | Vercel | https://onyx-fit.app |
| 后端 | `backend`（Dockerfile，`prod` profile） | Railway + PostgreSQL | https://onyxfit-backend-production.up.railway.app |
| ml-service（模型网关） | `ml-service` | Render | https://onyxfit-ml.onrender.com |

密钥只填在平台的环境变量里，不进代码、不进聊天。

## 1. 这次升级要改什么（按顺序做）

各服务要一起升级：新后端要用 ml-service 的新接口，新前端要用后端的新接口。

**第 0 步：备份数据库。** 后端启动时 Liquibase 会自动执行新的表结构变更。在 Railway 的 PostgreSQL 里先做一次备份。

**第 1 步：Render（ml-service）**

| 变量 | 值 |
|---|---|
| `LLM_API_KEY` | DeepSeek 的 key |
| `LLM_BASE_URL` | `https://api.deepseek.com`（默认值，可不填） |
| `LLM_MODEL` | `deepseek-flash`（默认值，可不填） |
| `ML_SERVICE_TOKEN` | 一串长随机字符，和后端**完全一致**。没设时除 `/health` 外全部返回 503 |
| `GROQ_API_KEY` | 删除，已不再使用 |

启动命令用 gunicorn，超时要放宽，因为生成一周餐单可能调用两次模型：

```bash
gunicorn app:app --timeout 120 --workers 2
```

如果启用多个 worker，`/internal/metrics` 只反映接到请求的那个进程。

**第 2 步：Railway（后端）**

| 变量 | 必填 | 说明 |
|---|---|---|
| `DATABASE_URL` | ✅ | 必须是 JDBC 格式：`jdbc:postgresql://主机:端口/库名` |
| `DATABASE_USERNAME` / `DATABASE_PASSWORD` | ✅ | |
| `SECRET` | ✅ | JWT 签名密钥（Base64，512 位）。**已经有就不要换**，换了所有人要重新登录 |
| `MAIL_USERNAME` / `MAIL_PASSWORD` | ✅ | Gmail 地址和应用专用密码。后端启动需要这两个变量 |
| `RESEND_API_KEY` | ✅ | 注册验证码、改密码、客服提醒和周日提醒都由 Resend 发送。**没有它，新用户收不到验证码** |
| `ADMIN_LOGINS` | | 管理员的登录邮箱，多个用逗号分隔。见下面的“管理后台” |
| `SUPPORT_EMAIL` | | 有用户发来客服消息时，提醒邮件发到这里 |
| `ML_SERVICE_TOKEN` | ✅ | 和 Render 上的一致 |
| `ML_SERVICE_URL` | | 默认 `https://onyxfit-ml.onrender.com` |
| `PUBLIC_API_URL` | | 后端的公开地址，默认就是现在的 Railway 地址。换了域名要改，否则邮箱自带的“退订”按钮会失效 |
| `APP_BASE_URL` | | 邮件里的链接地址，默认 `https://onyx-fit.app` |
| `BILLING_ENFORCED` | | 默认 `false`：所有人都是 Pro。商店商品上架后再改 `true`，步骤见 [billing.md](billing.md) |
| `REVENUECAT_WEBHOOK_AUTH` | | 收费前再配 |
| `BILLING_ACCEPT_SANDBOX` | | 只在测试环境设 `true` |

生成 `SECRET` 或 `ML_SERVICE_TOKEN`：

```bash
openssl rand -base64 64 | tr -d '\n'
```

**管理后台。** 先用你的邮箱在 App 里正常注册，再设 `ADMIN_LOGINS` 为这个邮箱并重启后端，然后**退出并重新登录**。
"我"里会出现「管理后台」，电脑上打开 `https://onyx-fit.app/admin` 更方便。

> ⚠️ 项目模板自带两个密码公开的账号：`admin`/`admin`（管理员）和 `user`/`user`。这次部署会在生产库里自动停用它们（密码已经改过的不动）。
> 部署之前它们可能一直能登录，所以部署后请在后台看一眼有没有不认识的账号或改动。

**第 3 步：Vercel（前端）。** 根目录 `mobile/app`，构建 `npm run build`，输出 `www`。没有环境变量；
后端地址和购买链接在 `src/environments/environment.prod.ts`。

**第 4 步：合并代码并部署**，顺序是 ml-service → 后端 → 前端。

## 2. 部署后检查

```bash
curl https://onyxfit-ml.onrender.com/health
```

```bash
curl https://onyxfit-backend-production.up.railway.app/management/health
```

然后用一个**新账号**走一遍：

1. 注册并收到验证码 → 完成引导 → 生成计划（验证数据库、邮件、`ML_SERVICE_TOKEN`、DeepSeek 都通）。
2. 首页说一句"午饭吃了一碗牛肉面"，确认记录成功，再撤销。
3. 上传一张食物照片。
4. 练一组并完成训练，看到下次的重量。
5. 在引导里选“先不用 AI”再走一遍：计划和训练应该照常，餐单处显示开启入口。
6. 「我 → 帮助与客服」发一条消息，用管理员账号在后台回复，确认两边都能看到，邮件也能收到。
7. 「我 → 设置」打开周日提醒，到周日确认邮件准时收到，再点邮件里的“关闭提醒”。
8. 「我 → 连接 AI 助手」生成令牌，在 Claude Code 里问"今天练什么"。

再用一个**老账号**登录，确认旧计划能打开。旧数据和新结构的兼容性在测试里用的是 H2，没有用真实的线上数据验证过。

## 3. 常见问题

| 现象 | 原因 |
|---|---|
| 生成计划失败，ml-service 日志有 `ML_SERVICE_TOKEN is not set` | Render 上没设，返回 503 |
| ml-service 返回 401 | 两边的 `ML_SERVICE_TOKEN` 不一致，注意结尾的空格和换行 |
| 第一次请求特别慢 | Render 免费实例闲置后会休眠；正式上线建议用不休眠的套餐 |
| 浏览器报 CORS | 新域名要加进 `application-prod.yml` 的 `jhipster.cors.allowed-origins` |
| 后端启动失败，`Could not resolve placeholder` | 缺必填变量，日志里有变量名 |

## 4. 目前只能单实例运行

教练和食物估算的部分限额、MCP 限额都计在内存里。后端扩到多实例前，要把这些计数移到数据库或 Redis。

## 5. 上架 App Store / Google Play 之前（还没做）

- 包名已定为 `app.onyxfit`（对应域名 onyx-fit.app；Android 包名不允许连字符），显示名 `OnyxFit`。**上架后不能再改**，要换就在第一次提交前换。
- iOS 的相机、相册、麦克风和语音识别用途说明已加，还没在真机上验证。
- 新增了语音识别和本地通知插件：在 Mac 上到 `mobile/app` 运行 `npm ci && npx cap sync ios`，它会更新 `Podfile.lock`。真机要试：中英文识别、念回的声音、边放音乐边说话；打开周日提醒，确认弹出授权、周日收到通知、点通知能打开回顾页。
- Android 工程还没生成（`npx cap add android`）。
- 原生壳的来源（`capacitor://localhost`、`https://localhost`）要加进 CORS。
- 合规清单见 [compliance.md](compliance.md)：隐私政策、用户协议、数据删除说明的页面；中国大陆分发还需要 App 备案。
