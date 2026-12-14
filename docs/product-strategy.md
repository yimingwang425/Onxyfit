# OnyxFit 产品策略（2026-12 修订）

> 结论先行：到 2026 年底，"AI 读懂你的健康数据"已经是通用助手的标配（ChatGPT Health、Meta Muse、
> Google Health Coach）。拍照估热量也是全行业都做、但都不准的功能。OnyxFit 不和它们比谁的模型更聪明，
> 而是做一个**不会断的计划**：一个有状态、守规则、会自我修正的饮食与训练系统。
> 用户偏离了，计划自己修；按计划吃，就不用记；数字有来源、有区间，用得越久越准。
> 通用助手是入口，OnyxFit 是它们背后执行计划的系统。

---

## 1. 竞争格局（2026 年 12 月）

| 类型 | 代表 | 怎么用 AI | 留下的空白 |
|---|---|---|---|
| 通用助手的健康模式 | **ChatGPT Health**（2026-01）：接入 Apple Health、MyFitnessPal、Peloton，有独立的健康记忆 | 读取各 App 的数据，跨来源回答问题（如把睡眠和饮食记录放在一起看） | 只读不写：能分析你吃了什么，但不持有、也不执行计划。数字的对错靠模型自己 |
| 通用助手的健康模式 | **Meta Muse**（2026-09）：个人 Agent，能做训练和饮食计划、记热量、看睡眠、按天调整训练 | 生成计划、拍照记餐、提醒 | 计划是生成出来的文本或 PDF，不是一个受约束、可校验的状态。评测者提醒"数字最怕自信地出错" |
| 通用助手的健康模式 | **Google Health Coach**（原 Fitbit 教练，Gemini）：每周训练计划，忙的时候能调整，对话式打卡 | 基于穿戴数据的计划与教练 | 偏训练与睡眠，饮食弱。和硬件、Premium 订阅绑定 |
| 可穿戴 | **WHOOP**（2026 年加了 My Memory、主动打卡）、**Oura Advisor** | 解读恢复、睡眠数据，主动提醒 | 擅长"身体怎么样"，不管"今天吃什么、练什么"。用户反馈褒贬不一，许多功能仍是 Beta |
| 拍照记录 | **Cal AI**（已被 MyFitnessPal 收购）、MyFitnessPal Meal Scan、Lose It!、国内的小卡、薄荷 | 拍照识别热量，速度快 | NIH 2026 年用 102 份称重餐测试：各家照片估算平均少算 250–345 kcal/餐，脂肪尤其偏低。只记录，不计划 |
| 自适应营养 | **MacroFactor** | 用"摄入 + 体重趋势"每周反推真实消耗，调整目标。"不依赖严格执行"是卖点 | 前提是用户认真称重记录；照片记录的系统性偏低会直接污染它的消耗估计。没有菜谱和训练 |
| 训练 | **Fitbod**、Keep（自研模型的 AI 教练"卡卡"）、Ladder | 按历史和恢复生成训练；Keep 加了拍照识食、吃练睡联动分析 | 饮食是附属功能；Fitbod 的 AI 对话还在路上 |
| 体重管理 | **Noom**（GLP-1 伴侣，免费层） | 药物记录、蛋白目标、拍照记餐 | 面向用药人群，重心理课程 |

## 2. 决定策略的三个事实

1. **"AI 懂你的数据"不再是差异。** ChatGPT Health 能读 MyFitnessPal 和 Apple Health，Muse 能做计划，
   WHOOP 有记忆。原稿说"通用模型只有对话片段"，这已经不成立。
   **剩下的空白是"写"：持有一个计划，在约束下改它，并对结果负责。** 读数据、聊天、生成文本，它们都会；
   维护一个每天都对、偏离后能自动修复的计划，它们没有做。
2. **拍照估热量是标配，而且都不准。** NIH 测出各家少算 250–345 kcal/餐。我们自己在留出集上的中位误差约 34%，
   和"直接问模型"打平（`docs/ai-quality.md`）。所以照片不能当卖点。卖点只能是**诚实**：给区间，
   并让照片不是唯一的记录方式。
3. **用户流失的主因是记录太累。** 厂商调研（样本有偏，仅作方向参考）中，放弃的理由依次是：记录太花时间（34%）、
   数据库不准（28%）、看不到效果（24%）。**第一周记录天数是最强的留存信号**：一周记 5 天以上的用户，
   90 天留存 82%；只记 0–1 天的，只有 12%。
   国内用户的高频问题集中在具体取舍上，比如"喝了全糖奶茶怎么办"，还有深夜吃多后的自责。

