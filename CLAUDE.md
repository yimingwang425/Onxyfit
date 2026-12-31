# OnyxFit：给 AI 助手的说明

**先读 [docs/handoff.md](docs/handoff.md)**：现状、已定的决策、待办和怎么测。动小队人物之前再读 [docs/squad-characters.md](docs/squad-characters.md)。

## 怎么合作

- 和项目负责人说话一律用**中文**，说人话，先说结论，少用术语。
- 以 PM / AIPM 的角度做事：先想用户为什么用、和通用大模型差在哪，再写代码。这个项目会真的上线，也是作品集，要完整、实用。
- 小决定自己定，做完说明；花钱、删东西、部署、公开发布，先问。
- 好消息坏消息一样说清楚：没达标就写没达标，没测过就写没测过，之前说错了要更正。
- 不主动开 PR。推送只推到当次会话指定的分支。

## 不能碰的线

- **小队人物的长相、画风、性格、笑法已获认可，没有负责人同意不改。** 有两个测试守着，报红时先问，不要直接更新指纹。
- 搭子和教练是**真的智能体，不要改成规则或台词库**。代码只守底线。
- 不说"治疗""降血糖""7 天瘦 10 斤"；热量目标有安全下限；不推荐极端节食；小队只对 18 岁以上开放。
- 用户动手勾选同意以后，才能把健康数据发给模型。勾选框默认是空的。AI 写的内容带 AI 标签。
- 教练讲训练宁可保守；伤病、身体部位和私事不进群聊。
- 素材只用自己原创的，或有商用授权的。
- 这个仓库是**公开的**：不写密钥、个人姓名、邮箱、地址；日志不记提示词、食物名和危险类型。

## 常用命令

```bash
cd ml-service && python -m pytest -q tests
```

```bash
cd mobile/app && npx ng test --watch=false --browsers=ChromeHeadlessCI
```

```bash
cd mobile/app && npx ng build --configuration production
```

```bash
cd backend && ./mvnw -B verify -Dskip.npm -Dskip.installnodenpm -Dmodernizer.skip=true -Djacoco.skip=true
```

## 评测的规矩

先定标准，只在开发集上调；留出集**只跑一次**，跑之前把标准和用例先提交；首跑结果照实写进 [docs/ai-quality.md](docs/ai-quality.md)。跑过的留出集不能再用来证明"对新用户有效"。
