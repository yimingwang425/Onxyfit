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
| `MAIL_USERNAME` / `MAIL_PASSWORD` | ✅ | Gmail 地址和应用专用密码，用来发验证码 |
| `ML_SERVICE_TOKEN` | ✅ | 和 Render 上的一致 |
| `ML_SERVICE_URL` | | 默认 `https://onyxfit-ml.onrender.com` |
| `APP_BASE_URL` | | 邮件里的链接地址，默认 `https://onyx-fit.app` |
| `BILLING_ENFORCED` | | 默认 `false`：所有人都是 Pro。商店商品上架后再改 `true`，步骤见 [billing.md](billing.md) |
| `REVENUECAT_WEBHOOK_AUTH` | | 收费前再配 |
| `BILLING_ACCEPT_SANDBOX` | | 只在测试环境设 `true` |

生成 `SECRET` 或 `ML_SERVICE_TOKEN`：

```bash
openssl rand -base64 64 | tr -d '\n'
```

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
5. 「我 → 连接 AI 助手」生成令牌，在 Claude Code 里问"今天练什么"。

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

- `capacitor.config.ts` 仍是模板值 `io.ionic.starter` / `app`，iOS 显示名也是 `app`。**包名上架后不能改**，要先定好。
- iOS `Info.plist` 缺相机和相册的用途说明；没有的话，拍照记录和动作检查会让 App 闪退，审核也过不了。
- Android 工程还没生成（`npx cap add android`）。
- 原生壳的来源（`capacitor://localhost`、`https://localhost`）要加进 CORS。
- 隐私政策、用户协议、数据删除说明的页面；中国大陆分发还需要 App 备案。
