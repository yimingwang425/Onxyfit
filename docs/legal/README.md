# 用户协议和隐私政策

草稿已做进 App，未登录也能打开。上线后的网址填到应用商店：

- 用户协议 <https://onyx-fit.app/terms>：[中文](../../mobile/app/src/assets/legal/terms.zh.md)、[English](../../mobile/app/src/assets/legal/terms.en.md)
- 隐私政策 <https://onyx-fit.app/privacy>：[中文](../../mobile/app/src/assets/legal/privacy.zh.md)、[English](../../mobile/app/src/assets/legal/privacy.en.md)
- 数据使用说明 <https://onyx-fit.app/data>：[中文](../../mobile/app/src/assets/legal/data.zh.md)、[English](../../mobile/app/src/assets/legal/data.en.md)。同意页只写两句话，细节都在这一页，版本号跟隐私政策走
- 待补充的信息和版本号：[legal.ts](../../mobile/app/src/app/legal/legal.ts)

内容按代码的实际行为写成（2026-12-22 核对）。**我不是律师，这份草稿不能代替法律审核。** 改动数据收集、第三方服务或保存时间时，要同步改两种语言的正文。

## 同意是怎么征求的

| 时间 | 用户做什么 | 不同意会怎样 | 记录在哪 |
|---|---|---|---|
| 注册填邮箱 | 勾选"已满 16 岁，同意用户协议，已阅读隐私政策" | 不能继续，不会发验证码；后端也拒绝注册 | 用户表的 `terms_version`、`terms_accepted_at` |
| 引导最后一步 | 勾选一次，同意使用健康信息；再选「同意并开启 AI」或「同意，先不用 AI」 | 不勾不能继续，填的资料也不会离开手机，后端也拒绝创建资料。选「先不用 AI」照常使用，后端不调用模型 | `health_consent_at`、`privacy_version`；选了开启才有 `ai_consent_at` |
| 老用户缺了同意，或协议换了版本 | 登录后先到 `/agree` 页（首页还没出现）：没答过健康提示的顺手答一下，勾选一次，再像上面一样选 | 不能进入 App；可以从这一页注销账户并删除数据 | 同上，一次提交 |
| 「健康与隐私」页 | 同样要勾选再点；关闭只要点一下 | 同上 | 同上 |

所有勾选框默认都是空的。2026-12-31 起，协议、健康信息和 AI 合并成**一次勾选**，要不要 AI 由按钮决定（负责人嫌原来啰嗦，要点两次）。**这比逐项单独勾选弱**，见下文请律师判断的第 3 条。

- **协议或政策有重要变化时**：改 `TERMS_VERSION` 或 `PRIVACY_VERSION`，所有用户下次打开 App 会被要求重新确认。只改措辞不要动它。
- **换模型厂商，或发送的数据变多时**：还要加一条数据库迁移清空 `ai_consent_at`，因为原来的同意不包括新的内容。

## 你要补充的

填在 `legal.ts` 里，没填的地方页面显示"待补充"，顶部一直标明是草稿。**填进去就等于公开**（仓库和网页都是公开的），个人名义运营的话，先问律师能不能用商务地址。

- [ ] `operator`、`address`：运营者的法定姓名或公司名、地址。个人还是公司名义，会影响责任和上架主体。
- [ ] `email`：专用隐私邮箱，例如 `privacy@onyx-fit.app`。
- [ ] `railwayRegion`、`renderRegion`、`vercelRegion`、`resendRegion`、`paymentsRegion`：各服务商处理数据的地区。
- [ ] `logRetention`、`backupRetention`：日志保存天数；数据库备份是否开启、保留多久。
- [ ] `deepseekEntity`：DeepSeek 的签约主体全称。
- [ ] `representatives`、`transfer`、`usHealthPolicy`：由律师确定，见下文。
- [ ] `refund`：网页购买的退款办法。欧盟、英国消费者的 14 天撤回权是法定的，不能写得更差。
- [ ] `governingLaw`、`liabilityCap`：适用法律和赔偿上限，由律师确定。
- [ ] `effective` 填生效日期，`TERMS_VERSION` 和 `PRIVACY_VERSION` 改成 `1`。
- [ ] 正式收费前，可以删掉第 6 节里 RevenueCat 和商店那一行。

## 发布前必须核对的

- [ ] **DeepSeek 开放平台条款**（<https://cdn.deepseek.com/policies/zh-CN/deepseek-open-platform-terms-of-service.html>）：是否把 API 内容用于训练、能否退出、保存多久、签约主体。写草稿时打不开原文，二手资料互相矛盾，所以草稿按"可能保存、可能用于改进"的保守说法写。
- [ ] Vercel 统计实际收集的字段：<https://vercel.com/docs/analytics/privacy-policy>。

## 请律师判断的

1. **欧盟、英国用户的健康数据发往中国**：标准合同条款和传输影响评估是否足够。风险最高的一项。备选做法是海外用户改用当地的模型服务，网关已支持更换。
2. 是否需要欧盟、英国代表，中国境内代表，以及数据保护影响评估。
3. 中国大陆：现在一次勾选、再用按钮决定开不开 AI，能否算敏感信息和出境的单独同意（如果不能，要把勾选拆回两个）；是否要在正文列出每个境外接收方的联系方式；出境标准合同或备案、生成式 AI 的登记或备案。
4. 网页统计要不要先征得同意。草稿写的是"正当利益"，现在没有征求同意。
5. 华盛顿州《My Health My Data Act》：州检察长要求健康数据政策是首页上的**独立链接**，小企业也适用。还没有起草。
6. 用户协议第 12 节的责任限制在各地是否有效。中国大陆对格式条款要求显著提示，正文已加粗并单独提醒。
7. 个人名义能否收费，各地的税和消费者信息披露要求。
8. 答复用户请求的期限（草稿写 30 天，中国大陆 15 个工作日）。

## 协议里的承诺，运营时要做到

| 承诺 | 现在 |
|---|---|
| 公测结束前在 App 里提前通知，不自动收费 | 不会自动收费；通知还没有做 |
| 涨价提前通知 | 由商店发送；网页购买的要自己发 |
| 停止运营至少提前 30 天通知，并退未使用部分 | 人工处理 |
| 停用账户前先通知并说明原因 | 人工处理 |
| 取消订阅不影响已付费的周期 | 已实现 |

如果你不想承诺其中某一条，要在发布前改掉正文。

## 收费前必须补上的

- [ ] **自动续费提醒**。中国大陆《网络交易监督管理办法》第十八条要求自动续费日期前五日显著提醒（按[转述](https://news.sina.cn/bignews/insight/2026-03-15/detail-inhramvt0084846.d.html)，需核对[原文](https://www.gov.cn/gongbao/content/2021/content_5602020.htm)）。现在没有这项提醒。
- [ ] **网页购买的撤回权**。欧盟允许用户明确同意立即开始服务并放弃撤回权，德国有法院要求单独勾选（[说明](https://osborneclarke.com/insights/withdrawal-right)）。需律师确定做法。
- [ ] App Store Connect 里填自定义协议（EULA）和隐私政策网址。用户协议第 13 节按 [Apple 的最低条款](https://www.apple.com/legal/internet-services/itunes/dev/minterms/)写成，写的时候打不开原文，提交前逐条核对。

## 还没做到的

- [ ] 华盛顿州等地的健康数据政策页。
- [ ] 数据导出在 iPhone 上用系统分享面板保存，还没有在真机上试过。
