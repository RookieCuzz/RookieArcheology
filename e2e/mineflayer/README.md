# RookieArcheology 0.2.0 Mineflayer 实测

v2.js 只连接 127.0.0.1:25570 的隔离测试服，版本固定 1.21.4。管理员账号 RookieE2E 必须是 OP；本机 .mineflayer-test/server 必须运行 Paper 1.21.4 + CE 26.8.1 + 当前构建的 RA JAR。

脚本会创建两个新测试玩家和有界测试场地，改隔离服的 keepInventory、doImmediateRespawn、昼夜设置，使用管理员命令布置方块/发物品，并扫描旧家具。**禁止对生产服运行。** 先备份测试世界。

## 准备

~~~powershell
npm ci
node --version
~~~

需要 Node 22.17.0 或提供 node:sqlite 的兼容版本。SQLite 只读查询验证服务器实际持久化结果，不修改游戏数据。

为了覆盖“同模型多次操作”，把隔离服配置中的 dinosaur-fossil / ground / hits 设为 2，其他阶段保持默认 1，执行 /ra reload。发布默认配置仍全部为 1。

## 完整运行

~~~powershell
node v2.js all --new
node v2.js extra
node v2.js stop
# 使用同一份 JAR、同一个世界正常启动隔离服，等待 CE/RA 校验完成。
node v2.js restart
~~~

all 创建独立玩家/场地，覆盖真实原版刷洗、大型家具放置与操作、修复菜单、领奖、同时捐赠、旧实例全量清理。stop 故意留下一个打开且含材料的菜单后正常停服；restart 验证埋藏物、阶段内进度、图鉴、领奖、待领取、馆藏和关闭服务器的材料归还。

extra 补查普通玩家权限、装饰掉落、小手电、模型/碰撞体原点、部分刷洗后重置内部计数、未加载点重置。配置回退可在隔离服手动把 fish 池第一条 weight 改成 intentionally-invalid-number 后运行 config-invalid，再恢复为 1 并运行 config-valid；停服前必须恢复有效配置。

分组调试可用 native、large、restore、pending、rewards、museum、legacy。不要把同一玩家已领取奖励后的重跑当成新玩家验收。正式结论需要 all --new 的全新运行。

脚本比较 build/libs JAR 和实际部署 JAR 的 SHA-256；JAR 改变后必须启动 --new，不能沿用旧通过记录。旧报告移到 evidence-v2/archive，不纳入分发包。v1 的 e2e.js 和旧 evidence 仅供历史追溯，不能作为 0.2.0 结论。

## 测试方式与限制

默认配置补充另用 node default-config.js 做专项测试，结果在 evidence-defaults。运行前先停服备份隔离服配置，临时使用 src/main/resources/config.yml 的完整内容和同一构建的 JAR，再启动并等待 Done；该脚本严格核对配置/JAR 指纹，不接受用旧报告代替。它在空白高空区域建立有界平台，验证 5 个池的真实刷洗和重载/重置，结束后解除自身创建的点。已有结构会使场地检查失败，不覆盖结构；复跑请先在脚本中选择另一处空白 area。完成后停服恢复原隔离配置，不要覆盖生产配置。这个专项运行不等于重跑全部 v2 玩法。

游戏动作通过实际 block_place/use_item/block_dig、use_entity、window_click 数据包执行，不调用插件内部方法推进进度。/ce item give 和原版命令只用于准备测试数据；SQLite 查询用于核验唯一性、贡献者及跨重启保存。

Mineflayer 4.38.0 的光标实现没有消费 1.21.4 的 set_cursor_item 包，脚本据服务器返回的这个包同步客户端光标，避免把被取消点击的客户端预测当成真实物品。prismarine-windows 未实现拖拽和双击时，脚本直接发送对应真实 window_click 模式，等待 Paper 的权威状态；不会靠改数据库或改服务端背包伪造测试结果。

evidence-v2/report.json 记录逐项断言及 JAR 指纹；fixtures.json 记录玩家、场地和跨重启期望状态；transcript.jsonl 记录真实命令、交互包及服务器回复。这里的协议日志是测试证据，不是部署插件中的临时追踪功能。

Minecraft 模型渲染不在 Mineflayer 能力内。资源生成、JSON/PNG 引用通过也不代表古物露出和家具视觉对齐通过，必须另外用真实客户端检查。

生成资源包后，CE 会在登录配置阶段等待客户端确认。脚本使用 Mineflayer 的 acceptResourcePack 完成无图形的协议应答，仅为了继续玩法测试；这个应答不是实际渲染或加载材质的证据，日志也明确标记 visualValidation: false。
