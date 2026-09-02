# 0.2.0 配置说明

默认文件随插件生成到 plugins/RookieArcheology/config.yml，格式版本必须是 2。旧 sites/tools/stages 字符串列表等 0.1.x 格式不再兼容解析；升级会备份旧文件。

/ra reload 先读取候选配置并校验全部 CE 引用，再整体替换。失败保留上一次有效配置；已埋入方块的古物、个人进度、历史奖励和捐赠不重置。成功重载会关闭修复菜单并退回/暂存材料。

默认配置现包含 5 个掉落池、3 套大型发掘工序、3 条修复配方、5 件藏品、6 项稳定奖励和 2 个灯具开关。完整布置步骤见 [DEFAULT_SETUP.md](DEFAULT_SETUP.md)。新增的 riverbank、beach、mixed 只是可选池，不会自动改变已有登记点。

已有 config.yml 不自动覆盖或补齐。安装新 JAR 后，如需新增池，请先备份，再把对应条目合并到现有 native-pools 下并重载；不要改变已有奖励 ID。新装服可以直接使用带中文注释的整份默认配置。

## 分组

- settings：默认冷却、调试射线距离、ActionBar 文案。
- feedback：音效、粒子及其参数。粒子支持不携带附加数据的类型和 BlockData 类型；默认使用 BLOCK 配合 SAND/STONE。
- native-pools：原版点掉落池。
- large-sites：CE 家具工序。
- restoration-recipes：修复/拼合配方。
- artifacts：完整藏品、部件跟踪和专用展品家具。
- rewards：永久稳定 ID、所需藏品、奖励物品。
- toggles：灯笼、手电筒的变体转换。

ID 采用小写字母、数字、横线、下划线，最长 64 字符。物品/家具使用命名空间 ID，例如 elitefantasy:brush_bone。原版物品可以在奖励、修复配方中使用 minecraft:*。

## 原版掉落池

~~~yaml
native-pools:
  fish:
    entries:
      - item: elitefantasy:fish_destroyed_2
        weight: 1
      - item: elitefantasy:fish_destroyed_3
        weight: 1
~~~

weight 必须为有限正数，按相对权重抽取，不是百分比。一个点固定埋入一件；不会把多个 entry 全部塞进去。更改掉落池仅影响此后创建/手动重置的点。仍被登记点引用的池不能在重载时删除。

除 fish（鱼部件各 50%）和 shell（贝壳 100%）外，还提供 riverbank（鱼部件各 40%、贝壳 20%）、beach（鱼部件各 10%、贝壳 80%）、mixed（三者各 1/3）。这些场景池只产出两种未清理鱼部件或沙土贝壳，不绕过鱼的清理拼合及三种大型化石发掘。

