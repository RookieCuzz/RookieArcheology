# RookieArcheology 实机测试报告

测试日期：2026-08-29

结论：问题已由真实 Minecraft 协议客户端复现并修复。最终测试为 **15/15 个场景、168/168 条断言通过**，两个阶段均为 `PASS`；采集完成后 Mineflayer 客户端看到的家具显示实体、Shulker 碰撞实体和 Interaction 交互实体均为 0。

## 测试环境

- Windows 11、Java 21.0.8、Node.js v22.17.0
- Paper 1.21.4 build 232，SHA-256：`5EE4F542F628A14C644410B08C94EA42E772EF4D29FE92973636B6813D4EAFFC`
- CraftEngine 26.8.1，SHA-512：`80357BD3205C1050A69AA048013CBED2AB76AE2DE8EC2DA138FC536C6D8E913CCBCA64E68A8CFBFA10BE4961A9CC0824A84E33B8680CF2D8C88EB6C84FBA184A`
- RookieArcheology 0.1.2，测试 JAR SHA-256：`177A3AA910DB4334CA3BDE25FFF019A952EEA03C2F5EDAB1A41B552AD1B1D005`
- Mineflayer 4.38.0，依赖由 `package-lock.json` 锁定
- 隔离服仅安装 CraftEngine 与 RookieArcheology，共 2 个插件；未安装 ItemsAdder、Oraxen 或测试驱动插件
- 测试服仅监听 `127.0.0.1:25570`，`offline-mode` 只用于本机一次性测试

CraftEngine 实际启动加载了 `rookie_archeology` 内容包、70 个 items 和 35 个 furniture；RookieArcheology 随后成功校验 8 个考古站点和 2 个开关家具。

## 首次实机失败与修复

第一次 Mineflayer 完整采集 16 阶段石头化石时，化石模型虽然消失，客户端仍保留了：

```text
displayCount = 1   # CE 虚拟家具基座
shulkerCount = 1   # 实体碰撞箱
interactionCount = 1
```

三者都位于已采集家具的原锚点。这正面复现了“采集后屏障/碰撞仍留在地上”，不是仅靠 API 推测。原始失败现场保存在 `e2e/mineflayer/evidence/mineflayer-e2e-initial-failure.json` 和同名 `.log`。

修复包含两部分：

1. CE 家具模型与碰撞箱统一使用同一个锚点。模型位置为 `0,0.5,0`，碰撞位置为 `0,0,0`，移除了会额外改变模型显示空间的旧 Oraxen `display_transform: fixed`。
2. 阶段切换和移除延迟到事件后的下一 tick。最终移除前先对 CraftEngine 当前跟踪玩家执行 `hide`，显式发送虚拟实体销毁；随后调用 CE 移除，并在第 1、5 tick 复查。复查只清理属于目标家具 UUID 或已没有 CE owner 的碰撞实体，避免误删附近正常家具。

## 最终 Mineflayer 结果

Mineflayer 以 1.21.4 客户端身份登录，实际发送 `use_entity` 数据包；每次换工具同时从机器人背包和服务端 `SelectedItem` 的 `craftengine:id` 两侧确认，而不是伪造 Bukkit 事件。

| 场景 | 实测结果 |
|---|---|
| `/ra reload` | 玩家真实执行；返回 8 sites、2 toggles、0 errors |
| 模型/碰撞几何 | 模型立方体与 Shulker 占同一方块；虚拟基座、Shulker、Interaction 共用 X/Z 锚点；模型 translation 为 0、scale 为 1 |
| 错误工具 | 阶段保持 1/16，工具损耗保持 0 |
| 同 tick 连击 | 连续发送两次 `ATTACK`，只推进一次且只扣 1 耐久 |
| 石头化石 16 阶段 | `ground → stage_1 … stage_15` 全顺序逐击验证；完成后累计损耗 16，掉落 `elitefantasy:fossil_shell_2` |
| 其他 7 个考古流程 | 两组鱼化石沙、恐龙沙、生物沙、贝壳沙、两组鱼骨清理均按正确工具、阶段、耐久和最终掉落通过 |
| 灯具切换 | 大灯笼和小手电均由真实右键 `INTERACT_AT` 完成 `ground → lit → ground`，每次只保留一套实体 |
| 潜行拆除 | 空手潜行左键石头考古点；家具与碰撞全消失并掉落 `minecraft:stone` |
| 普通家具 | `elitefantasy:candle_support` 由 CE 正常破坏，实体全消失并掉落自身 |
| 跨重启持久化 | 第一阶段推进到 4/16（`stage_3`、工具损耗 3），完整 `stop` 后重启；状态和耐久保持，再继续到完成 |
| 最终残留检查 | 每个考古终点、潜行拆除和普通家具破坏后均为 display 0、Shulker 0、Interaction 0 |

最终结构化报告：`e2e/mineflayer/evidence/mineflayer-e2e-report.json`。最终数据为：

```text
phase1: PASS, 138 assertions
phase2: PASS,  30 assertions
total:  PASS, 168/168 assertions, 15/15 scenarios
```

协议转录位于 `e2e/mineflayer/evidence/mineflayer-e2e-transcript.log`，记录了目标实体 ID、位置、手持 CE ID 和发出的 `use_entity` 包。两次最终服务器启动及正常关闭日志中，`ERROR`、`SEVERE`、`Exception`、`Invalid furniture` 和 `missing template` 命中均为 0。

## 构建与资源校验

- Gradle/JUnit：9 项测试全部通过，覆盖内容数量、工具耐久、站点引用、16 阶段顺序、显示/碰撞锚点、资源引用、旧字段隔离和冷却逻辑。
- 资源静态校验：65 个模型、33 张纹理、0 个错误、0 个警告、0 个缺失引用、0 个 Oraxen/ItemsAdder 资源差异。
- 4 个有意复用其他模型的 ID 仍按原有效路径保留，详见 `craftengine-pack/ASSET_VALIDATION.md`，没有伪造模型。

## 仍需真人客户端确认

Mineflayer 不渲染 Minecraft 资源包，因此还需真人客户端确认 PNG 没有紫黑贴图、模型的美术比例/朝向符合预期，以及 ActionBar、声音和粒子的实际观感。考古阶段、工具判断、耐久、掉落、切换、持久化和残留实体清理已经由真实协议交互自动验证，不再属于未测试项。