## 3. 定位与卖点

**一句话：一个不会断的计划。** 通用助手给你一份计划；OnyxFit 替你把计划执行下去。

| 卖点 | 用户听到的 | 背后是什么 | 为什么通用助手做不到（或做不好） |
|---|---|---|---|
| **① 偏离了，计划自己修** | "下午喝了杯奶茶？晚饭少一点米饭、多一份鸡蛋，今天还在目标里。确认一下就改好了。" | LLM 理解你说了什么，确定性求解器在当天剩余的餐里重新分配热量和蛋白，保证过敏原、最低热量、蛋白下限；先预览、后确认、可撤销 | 它们能给建议，但没有一个结构化的"今天剩余预算"可以改，也不保证改完仍然满足约束。这正是用户深夜问 AI 的那个时刻 |
| **② 按计划吃，就不用记** | "今天都按计划吃的？点一下就记好了。" 只有吃得不一样时才需要拍照或说一句 | 计划本身就是默认记录：一键记录计划餐、晚间一次确认、只记例外。计划里每餐的营养都由营养表算出，所以一键记录是准确的 | 纯记录类 App 没有计划可以当默认值；通用助手不持有你今天的菜单 |
| **③ 数字诚实，越用越准** | "这顿约 610 kcal，可能在 300–1,160 之间。" "按你过去 4 周的体重，你的真实维持热量约 2,450 ± 120。" | 营养表计算，不让模型编数字；照片给出校准过的区间；每周用体重趋势和记录估计真实消耗，并**估计、扣除记录的系统性偏差**（例如照片记录普遍偏低） | 通用模型的数字每次问都不一样，没有误差范围。MacroFactor 依赖精确记录，照片记录的偏差会被它当成"消耗变低" |

**平台策略（不变，但更紧迫）：** 通用助手正在成为入口，ChatGPT Health 已经接了 MyFitnessPal。
OnyxFit 应该通过 MCP 成为它们可以调用的"计划执行系统"：用户在 Claude 或 ChatGPT 里说"今晚聚餐"，
由 OnyxFit 修好今天的计划并写回。我们不和入口竞争，而是做入口背后不可替代的那一层。

## 4. 用户动线

### 第 0 天：两分钟拿到第一份计划
注册 → 7 个问题（目标、身高体重、活动量、饮食偏好、过敏、做饭意愿、训练日）→ 计划生成，附带"为什么"
（维持热量的公式、蛋白目标的依据）→ 首页提示："按计划吃的那顿，点一下就记好了。"

**关键指标：** 完成引导的比例、首日是否至少记录一次。

### 每天：一个只在例外时打扰你的循环

```
早上  首页：今天吃什么、练什么、还剩多少热量和蛋白
  │   称体重？说一句"72.4"或点一下
  ▼
吃饭  按计划吃了 → 一键记录（准确，用计划的数字）
  │   吃得不一样 → 拍照或说一句 → 可修改的草稿（照片带区间）
  ▼
偏离  "喝了奶茶""晚上要聚餐""今天没空练" ← 最关键的时刻
  │   → 教练修好今天剩下的计划（预览 → 确认 → 可撤销）
  ▼
晚上  一次确认："今天其余的都按计划吗？" 点一下就闭环
```

**关键时刻与对应功能：**

| 时刻 | 用户此刻的状态 | OnyxFit 做什么 | 指标 |
|---|---|---|---|
| 第一周 | 新鲜感还在，记录意愿最高 | 把记录成本压到最低：一键记录计划餐、晚间确认 | 第一周记录天数 ≥ 5 的用户比例（最强留存信号） |
| 吃了计划外的东西 | 自责，想放弃（"今天反正破了"） | 不评判，直接给修复方案；语言中性 | 偏离后当天仍完成记录的比例；修复方案采纳率 |
| 漏记了几天 | 回来时有负担 | 不要求补记；用体重趋势继续估算。回来时问一句"这几天大致按计划吗？" | 中断后 7 天内回流率 |
| 平台期 | 看不到效果，怀疑计划 | 用数据解释（体重趋势、记录、估计的消耗），自动调整并说明原因 | 平台期用户 4 周留存 |
| 旅行、聚餐、生病 | 计划不适用 | 本周临时约束（已有：本周最多练几次、避开某部位）；外食时给剩余额度 | 约束设置后的计划完成率 |

### 每周：系统自己变准