实现使用 Paper 的 [BrushableBlock.setItem](https://jd.papermc.io/paper/1.21.4/org/bukkit/block/BrushableBlock.html)，并清空 LootTable。物品的 CE custom_data、模型和名称随完整 ItemStack 保存，不只是保存一个图标名。

## 大型家具工序

~~~yaml
large-sites:
  dinosaur-fossil:
    furniture: elitefantasy:dinosaur_fosil_sand_0
    stages:
      - variant: ground
        tools: [elitefantasy:copper_shovel]
        hits: 2
      - variant: stage_1
        tools: [elitefantasy:big_brush]
        hits: 1
      - variant: stage_2
        tools: [elitefantasy:brush_bone]
        hits: 1
    final-drops:
      - item: elitefantasy:dinosaur_fosil_1
        amount: 1
        chance: 1.0
    break-material: SAND
    feedback: brush
    cooldown-ticks: 10
~~~

上面是“两铲才换模型”的自定义示例；发布默认配置仍是每阶段 hits: 1。variant 必须存在于对应 CE 家具中且不重复，hits 为 1..10000。tools 可允许多个 CE 工具。最终掉落逐条独立按 chance（0..1）判定，amount 为正整数。未完成拆除使用 break-material，而不是中间阶段物品。

每个家具共用冷却，不是每名玩家一个冷却。延迟操作执行前再次检查槽位、完整工具栈、玩家模式/位置、variant、阶段内进度以及当前配置，避免状态变化后免费推进。

不要给同一家具既配置 large-sites 又配置 toggles。运行中修改阶段数量/顺序请先在测试服确认；无法匹配当前 variant 的实例会拒绝继续操作，不猜测迁移。

## 修复和拼合

~~~yaml
restoration-recipes:
  clean-fish-one:
    name: 清理鱼化石部件一
    action: clean
    inputs:
      - item: elitefantasy:fish_destroyed_2
        amount: 1
    tools: [elitefantasy:brush_bone]
    tool-damage: 1
    output:
      item: elitefantasy:fish_clean_2
      amount: 1
  assemble-fish:
    name: 拼合完整鱼化石
    action: assemble
    inputs:
      - item: elitefantasy:fish_clean_2
        amount: 1
      - item: elitefantasy:fish_clean_3
        amount: 1
    tools: []
    tool-damage: 0
    output:
      item: elitefantasy:fish_clean_1
      amount: 1
~~~

最多两个材料条目，不区分左右顺序；多余种类的材料不匹配。输出一类物品，数量 1..64。清理和拼合使用 action: clean / assemble；tool-damage 大于零时必须配置工具。不要配置同材料、重叠工具条件的歧义配方。

预览只是显示，不是可取产物。确认时从持久化菜单材料中扣除，生成待交付产物，再发到背包。清理用刷子按配置扣固定耐久；拼合不消耗仍放在工具槽里的刷子。关闭菜单会返还这个刷子。

## 藏品与奖励

完整藏品键及默认 CE ID：

| 藏品键 | CE 成品 | 专用展示家具 |
|---|---|---|
| fish | elitefantasy:fish_clean_1 | elitefantasy:museum_fish |
| dinosaur | elitefantasy:dinosaur_fosil_1 | elitefantasy:museum_dinosaur |
| mob | elitefantasy:mob_fosil_1 | elitefantasy:museum_mob |
| shell_sand | elitefantasy:fossil_shell_1 | elitefantasy:museum_shell_sand |
| shell_stone | elitefantasy:fossil_shell_2 | elitefantasy:museum_shell_stone |

tracked-items 用于显示部件出土/清理记录，成品自动加入跟踪；只有本人产生对应成品的实际工序才解锁完整藏品。展示家具必须使用专用无掉落定义，不要改成玩家普通可拆家具。

~~~yaml
rewards:
  first_fish:
    name: 完整鱼化石首次收藏
    requires: [fish]
    items:
      - item: minecraft:emerald
        amount: 4
~~~

first_fish 等奖励键是永久领奖标识。调整名称、奖励内容不会让已领取玩家再领一次；**重命名 ID 相当于新增一项奖励**，不要用来调整排序。requires 列出的藏品必须全部解锁。

默认首次奖励 ID：first_fish、first_dinosaur、first_mob、first_shell_sand、first_shell_stone；整套 ID 为 series_vol1。捐赠唯一键是“馆 ID＋藏品 ID”；领奖唯一键是“玩家 UUID＋奖励 ID”。

## 保存位置与边界

- 方块 TileState：native_site、native_generation、native_item 及原版内藏 ItemStack。
- CE 家具：当前 variant。
- RA 实体 PDC：instance_version=2、stage_variant、stage_hits、museum_exhibit / museum_label。
- SQLite records：原版点、工作台、讲台/公共馆、展位。
- SQLite events/progress/unlocks：实际玩法事件及个人记录。
- SQLite reward_claims/donations：唯一领取和捐赠历史。
- SQLite escrows/deliveries/operations：材料托管、交付和扣料/出土凭据。

不能把这些介质当成一个硬件原子事务。正常运行以主线程顺序、SQLite 唯一约束和 GUI 锁防重；异常中断宁可冻结待核查，也不自动重发不确定物品。断服备份时一并保存世界、玩家数据、CraftEngine 数据和整个 RookieArcheology 数据目录。
