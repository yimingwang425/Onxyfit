# 隐私政策

草稿已做进 App：未登录也能打开 `/privacy`（上线后是 <https://onyx-fit.app/privacy>，应用商店填这个网址）。

- 正文：[中文](../../mobile/app/src/assets/legal/privacy.zh.md)、[English](../../mobile/app/src/assets/legal/privacy.en.md)
- 待补充的信息和版本号：[legal.ts](../../mobile/app/src/app/legal/legal.ts)

内容按代码的实际行为写成（2026-12-22 核对）。**我不是律师，这份草稿不能代替法律审核。** 改动数据收集、第三方服务或保存时间时，要同步改两种语言的正文。

## 同意是怎么征求的

| 时间 | 用户做什么 | 不同意会怎样 | 记录在哪 |
|---|---|---|---|
| 注册填邮箱 | 勾选"已满 16 岁，已阅读隐私政策" | 不能继续，不会发验证码 | 不单独记录 |
| 引导第 2 步，填身体数据 | 勾选同意使用健康信息 | 不能继续；后端也拒绝创建资料 | `health_consent_at`、`privacy_version` |
| 引导最后一步 | 看完"会用到 AI 模型、发什么、发给谁"，勾选后点同意 | 点「先不用 AI」照常使用，后端不调用模型 | `ai_consent_at` |
| 「健康与隐私」页 | 同样要勾选再点；关闭只要点一下 | 同上 | 同上 |

所有勾选框默认都是空的，三项同意互相独立。

- **政策有重要变化时**：改 `PRIVACY_VERSION`，所有用户下次打开 App 会被要求重新确认。只改措辞不要动它。
- **换模型厂商，或发送的数据变多时**：还要加一条数据库迁移清空 `ai_consent_at`，因为原来的同意不包括新的内容。

## 你要补充的

填在 `legal.ts` 里，没填的地方页面显示"待补充"，顶部一直标明是草稿。**填进去就等于公开**（仓库和网页都是公开的），个人名义运营的话，先问律师能不能用商务地址。

- [ ] `operator`、`address`：运营者的法定姓名或公司名、地址。个人还是公司名义，会影响责任和上架主体。
- [ ] `email`：专用隐私邮箱，例如 `privacy@onyx-fit.app`。
- [ ] `railwayRegion`、`renderRegion`、`vercelRegion`、`resendRegion`、`paymentsRegion`：各服务商处理数据的地区。
- [ ] `logRetention`、`backupRetention`：日志保存天数；数据库备份是否开启、保留多久。
- [ ] `deepseekEntity`：DeepSeek 的签约主体全称。
- [ ] `representatives`、`transfer`、`usHealthPolicy`：由律师确定，见下文。
- [ ] `effective` 填生效日期，`PRIVACY_VERSION` 改成 `1`。
- [ ] 正式收费前，可以删掉第 6 节里 RevenueCat 和商店那一行。

## 发布前必须核对的

- [ ] **DeepSeek 开放平台条款**（<https://cdn.deepseek.com/policies/zh-CN/deepseek-open-platform-terms-of-service.html>）：是否把 API 内容用于训练、能否退出、保存多久、签约主体。写草稿时打不开原文，二手资料互相矛盾，所以草稿按"可能保存、可能用于改进"的保守说法写。
- [ ] Vercel 统计实际收集的字段：<https://vercel.com/docs/analytics/privacy-policy>。

## 请律师判断的

1. **欧盟、英国用户的健康数据发往中国**：标准合同条款和传输影响评估是否足够。风险最高的一项。备选做法是海外用户改用当地的模型服务，网关已支持更换。
2. 是否需要欧盟、英国代表，中国境内代表，以及数据保护影响评估。
3. 中国大陆：现在两处勾选能否算敏感信息和出境的单独同意；是否要在正文列出每个境外接收方的联系方式；出境标准合同或备案、生成式 AI 的登记或备案。
4. 网页统计要不要先征得同意。草稿写的是"正当利益"，现在没有征求同意。
5. 华盛顿州《My Health My Data Act》：州检察长要求健康数据政策是首页上的**独立链接**，小企业也适用。还没有起草。
6. 用户协议。还没有起草。
7. 答复用户请求的期限（草稿写 30 天，中国大陆 15 个工作日）。

## 还没做到的

- [ ] 用户协议。
- [ ] 华盛顿州等地的健康数据政策页。
- [ ] 数据导出在 iPhone 上用系统分享面板保存，还没有在真机上试过。
