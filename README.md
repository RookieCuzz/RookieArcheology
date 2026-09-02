# RookieArcheology 0.2.0

基于 Paper 1.21.4、Java 21、CraftEngine 26.8.1 的考古插件，包名 com.cuzz.rookiearcheology。只有 CraftEngine 是插件依赖；SQLite 使用 Paper 随附的 JDBC 驱动，不需要数据库服务。

普通考古走原版可疑沙子/沙砾，大型化石保留自定义模型与分工序工具，之后在实体修复台清理、拼合，再解锁个人图鉴、领取一次性奖励、向公共馆捐赠。

## 安装和升级

**0.1.x 升级必须先停服备份世界。旧考古/鱼骨清理实例会被删除，不转换阶段。** 先阅读 [UPGRADING.md](UPGRADING.md)，不要直接覆盖生产服。

1. 将 RookieArcheology-0.2.0.jar 放入 plugins，并移走旧版同名插件 JAR。
2. 将独立内容包的 pack.yml、configuration、resourcepack 放到 plugins/CraftEngine/resources/rookie_archeology 下。替换旧包，不要同时加载两份相同命名空间的内容。
3. 完整重启服务器。首次自动生成 plugins/RookieArcheology/config.yml；识别到 0.1.x 的旧 sites 格式时，先备份旧文件再启用新版默认配置。
4. 执行 /ce reload all 生成、应用 CE 资源包，让真实客户端重新接受资源包。仅修改 RA 配置时执行 /ra reload。
5. 检查日志的 “Validated CE content: 3 large sites, 5 artifacts.”，并按 [SMOKE_TEST.md](SMOKE_TEST.md) 验收。

分发 ZIP 按服务器目录布局打包；独立 CE 包 ZIP 解压后，把 rookie_archeology 目录放进 CraftEngine/resources。源码与构建脚本不需要安装到服务器。

## 管理员快速布置

可以直接照 [DEFAULT_SETUP.md](DEFAULT_SETUP.md) 布置一套教学点、河岸/海滩遗址、修复台和五展位公共馆。默认配置已附中文注释，并增加 riverbank、beach、mixed 三个可选掉落池；不会自动覆盖已有 config.yml 或生成世界设施。

### 普通考古点

先放一个原版可疑沙子或可疑沙砾，对准它执行：

~~~text
/ra site create river_fish fish
/ra site create beach_shell shell
/ra site reset river_fish
/ra site reset all
/ra site remove river_fish
~~~

每次创建或手动重置，只按权重抽取一件 CE 物品，清空原战利品表后写进 BrushableBlock。普通刷子、大刷、骨刷都可以持续右键刷洗；进度回退、完成后的沙/砾、坠落和刷子耐久由原版处理。插件不再补发另一份掉落。

默认 fish 池等概率产出 elitefantasy:fish_destroyed_2 / fish_destroyed_3；shell 池产出 elitefantasy:fossil_shell_1。未登记的可疑方块不受接管。

重置/解除登记可分批载入已有区块，不生成新区块。重置只允许空气、对应普通沙/砾、该点自己的可疑方块；建筑、其他登记设施和家具会被跳过并提示。解除登记会清空该点仍在原方块内的古物，并留下对应普通沙/砾。

### 大型化石

~~~text
/ce item give <玩家> elitefantasy:dinosaur_fosil_sand_0 1
/ce item give <玩家> elitefantasy:mob_fosil_sand_1 1
/ce item give <玩家> elitefantasy:fossil_shell_stone_0 1
/ce item give <玩家> elitefantasy:copper_shovel 1
/ce item give <玩家> elitefantasy:big_brush 1
/ce item give <玩家> elitefantasy:brush_bone 1
/ce item give <玩家> elitefantasy:archeology_pickaxe 1
~~~

使用家具物品实际放置，土石造型按 90° 对齐。不要用 CE 的调试 spawn-furniture 命令创建考古点：它绕过玩家放置事件，不会取得新版实例标记。

- 恐龙、生物：ground 铜铲 → stage_1 大刷 → stage_2 骨刷完成。
- 岩石贝壳：ground 到 stage_11 用考古镐；stage_12 到 stage_14 用大刷；stage_15 用骨刷完成。
- 每阶段默认一次有效左键，可配置 hits。每次有效操作消耗一次工具耐久，家具级默认冷却 10 ticks；错误工具不消耗。
- 潜行并使用当前阶段的错误工具左键，可拆除成沙子/石头。
- 最后操作移除家具和 CE 所属碰撞体，只掉最终化石；最后操作者记录出土。
- variant 存在 CE 中；阶段内命中次数、新版实例标记存在锚点实体 PDC 中。

### 修复台

放置原版工作台，对准后执行：

~~~text
/ra station add restoration_1
/ra station remove restoration_1
~~~

右键登记的工作台打开 27 格菜单。左键背包材料放入一组、右键放入一个；点击材料/工具槽可取回。两个材料槽、一个骨刷槽、只读预览和绿色确认按钮分别处理材料与操作；Shift、数字键、拖拽、双击、丢弃键不转移菜单物品。

