# RookieArcheology

基于 CraftEngine 的独立考古玩法插件，迁移自 **Unearth & Discover Vol.1** 的模型和纹理资源。

- Paper 1.21.4
- Java 21
- CraftEngine 26.8.1
- 插件版本 0.1.2
- Java 包名 `com.cuzz.rookiearcheology`
- 不依赖 ItemsAdder 或 Oraxen

## 已实现内容

- 70 个 CraftEngine 物品定义，保留 `elitefantasy:*` ID 与原模型路径。
- 35 个可放置 CraftEngine 家具。
- Archaeology Pickaxe、Copper Shovel、Big Brush、Brush Bone 四种耐久工具。
- 鱼化石、恐龙化石、生物化石、贝壳化石和石头贝壳化石考古流程。
- 石头贝壳化石完整的 `ground → stage_1 … stage_15` 顺序。
- 鱼骨刷洗流程。
- 大灯笼和小手电的右键开关变体。
- 正确工具推进、错误工具阻止、潜行加错误工具拆除。
- 家具级 10 tick 默认冷却，防止多人快速点击导致跳阶段或重复掉落。
- 成功推进消耗 1 点耐久；错误工具和冷却点击不消耗耐久。
- 阶段直接保存在 CraftEngine 家具 variant 中，重启后由 CraftEngine 持久化。
- 家具显示与碰撞箱共用 CE 原生锚点，不再套用旧 Oraxen `fixed` 展示变换。
- 家具阶段切换和移除延迟到事件后的下一 tick；最终采集和拆除会先向所有 CE 跟踪玩家隐藏虚拟展示/碰撞实体，再移除家具，并在第 1、5 tick 复查实体与孤儿碰撞箱。
- `/ra reload` 与 `/ra debug`。

## 安装

1. 使用 Java 21 运行 Paper 1.21.4，并安装 CraftEngine 26.8.1。
2. 将 `build/libs/RookieArcheology-0.1.2.jar` 放入服务器 `plugins` 目录。
3. 将 `craftengine-pack` 的内容复制到：

   ```text
   plugins/CraftEngine/resources/rookie_archeology/
   ```

   该目录下应直接包含 `pack.yml`、`configuration` 和 `resourcepack`。

4. 从 0.1.0/0.1.1 升级到 0.1.2 时必须同时替换插件 JAR 和 CE 内容包，然后完整重启服务器；若以后只更新 CE 内容包，可执行 `/ce reload all`，若只更新本插件 `config.yml`，可执行 `/ra reload`。
5. 让玩家重新接受服务器资源包。

完整分发包 `build/distributions/RookieArcheology-0.1.2-dist.zip` 已按上述服务器目录结构整理，可直接解压到服务端根目录后检查路径。

## 发放与放置

本插件不提供重复的 give 命令，使用 CraftEngine 命令。例如：

```text
/ce item give <玩家> elitefantasy:archeology_pickaxe 1
/ce item give <玩家> elitefantasy:copper_shovel 1
/ce item give <玩家> elitefantasy:big_brush 1
/ce item give <玩家> elitefantasy:brush_bone 1
/ce item give <玩家> elitefantasy:fossil_shell_stone_0 1
```

玩家手持家具物品放置。第一版不会自动生成世界考古点，也不注册配方。

## 默认玩法

- 左键考古家具并使用正确工具：推进一个阶段。
- 使用错误工具：取消破坏，并在 ActionBar 显示所需 CE 工具 ID。
- 潜行左键并使用错误工具：拆除考古点，未完成沙土掉落沙子、石头点掉落石头、刷洗点掉落骨头。
- 最终阶段再次使用正确工具：移除家具，只生成配置的最终化石掉落。
- 右键大灯笼或小手电：切换 `ground` / `lit` 变体。
- 普通展示家具由 CraftEngine 自身的家具掉落表掉落自身。

默认工具耐久：

| 工具 | CE ID | 载体 | 耐久 |
|---|---|---|---:|
| Archaeology Pickaxe | `elitefantasy:archeology_pickaxe` | `IRON_PICKAXE` | 512 |
| Copper Shovel | `elitefantasy:copper_shovel` | `IRON_SHOVEL` | 256 |
| Big Brush | `elitefantasy:big_brush` | `BRUSH` | 256 |
| Brush Bone | `elitefantasy:brush_bone` | `BRUSH` | 128 |

## 配置

玩法配置位于插件数据目录的 `config.yml`。每个 `sites` 条目可以设置：

- `furniture`：CE 家具 ID。
- `tools`：允许推进的 CE 工具 ID 列表。
- `stages`：按顺序排列的 CE variant 名称。
- `final-drops`：最终 CE 物品、数量和概率。
- `break-material`：潜行拆除的原版掉落。
- `feedback`：音效与粒子配置名称。
- `cooldown-ticks`：可选的单考古点阶段冷却；省略时使用全局 10 ticks。

`/ra debug` 会显示玩家当前指向家具的 CE ID、variant、阶段、工具和该家具剩余冷却。命令权限为 `rookiearcheology.admin`，默认仅 OP 拥有。

## 构建与校验

```powershell
.\gradlew.bat clean build
```

产物：

```text
build/libs/RookieArcheology-0.1.2.jar
build/distributions/RookieArcheology-0.1.2-dist.zip
```

重新读取原 Oraxen 清单并生成 CE 配置：

```powershell
.\tools\Generate-CraftEngineConfig.ps1
```

校验 JSON、父模型、纹理引用以及 Oraxen / ItemsAdder 资源差异：

```powershell
.\tools\Validate-Assets.ps1
```

校验报告位于 `craftengine-pack/ASSET_VALIDATION.md`。当前迁移结果为 65 个模型、33 张纹理、0 个缺失引用；原配置里复用其他模型的四个 ID 会在报告中明确保留，不会伪造缺失模型。

项目已在隔离的 Paper 1.21.4 build 232 + CraftEngine 26.8.1 服务端通过 Mineflayer 4.38.0 真实协议测试：15/15 个场景、168/168 条断言通过。测试覆盖客户端左/右键数据包、全部考古流程、耐久与掉落、同 tick 连击、灯具切换、潜行拆除、普通家具掉落、跨重启持久化以及最终实体清理。完整结论见 `SMOKE_TEST.md`，可复现步骤见 `e2e/mineflayer/README.md`。

## 目录

```text
RookieArcheology/
├─ src/main/java/                 Paper 插件源码
├─ src/main/resources/            plugin.yml 与默认玩法配置
├─ src/test/java/                 内容包和冷却测试
├─ craftengine-pack/
│  ├─ pack.yml
│  ├─ configuration/items/
│  ├─ configuration/furniture/
│  └─ resourcepack/assets/elitefantasy/
├─ e2e/mineflayer/                真实 Minecraft 协议端到端测试与证据
├─ tools/                         CE 配置生成与资源校验脚本
└─ build.gradle.kts
```

CraftEngine 参考：[Item Models](https://xiao-momi.github.io/craft-engine-wiki/configuration/item/models/)、[Item Data](https://xiao-momi.github.io/craft-engine-wiki/configuration/item/data/)、[API](https://xiao-momi.github.io/craft-engine-wiki/api/)。
