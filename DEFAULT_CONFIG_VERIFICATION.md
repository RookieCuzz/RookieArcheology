# 默认配置补充：本次验证

本次只增加默认配置和使用说明，没有修改 Java 玩法代码或 CE 资源。此处记录的是当前构建的验证，不把初始版本的 306 条 Mineflayer 断言算作本轮重跑。

## 修改内容

- 保留 fish / shell 原池，增加 riverbank（40/40/20）、beach（10/10/80）、mixed（各 1/3）。
- 补充各配置分组的中文注释、合法范围、占位符及布点/修复台/公共馆说明。
- 原有三套大型发掘、三条修复配方、五件完整藏品、六个奖励 ID 和奖励数量不变。
- 提供独立 RookieArcheology-0.2.0-config.yml 和 DEFAULT_SETUP.md；不自动覆盖已有 config.yml，也不自动生成世界设施。

## 指纹与代码差异

当前 JAR SHA-256：73e0ac1947ec2ad962b640dc37a5396008275c126f39d59a0d87e8a732adc700

默认配置 SHA-256：2f1454396b6d51c9038a843d642e728dce0d913765aa23dffbf585ade526ecd2

与初始实测 JAR d9a1e71052dbb248a0503a9d1117984106df3c9ac7f38303ffb03cc093b6439a 比较：唯一改变的 JAR 条目是 config.yml，52 个 .class 文件逐字节相同，没有删除条目。CE 内容包没有变化。详细对比见 binary-audit.json；旧构建保留在 build/verified-baselines/0.2.0-foit6e。

## 本轮测试

**38 个 JUnit 测试通过，失败/错误/跳过均为 0。** 其中新增 5 项：默认池权重及物品引用、加权抽选区间边界、鱼部件完整修复链和配方不歧义、稳定奖励 ID/数量、大型阶段默认次数及冷却继承不变。原有测试本轮也重新执行。

**38 条 Mineflayer 专项断言通过，失败 0。** 在 Paper 1.21.4-232 + CraftEngine 26.8.1 的隔离服，使用当前 JAR 和整份新默认配置真实运行。时间为 2026-08-30 19:21:39 至 19:23:08（Asia/Shanghai），玩家 RADeffpyow7。

验证了五个池的登记、合法 CE 古物预埋、/ra reload 后保留同一物品和 generation、持续右键实际刷洗、沙/砾残留、只生成一件预埋掉落、原版刷子消耗一点耐久。另查 mixed 手动重置生成新的有效古物记录。五个本轮测试点在验证后均解除登记，已有场景未覆盖。

每个池只刷出一个实测样本，不用这五次样本推断长期掉率；概率比例由配置数值和确定性的区间边界单元测试验证。

本轮没有重新执行完整博物馆/多人/奖励/重启测试；那些完整玩法基线仅见 TEST_EVIDENCE.md 中明确标注的旧构建记录。实际图形客户端视觉验收仍待人工，Mineflayer 的资源包协议应答不是渲染证明。

## 数据安全与应用方式

只操作 .mineflayer-test 隔离服。开始前备份了该服配置、数据库和旧 JAR；停服后恢复原隔离服 config.yml，保留原有 hits 等设置。没有修改生产服配置，没有把新增池悄悄合并到既有配置。

已有 0.2.0 服务器无需更换 CE 资源包：备份配置，将 riverbank、beach、mixed 三个条目合并到现有 native-pools，再 /ra reload 即可。新装服使用整份默认配置。不要修改既有奖励 ID。

## 原始证据

工作区 e2e/mineflayer/evidence-defaults，分发 ZIP 中 test-evidence/defaults：

- report.json：38 条专项断言、环境、时间及 JAR/配置指纹。
- transcript.jsonl：真实命令、刷洗数据包与服务器响应。
- server.log：本轮启动、验证与正常停止日志。
- runtime-config.fixture.yml：实际使用的新默认配置。
- binary-audit.json：JAR 差异和 38 项 JUnit 结果。
- config-restoration.json：原隔离配置的备份、恢复及哈希核验。

最新 JUnit XML 在 build/test-results/test，分发 ZIP 中 test-evidence/unit。复跑方法见 e2e/mineflayer/README.md，专项命令为 node default-config.js。
