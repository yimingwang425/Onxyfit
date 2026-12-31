# 部署

两个阶段，同一份代码：

1. **朋友试用（现在）**：用已有的海外部署。网页是产品介绍，App 要装到手机上用。本文讲这个。
2. **中国大陆正式上线**：换成大陆的服务器和已备案的域名，见 [deployment-cn.md](deployment-cn.md)。

| 服务 | 目录 | 平台 | 地址 |
|---|---|---|---|
| 产品介绍页，外加少量网页功能 | `mobile/app` | Vercel | https://onyx-fit.app |
| 后端 | `backend`（Dockerfile，`prod` profile） | Railway | https://api.onyx-fit.app |
| ml-service（模型网关） | `ml-service` | Render | https://onyxfit-ml.onrender.com |
| 数据库 | | Neon（PostgreSQL） | 只由后端连接 |
| 手机应用 | `mobile/app/android`、`mobile/app/ios` | GitHub Actions 打包 / Xcode | 安装包 |

> ⚠️ **三个平台都会在代码合并到 `main` 时自动更新。** 所以变量和数据库备份必须在合并**之前**做完，不能合并后再补。

密钥只填在平台的环境变量里，不进代码、不进聊天。

## 1. 合并之前（按顺序）

**第 1 步：备份数据库。** 数据库在 [Neon](https://console.neon.tech)，不在 Railway 里。打开项目 → Backup & Restore → **Create snapshot**。免费版只能留 1 个手动快照。
后端启动时会自动改表结构，不能自动退回，所以在合并**当天**再确认一次快照是最新的。
Railway 的 `DATABASE_URL` 指向 Neon，地址结尾保留 `?sslmode=require`。

**第 2 步：Render（ml-service）**

| 变量 | 值 |
|---|---|
| `DEEPSEEK_API_KEY` | DeepSeek 的 key。**从旧版升级时用这个名字，不要用 `LLM_API_KEY`**：旧版会拿 `LLM_API_KEY` 去连 Groq，合并前线上的餐单会坏 |
| `LLM_API_KEY` / `LLM_BASE_URL` / `LLM_MODEL` | 不用填。如果面板里已经有，合并时要删掉，否则会盖过上面的 key 和默认的 DeepSeek |
| `ML_SERVICE_TOKEN` | 一串长随机字符，和后端**完全一致**。没设时除 `/health` 外全部返回 503 |
| `GROQ_API_KEY` | 新版跑起来以后删除 |

启动命令写成下面这样，新旧两版代码都能用。命令里写的参数会盖过 `ml-service/gunicorn.conf.py`，所以超时不要写得比 150 小：

```bash
gunicorn app:app --bind 0.0.0.0:$PORT --timeout 150 --threads 16
```

**第 3 步：Railway（后端）**

| 变量 | 必填 | 说明 |
|---|---|---|
| `DATABASE_URL` | ✅ | 必须是 JDBC 格式：`jdbc:postgresql://主机:端口/库名` |
| `DATABASE_USERNAME` / `DATABASE_PASSWORD` | ✅ | |
| `SECRET` | ✅ | JWT 签名密钥（Base64，512 位）。**已经有就不要换**，换了所有人要重新登录 |
| `MAIL_USERNAME` / `MAIL_PASSWORD` | ✅ | Gmail 地址和应用专用密码。后端启动需要这两个变量 |
| `RESEND_API_KEY` | ✅ | 注册验证码、改密码、客服提醒和周日提醒都由 Resend 发送。**没有它，新用户收不到验证码** |
| `ADMIN_LOGINS` | | 管理员的登录邮箱，多个用逗号分隔。见下面的“管理后台” |
| `INVITE_CODES` | | 邀请码，多个用逗号分隔，每个至少 8 位字母或数字，不分大小写。设了以后，没有码的人不能注册，已有账号不受影响；留空就是谁都能注册。换码或作废：改掉它并重新部署。App 提交商店审核时，要给审核员一个能登录的账号 |
| `SUPPORT_EMAIL` | | 有用户发来客服消息时，提醒邮件发到这里 |
| `ML_SERVICE_TOKEN` | ✅ | 和 Render 上的一致 |
| `ML_SERVICE_URL` | | 默认 `https://onyxfit-ml.onrender.com` |
| `PUBLIC_API_URL` | | 后端的公开地址，默认 `https://api.onyx-fit.app`。换了域名要改，否则邮箱自带的“退订”按钮会失效 |
| `MAIL_FROM` | | 发件人，默认 `OnyxFit <system@onyx-fit.app>`；域名要先在 Resend 验证 |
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

**后端不能休眠。** Railway 后端 Settings 里的 Serverless 要关掉，改完重新部署才生效。开着时，没人访问就会停机，下一个人要等约 30 秒，周日提醒和搭子主动发消息也不会执行。
空闲时实测占约 450 MB 内存，按 $10/GB/月估算，内存约 $4.5/月，另加少量 CPU。
**Railway 要用 Hobby（$5/月，含 $5 用量）**：Free 套餐强制休眠，后端不能绑定自己的域名（下一步要用），内存上限 0.5 GB（模拟同样的限制压测，峰值 468 MB，没崩但很紧）。
数据库相反，要让它能休眠：Neon 免费版每月 100 个计算小时，用完会停到下个月。后端空闲时不占连接、两个定时任务都在整点和半点跑，就是为了这个。加新的定时任务时也放在同一时刻。

**第 4 步：给后端一个自己的域名。**（已完成）Railway 后端 Settings → Public Networking → Custom Domain 加 `api.onyx-fit.app`，端口 8080；域名解析在 name.com，按 Railway 给的加一条 CNAME 和一条 TXT，少一条都打不开。
后端地址会写进安装包，装出去以后改不了，所以要用自己的域名。它写在 `mobile/app/src/environments/environment.prod.ts` 和 `application-prod.yml` 的 `public-api-url` 默认值里，Railway 上不用再设 `PUBLIC_API_URL`。
原来的 `onyxfit-backend-production.up.railway.app` 留着，旧版网页和已打开的页面还在用。

**第 5 步：安卓签名钥匙。** 只做一次，在自己电脑上、仓库以外的文件夹里运行：

```bash
sh make-key.sh
```

脚本在 `mobile/app/android/make-key.sh`。它生成 `onyxfit.p12`（钥匙，**和密码一起保管好，丢了就再也不能更新已装出去的 App**）和 `onyxfit.p12.txt`。
到 GitHub 仓库 Settings → Secrets and variables → Actions 加两条：

| Secret | 值 |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | `onyxfit.p12.txt` 的内容，贴完删掉这个文件 |
| `ANDROID_KEYSTORE_PASSWORD` | 刚才设的密码 |

**第 6 步：先看介绍页。** Vercel 会给每个分支自动生成预览（Deployments 里状态是 Preview 的那条），不用合并就能看。
Vercel 的构建命令和输出目录在 `mobile/app/vercel.json` 里，会盖过面板上的设置；根目录仍然是 `mobile/app`，没有环境变量。

## 2. 合并，然后检查

合并后三个平台同时更新，前后约十分钟新旧版本混着，可能报错，等都更新完再试。

```bash
curl https://onyxfit-ml.onrender.com/health
```

```bash
curl https://api.onyx-fit.app/management/health
```

**不用装 App 也能检查：** 在浏览器打开 `https://onyx-fit.app/app`，这个浏览器就能用完整的 App（只记在这台浏览器里，在网页的账号页退出登录后恢复）。
这个入口不要对外宣传，电脑上的排版没有适配。

然后用一个**新账号**走一遍：

1. 注册并收到验证码 → 完成引导 → 生成计划（验证数据库、邮件、`ML_SERVICE_TOKEN`、DeepSeek 都通）。
2. 首页说一句"午饭吃了一碗牛肉面"，确认记录成功，再撤销。
3. 上传一张食物照片。
4. 练一组并完成训练，看到下次的重量。
5. 在引导里选“先不用 AI”再走一遍：计划和训练应该照常，餐单处显示开启入口。
6. 「我 → 帮助与客服」发一条消息，用管理员账号在后台回复，确认两边都能看到，邮件也能收到。
7. 「我 → 设置」打开周日提醒，到周日确认邮件准时收到，再点邮件里的“关闭提醒”。
8. 「我 → 连接 AI 助手」生成令牌，在 Claude Code 里问"今天练什么"。

再用一个**老账号**登录，确认旧计划能打开。

升级在真的 PostgreSQL 16 上演练过：用旧版建库、写入模拟数据，再用新版启动。数据条数和编号都没变，老用户能登录、能打开旧计划。
没有用线上的真实数据演练过，所以仍然要先备份。

**网页上还剩什么：** 隐私政策、用户协议、`/account`（导出数据、注销账号）、关闭周日提醒、`/admin`。其他地址都显示介绍页。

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

## 5. 把 App 装到朋友手机上

**安卓：不需要任何开发者账号。**
1. 每次改动后 GitHub 会自动打包：仓库 Actions → Android package → 最新一次 → 页面底部下载 `onyxfit-android-release-…`，解压得到 `app-release.apk`。
   没加签名钥匙时名字是 `…-test-…`，**不要发给别人**：以后的版本装不上去，只能先卸载。
2. 把 apk 发给朋友，手机提示“未知来源”时允许安装。微信会把文件名改成 `.apk.1`，用网盘或直接下载链接更省事。
3. 有了固定的下载地址，填进 `mobile/app/site/site.ts` 的 `LINKS.android`，介绍页的按钮就会亮。
4. 更新：重新打包、重新发，直接覆盖安装，数据不丢。

每次改动，GitHub 还会在模拟器里装上、打开：安卓 15 要看到首页，安卓 11 的出厂系统组件太旧，要看到“请更新”的提示页（`mobile/app/android/try-it.sh`）。

**手机要多新：** 系统自带的浏览器组件（Android System WebView）要 107 版以上，也就是 2022 年底以后更新过；iPhone 要 iOS 16.1 以上。太旧的安卓会看到提示页，不会白屏。国产手机的组件由厂商更新，可能有朋友的手机打不开，遇到时记下机型。

**iPhone：需要付费的 Apple 开发者账号**，用 TestFlight 发给朋友，不用上架。
1. 注册 Apple Developer Program。个人和公司都可以；个人账号上架后会显示真实姓名。
2. 在 Mac 上装好 Xcode 和 CocoaPods，到 `mobile/app` 运行：

```bash
npm ci && npx ng build --configuration production && npx cap sync ios && npx cap open ios
```

3. Xcode 里选自己的 Team，Product → Archive → Distribute App → App Store Connect。
4. 在 App Store Connect 的 TestFlight 建一个外部测试组，第一个版本苹果会审核；通过后拿到公开链接，填进 `LINKS.ios`。每个版本 90 天到期，要在那之前传新的。

**发给朋友之前，在真机上试：** 拍食物、动作检查的摄像头、中英文说话识别和念回、边放音乐边说话、周日提醒的授权和点开。模拟器测不了这些。
安卓的语音识别靠手机自带的服务，没有谷歌服务的国产手机可能用不了，要用实际机型试。

## 6. 上架之前

- 包名 `app.onyxfit`、显示名 `OnyxFit`，**上架后不能再改**。
- 合规清单见 [compliance.md](compliance.md)，大陆的见 [deployment-cn.md](deployment-cn.md)。
- Google Play 的新个人账号要先找至少 12 人连续测试 14 天（[官方说明](https://support.google.com/googleplay/android-developer/answer/14151465)）。
- 安卓的开发者实名验证已在新加坡、泰国、印尼、巴西开始，2027 年推广到全球（[官方说明](https://developer.android.com/developer-verification)）。给这些地方的朋友直接发安装包，可能被拦。