默认清理两种鱼骨分别得到 fish_clean_2 / fish_clean_3，各消耗一个部件和一点骨刷耐久；两种干净部件各一件拼合 fish_clean_1，不额外消耗工具或黏合材料。背包不足不扣料。关闭、断线、死亡、关闭插件都会退回未消耗材料；不能立即退回时保存在 /ra claim。不会注册原版或 CE 合成配方。

### 公共博物馆

放置讲台作为入口，对准执行；再对准各个实体展台方块登记其顶部展位：

~~~text
/ra museum create city_museum 城市考古馆
/ra museum exhibit set city_museum fish
/ra museum exhibit set city_museum dinosaur
/ra museum exhibit unset city_museum fish
/ra museum disable city_museum
/ra museum enable city_museum
~~~

藏品键是 fish、dinosaur、mob、shell_sand、shell_stone。每个馆每种只收一件。玩家必须在入口菜单捐赠；远程命令只查看，不能捐赠。捐赠永久消耗成品，记录贡献者和时间，不可取回，也不直接解锁个人奖励。

已收录的藏品用专用无掉落 CE 家具展示，并显示贡献者。缺失展品会按记录恢复；重载区块、重启不会重复生成。登记的入口、修复台、展台及展品受保护，但周围建筑不属于领地保护。停用只撤下展品，保留捐赠、贡献和领奖记录；启用后恢复展示。

## 玩家命令和奖励

~~~text
/ra journal
/ra rewards
/ra claim
/ra claim all
/ra museum
/ra museum city_museum
~~~

五种完整藏品分别是完整鱼、恐龙、生物、沙土贝壳、岩石贝壳。只计算本人实际出土、清理、拼合；购买、拾取、借用成品、家具拆装、捐赠不产生解锁。买来的部件可以由本人继续加工。创造模式操作不推进图鉴。

奖励必须手动点击菜单领取。默认每种首次解锁 4 颗绿宝石；全五种额外 8 颗绿宝石及一把考古镐。稳定奖励 ID 按玩家 UUID 记录，只能领取一次，重载或重启不会清零。

管理命令还包括 /ra reload、/ra debug、/ra legacy purge <world|all>、/ra legacy status。/ra debug reviews 列出需要人工核查的中断事务。

权限 rookiearcheology.admin 默认 OP；rookiearcheology.use 默认所有玩家。普通玩家使用菜单不需要管理权限。

## 数据与故障处理

本地 rookie-archeology.db 保存登记、个人记录、馆藏、奖励领取、操作凭据、菜单暂存和待领取物品。原版古物本身在方块实体中；家具状态在世界/CE 中，因此只备份数据库不够。

操作先保存扣料/交付凭据，再进行物品交付。数据库失败不继续执行相应扣料或发奖。跨世界、背包和 SQLite 不可能做到硬件级共同原子提交；无法确认的崩溃事务冻结为 REVIEW，**绝不自动补发**。管理员应保存数据库、世界/玩家数据和日志，核对对应 UUID/事务 ID 后处理，不能批量把 REVIEW 改成 PENDING。

本版不自然生成或自动刷新考古点，不提供个人馆、经济、外部注册 API。管理员负责布置实体设施和展位。

## 配置、资源和构建

详见 [CONFIGURATION.md](CONFIGURATION.md)。内容包保留 70 个物品、30 个玩家可放置家具，加上 5 个博物馆专用家具定义；复用原 65 个模型、33 张纹理，不制作不存在的模型。五个废弃普通考古/鱼骨清理家具不再可放置，但其物品、模型和纹理保留。

~~~powershell
.\gradlew.bat build --console=plain
pwsh -File tools/Generate-CraftEngineConfig.ps1
pwsh -File tools/Validate-Assets.ps1
~~~

配置生成脚本需要工作区原始 Oraxen 物品配置作为迁移输入，不是运行时依赖；不会恢复已废弃家具定义。资源复用关系及差异见内容包 ASSET_VALIDATION.md。

原模型有 7 份文件含 #missing 面纹理引用；保留 CraftEngine 的 resource-pack.validation.enable=true 和 resource-pack.validation.fix-missing-texture=true。CE 会在生成时使用已有纹理修正，源资源报告明确保留这 7 条警告。自动修正不代表视觉验收通过，详见 TEST_EVIDENCE.md。

构建输出：

- build/libs/RookieArcheology-0.2.0.jar
- build/distributions/RookieArcheology-0.2.0-craftengine-pack.zip
- build/distributions/RookieArcheology-0.2.0-dist.zip
- build/distributions/RookieArcheology-0.2.0-config.yml（独立默认配置）

自动化测试及真实客户端视觉验收是不同项目。当前默认配置补充的验证见 [DEFAULT_CONFIG_VERIFICATION.md](DEFAULT_CONFIG_VERIFICATION.md)；初始构建的完整玩法基线见 [TEST_EVIDENCE.md](TEST_EVIDENCE.md)。Mineflayer 不证明模型渲染、古物露出或像素级对齐正确。