周日：读取体重趋势、记录和训练完成情况 → 估计真实消耗（含记录偏差）→ 生成下周计划和周报 →
用户看到"改了什么、为什么"，可以撤回某些改动（例如"保留原训练量"，已有）。

## 5. 最值得做的 AI 创新

挑选标准：用户价值大，通用助手很难复制（需要持有状态、约束或数据），而且能被衡量。

| 排序 | 创新 | 技术要点 | 如何衡量 |
|---|---|---|---|
| 1 | **计划修复**（卖点 ①） | **LLM 提出、求解器决定**：LLM 把"喝了一杯大杯全糖奶茶"变成结构化的偏离；确定性求解器把当天剩余的餐按份量缩放（每份食材 0.6–1.4 倍），在热量、蛋白下限、过敏原约束下求最接近目标的解；LLM 只负责解释。数字没有一个是模型编的 | 离线：修复后当天热量误差、蛋白达标率、约束违反数（必须为 0）。线上：采纳率、撤销率 |
| 2 | **计划餐营养落地**（①②③ 的前提） | 生成食谱时，模型给出食材的营养表匹配和克数，热量与宏量**由营养表计算**；再按目标缩放份量。先测出现状：模型自报热量和按食材实算差多少 | 计划餐热量与目标的偏差、食材匹配率、生成成功率与耗时 |
| 3 | **只记例外**（卖点 ②） | 计划即默认记录；晚间一次确认；不确定时宁可不记，也不默认按计划记 | 记录天数、每次记录耗时、第一周留存 |
| 4 | **偏差感知的消耗估计**（卖点 ③） | 状态空间模型（卡尔曼滤波）：隐状态是真实维持热量，观测是每日体重和记录摄入；按记录来源（计划、文字、照片、教练）估计系统偏差。输出带区间，记录缺失时自动退回"按计划执行"的假设 | 模拟测试：在已知真值、不同的记录偏差和缺失率下，估计误差和收敛速度，对比现在的规则 |
| 5 | **主动干预与离线策略评估** | 现在：规则触发的提醒（已有：伤病回访等）。同时记录每次"发不发、发什么"的决策和概率，等有足够用户后，用离线策略评估判断新策略，再上情境老虎机（contextual bandit） | 提醒后 24 小时内的记录率。先把日志的结构设计对 |

### 复杂 AI 技术评估：用、不用、以后再用

| 技术 | 判断 | 理由 |
|---|---|---|
| 工具调用 Agent + 风险分级确认 | **已用** | 教练：低风险的写操作（打卡、记饮食、记忆）立即生效、24 小时内可撤销；改计划要先确认。留出集 98% 正确，未授权写入为 0 |
| 神经符号：LLM + 确定性求解器 | **做（第 4 步核心）** | 数字由求解器和营养表保证，LLM 只做理解和解释。这是我们和通用助手最本质的区别 |
| 状态空间模型 / 卡尔曼滤波 | **做** | 便宜、可解释、可以用模拟严格测试；直接解决"照片记录偏低污染消耗估计"这个行业问题 |
| 多智能体（如 Google 的 Personal Health Agent：数据、专家、教练三个子 Agent） | **不做** | 他们的场景是开放式健康问答。我们的"专家"是确定性引擎（计划、营养表、求解器），比再加一个 LLM 子 Agent 更可靠，也更便宜、更快 |
| 照片多次采样或集成 | **已测，不做** | 两种估计的误差相关性 0.84，集成几乎没有收益；分歧也不能预测误差（相关性 −0.02） |
| 思考模式（推理链） | **已测，不做** | 照片估算没有提升，慢 3.7 倍 |
| 用户数据的向量检索（RAG） | **不需要** | 用户数据是结构化的，用工具按需读取比向量检索更准，也已经在用 |
| 微调自有模型 | **以后** | 没有足够的数据。先积累被用户修正过的份量（已在记录）和采纳或拒绝信号 |
| LLM 评审（LLM-as-judge） | **少量用** | 用于语气、共情这类没有标准答案的维度；正确性仍用规则判分 |
| 情境老虎机 | **以后** | 需要流量；现在先把决策日志设计好 |
| MCP 服务器 | **做（第 6 步）** | 进入通用助手的入口，同时保住数据和规则 |

## 6. 路线图（修订）

