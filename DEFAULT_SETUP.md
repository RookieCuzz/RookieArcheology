# 默认配置：从零布置一套可玩的考古区

本示例使用内置物品，不需要添加模型、配方插件或数据库服务。配置不会自动建造场景；管理员选好位置后手动绑定即可。

## 1. 先应用配置

新安装：首次启动自动生成带中文注释的 plugins/RookieArcheology/config.yml。

已有服务器：先备份原配置，把新默认配置 native-pools 下的 riverbank、beach、mixed 三个条目合并进去，再执行 /ra reload。不要复制出第二个 native-pools 根节点，不要覆盖自己的工具、配方、奖励或冷却设置。已有点的古物不会随重载重新抽取。

分发 ZIP 提供 config.example.yml 作对照；另有独立的 RookieArcheology-0.2.0-config.yml。升级 JAR 不会自动合并或覆盖已存在的 config.yml。

## 2. 普通考古点

管理员先手动放置可疑沙子或可疑沙砾，并确保下面有支撑方块。每条命令都要对准一个尚未登记的新方块：

| 用途 | 掉落池 ID | 鱼部件一 | 鱼部件二 | 沙土贝壳 |
|---|---|---:|---:|---:|
| 鱼化石教学 | fish | 50% | 50% | — |
| 贝壳教学 | shell | — | — | 100% |
| 河岸 | riverbank | 40% | 40% | 20% |
| 海滩 | beach | 10% | 10% | 80% |
| 混合遗址 | mixed | 1/3 | 1/3 | 1/3 |

鱼部件一/二分别为 elitefantasy:fish_destroyed_2 / fish_destroyed_3；贝壳为 elitefantasy:fossil_shell_1。各池均可绑定可疑沙子或沙砾；名称不限制生物群系，也不自动刷点。

~~~text
/ra site create tutorial_fish_01 fish
/ra site create tutorial_shell_01 shell
/ra site create river_01 riverbank
/ra site create beach_01 beach
/ra site create ruins_01 mixed
~~~

以上是五个独立点的示例，不要对着同一个方块连续执行全部命令。玩家拿原版刷子、大刷或骨刷，持续右键即可。每次创建/重置只选一件古物，刷出后留下普通沙子或沙砾。

管理员需要复用同一个位置时：

~~~text
/ra site reset river_01
/ra site remove river_01
~~~

重置只允许空气、该点的可疑方块或对应普通沙/砾，不能覆盖其他建筑。没有自动刷新；remove 是解除登记并清空仍埋在该点的古物，不是赠送古物。

## 3. 三种大型化石与工具

用下列命令发放后，让管理员手持家具物品实际放置。把 <玩家名> 替换成真实玩家名；不要使用 CE 调试 spawn-furniture 绕过放置事件。

~~~text
/ce item give <玩家名> elitefantasy:dinosaur_fosil_sand_0 1
/ce item give <玩家名> elitefantasy:mob_fosil_sand_1 1
/ce item give <玩家名> elitefantasy:fossil_shell_stone_0 1
/ce item give <玩家名> elitefantasy:copper_shovel 1
/ce item give <玩家名> elitefantasy:big_brush 1
/ce item give <玩家名> elitefantasy:brush_bone 1
/ce item give <玩家名> elitefantasy:archeology_pickaxe 1
~~~

恐龙、生物均按“铜铲 → 大刷 → 骨刷”左键推进；岩石贝壳前 12 个阶段用镐、接着 3 个阶段用大刷、最后用骨刷。每阶段默认一次有效操作、家具级冷却 10 ticks。

希望挖得更久时，只改对应 stages 条目的 hits，例如将恐龙 ground.hits 改为 3；保留原 variant、工具 ID 和阶段顺序。每次有效操作仍消耗一点耐久。不要用新增模型阶段来表示同阶段操作次数。

## 4. 修复台

放置一张原版工作台，对准后：

~~~text
/ra station add restoration_01
~~~

右键打开菜单，在背包内点击材料/骨刷放入，再点击绿色确认按钮。默认已经有三条配方：

- 未清理部件一 + 骨刷 → 干净部件一，消耗 1 点骨刷耐久。
- 未清理部件二 + 骨刷 → 干净部件二，消耗 1 点骨刷耐久。
- 干净部件一 + 干净部件二 → 完整鱼化石，不需要工具。

预览不能拿走；背包满不扣料；关菜单返还材料，无法立即返还的用 /ra claim 领取。这里没有额外的原版合成表。

## 5. 公共博物馆与五个展位

先自行建造馆舍、放一个讲台，对准讲台：

~~~text
/ra museum create public_museum 公共考古博物馆
~~~

再放五个不同的实体展台方块，展台上方留空。分别对准每个展台执行一条命令：

~~~text
/ra museum exhibit set public_museum fish
/ra museum exhibit set public_museum dinosaur
/ra museum exhibit set public_museum mob
/ra museum exhibit set public_museum shell_sand
/ra museum exhibit set public_museum shell_stone
~~~

玩家必须右键这个讲台，在入口菜单捐赠完整藏品。每馆每种收一件，署名永久保存；远程 /ra museum public_museum 只查看。只有收到捐赠的展位才会出现专用展品，不需要自己再摆一份化石家具。

~~~text
/ra museum disable public_museum
/ra museum enable public_museum
~~~

停用只撤下展示，不退还捐赠、不清空贡献记录；再次启用会恢复。保护范围仅登记设施/展位/展品，不是整片馆舍领地。

## 6. 玩家验收

用生存模式亲手刷出两个鱼部件、清理并拼合；再完成沙土贝壳及三种大型化石。购买或拾取成品、捐赠本身、创造模式操作不会解锁玩法奖励。

~~~text
/ra journal
/ra rewards
/ra claim
/ra museum public_museum
~~~

默认五项首次收藏各 4 颗绿宝石；全套额外 8 颗和一把考古镐。奖励 ID 沿用 first_fish 等原有稳定标识，不能通过改名调整顺序。检查登记和阶段时使用 /ra debug。

这是一套默认布置说明，不会代替世界备份。0.1.x 升级的旧实例删除规则仍然适用，请先阅读 UPGRADING.md。
