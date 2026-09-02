# 从 0.1.x 升级到 0.2.0

## 不可跳过：停服完整备份

新版不迁移旧考古/清理家具的阶段。已加载旧实例会在启动校验完成后删除，未加载的旧实例会在区块载入或完整清理时删除，不掉落物品。

**安装新 JAR 前先停服，备份所有世界及玩家数据、plugins/CraftEngine、plugins/RookieArcheology 和旧 JAR。** 正式清理不能靠撤销命令恢复；误删依赖这份备份。不要仅备份区域文件的一部分或只备份 SQLite。

本次开发只操作项目内的 .mineflayer-test 隔离服。最初备份在 .mineflayer-test/backups/pre-0.2-20260830-180601，包含测试世界、旧插件配置/包和旧版 JAR；并没有清理你的其他服务器。

## 替换顺序

1. 保持服务器关闭，移走旧 RookieArcheology JAR，安装 0.2.0 JAR，避免同一插件多版本并存。
2. 备份后替换 plugins/CraftEngine/resources/rookie_archeology 的整个内容包。不能把旧家具定义留在别的 CE 包中，也不要同时加载同 ID 的旧 Oraxen/ItemsAdder 包。
3. 旧 config.yml 含 0.1.x sites 段时，插件第一次启动会复制为 config-v0.1-backup-时间戳.yml，再启用 v2 默认文件。不保留旧字段的兼容解析。把仍需要的音效/掉落等设置按新格式手动整理到新版配置。
4. 启动后核对 CE 70 个物品、35 个家具定义和 RA 校验日志。
5. 执行 /ce reload all，重新生成并分发资源包。
   保留 CE 的 resource-pack.validation.enable=true 和 resource-pack.validation.fix-missing-texture=true：原包 7 个模型有 #missing 面引用，需要生成时的已有纹理修正；视觉效果另行验收。
6. 确认备份可用后执行完整清理，持续查看状态，最后核对审计日志：

~~~text
/ra legacy purge world
/ra legacy status
/ra legacy purge all
~~~

world 是实际世界名称。一次只运行一个完整清理任务；区块按批次载入，不生成新地形，不直接改写 .mca 内容。扫描区域文件的实体区块索引是只读操作，实体修改仍交由主线程和 CraftEngine 完成。大型世界可能需要较长时间，状态会显示已处理区块、删除数和失败数。

## 精确清理范围

仅以下八个 elitefantasy 家具 ID，且锚点**没有 instance_version >= 2 的新版标记**：

~~~text
elitefantasy:fish_destroyed_sand_1
elitefantasy:fish_destroyed_sand_6
elitefantasy:fossil_shell_sand_0
elitefantasy:dinosaur_fosil_sand_0
elitefantasy:mob_fosil_sand_1
elitefantasy:fossil_shell_stone_0
elitefantasy:fish_destroyed_2
elitefantasy:fish_destroyed_3
~~~

新的三种大型考古点由真实家具物品放置时写入 v2 标记，因此同 ID 的新版实例不清理。不能用 CE 调试 spawn-furniture 绕过放置事件制造“新”考古点；这类无标记实例按旧实例处理。

清理优先调用 CE 移除家具及其已确认所属碰撞体。已被删除定义、没有活跃 CE 实例的情况只删除确认了白名单 ID 的锚点；CE 会处理区块载入时带自身碰撞标记的旧碰撞实体。**不会扫附近屏障或杀附近所有实体。** 对归属无法确认的历史孤立屏障不会冒险删除，需要结合备份人工核查。

日志以 LEGACY_PURGE 开头，包含家具 ID、锚点 UUID、世界和坐标；失败有异常记录。区块载入时保留兜底清理，完整扫描也会输出总数。没有“转换进度后保留”的分支。

## 明确保留什么

- 玩家背包里的所有旧物品。
- 完整化石和普通装饰家具。
- 所有原模型、纹理和 elitefantasy 物品 ID。
- 新版带标记的大型化石及其阶段内进度。
- 公共馆贡献、个人图鉴和已领取奖励等 0.2.0 数据。

被废弃的五种放置行为是普通鱼沙土点两种、沙土贝壳一点、旧鱼骨清理点两种。它们的物品仍能显示原模型，但不再作为家具使用。普通考古请登记原版可疑沙子/沙砾；鱼骨请使用实体修复台。

## 异常中断与恢复

保存日志和数据库后，使用 /ra debug reviews 查看冻结的 transaction / delivery / escrow ID。REVIEW 不能由普通领取菜单取走；不要自动补偿，因为扣料、玩家存档、世界保存可能处在不同时间点。

正常待领取 PENDING 可以使用 /ra claim 或 /ra claim all，背包不足会继续保留。DELIVERED 和已领奖唯一记录不能通过 /ra reload 重置。

若需要回退版本，先停服，恢复同一时间点的世界、玩家数据、CraftEngine 数据、RA 数据和旧包/JAR；只换回 JAR 无法复原已删除实例，也无法保持物品数量一致。