| 步骤 | 内容 | 状态 |
|---|---|---|
| 1 | 评测与可观测性 | 已完成 |
| 2 | 教练 Agent（工具调用、风险分级、撤销、记忆、主动提示） | 已完成 |
| 3 | 饮食记录：照片、文字、一键记录计划餐，可修改草稿，摄入对比目标 | 已完成 |
| 4 | **计划餐营养落地**：结构化食材 → 营养表计算 → 份量求解；顺带做有数量的购物清单 | 已完成：餐热量在目标 10% 内的比例从 45% 升到 91–99%（多次运行，见 ai-quality.md） |
| 5 | **计划修复**：当天剩余餐的求解器 + 教练工具 `rebalance_today`；**只记例外**：晚间确认 | 已完成：模拟中，午餐吃到 1.5 倍后，当天回到目标 5% 内的比例从 0% 升到 92%（见 ai-quality.md） |
| 6 | **偏差感知的消耗估计**（卡尔曼滤波 + 模拟测试），替换现有的每周规则 | 下一步 |
| 7 | MCP 服务器、流式输出、多模型兜底、清理旧代码、README | |

**北极星指标：每周闭环用户数**，即一周内至少 5 天有饮食记录（含一键记录）且至少 3 次称重的用户。
这是数据飞轮能转起来的最低条件，也是消耗估计变准的前提。

---

### 资料来源

- ChatGPT Health：[Tom's Guide](https://www.tomsguide.com/ai/chatgpt/openai-launches-chatgpt-health-bringing-medical-records-and-wellness-data-into-chatgpt)、[Euronews](https://euronews.com/2026/01/08/open-ai-launches-dedicated-chatgpt-health-feature-with-medical-record-integrations)、[Cybernews](https://cybernews.com/ai-news/openai-launches-chatgpt-health-medical-data/)
- Meta Muse：[TechCrunch](https://techcrunch.com/2026/09/08/meta-debuts-its-muse-ai-agent-will-consumers-trust-it/)、[Google Play 页面](https://play.google.com/store/apps/details?id=com.facebook.aura&hl=en_IN)、[HealthEx 新闻稿](https://www.globenewswire.com/news-release/2026/09/08/3358079/0/en/healthex-empowers-consumers-to-bring-their-personal-health-history-to-muse-meta-s-new-personal-ai-agent.html)、[实测评论](https://www.nocode.mba/articles/meta-muse-ai-review)
- Google Health Coach：[Google 博客](https://blog.google/products-and-platforms/devices/fitbit/fitbit-personal-health-coach-updates-2026/)
- WHOOP 与 Oura：[TechTarget](https://www.techtarget.com/virtualhealthcare/news/366643016/Whoop-adds-telehealth-AI-features-to-wearable-fitness-tracker)、[Gear Patrol](https://www.gearpatrol.com/fitness/whoop-ai-reddit-user-feedback-pros-cons/)、[Oura 博客](https://ouraring.com/blog/oura-advisor)
- NIH 2026 照片记录准确性：[ScienceDaily](https://www.sciencedaily.com/releases/2026/07/260726015237.htm)、[Medical Xpress](https://medicalxpress.com/news/2026-07-photo-based-calorie-tracking-apps.html)
- MyFitnessPal 收购 Cal AI：[对比文章](https://calorietrackerlab.com/compare/cal-ai-vs-myfitnesspal-for-photo-scanning-2026/)
- MacroFactor：[算法与理念](https://macrofactor.com/macrofactors-algorithms-and-core-philosophy/)、[V3 消耗算法](https://macrofactor.com/expenditure-v3/)
- 留存与流失（厂商数据，仅作方向参考）：[Nutrola 12 万用户报告](https://nutrola.app/en/blog/120k-first-app-churn-90-day-data-report-2026)、[留存率](https://nutrola.app/en/blog/calorie-tracker-retention-rates-how-long-users-stick-with-each-app)
- 国内：[Keep AI 教练升级（36氪）](https://36kr.com/newsflashes/3300835541424899)、[2026 年轻人减重报告（新浪）](https://cj.sina.com.cn/articles/view/1750070171/684ff39b02001h3i0)、[美团外卖 AI 健康助手](https://post.smzdm.com/p/a7gl5l25/)
- Noom：[GLP-1 伴侣](https://www.noom.com/med/glp1-companion/)；Fitbod：[TechRadar 访谈](https://techradar.com/health-fitness/fitness-apps/its-no-longer-enough-for-an-app-to-tell-you-what-to-do-people-want-to-know-why-fitness-app-fitbods-founder-on-the-reason-behind-the-ai-fitness-boom)
- Google Personal Health Agent：[Google Research 博客](https://research.google/blog/the-anatomy-of-a-personal-health-agent/)
- JITAI 微随机试验：[Valle 等，2025](https://journals.sagepub.com/doi/10.1177/20552076251353267)
