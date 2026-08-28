# RookieArcheology 冒烟测试报告

测试日期：2026-08-28  
测试环境：Windows 11、Java 21.0.8、Paper 1.21.4 build 232、CraftEngine 26.8.1

## 测试输入

- Paper JAR SHA-256：`5EE4F542F628A14C644410B08C94EA42E772EF4D29FE92973636B6813D4EAFFC`
- CraftEngine JAR SHA-512：`80357BD3205C1050A69AA048013CBED2AB76AE2DE8EC2DA138FC536C6D8E913CCBCA64E68A8CFBFA10BE4961A9CC0824A84E33B8680CF2D8C88EB6C84FBA184A`
- 服务端仅安装 CraftEngine 与 RookieArcheology，未安装 ItemsAdder 或 Oraxen。

## 已通过

| 验证项 | 结果 |
|---|---|
| Paper 1.21.4 + CraftEngine 26.8.1 启动 | 通过；Paper 识别 CraftEngine 26.8.1 与 RookieArcheology 0.1.0 |
| 无 ItemsAdder/Oraxen 依赖 | 通过；隔离服仅有上述两个插件 |
| CE 内容包加载 | 通过；载入 `rookie_archeology` 包、70 个 items、35 个 furniture |
| 插件注册表校验 | 通过；8 个考古点和 2 个开关家具全部能在 CE 中解析 |
| 家具配置合法性 | 通过；修正为包内联 loot 后，无无效 furniture 或缺失 template 警告 |
| `/ra reload` | 通过；重载后报告 8 个考古点、2 个开关、0 个错误 |
| `/ra debug` 控制台保护 | 通过；控制台执行时返回“仅玩家可用” |
| `/ce item give` 命令解析 | 通过；工具 ID 和参数被 CE 接受，在无在线玩家时仅返回“未找到玩家” |
| 16 阶段 variant 注册 | 通过；`ground → stage_1 … stage_15` 由自动测试验证顺序和引用 |
| variant 持久化 | 通过；放置 `elitefantasy:fossil_shell_stone_0` 的 `stage_15` 变体，完整停止并重启服务器后仍读取到同一家具 ID 和 `variant = stage_15` |
| 日志健康度 | 通过；最终启动、读取和正常停止过程中未出现 ERROR、SEVERE、Exception 或无效家具错误 |
| 自动测试 | 通过；8 项 JUnit 测试覆盖内容数量、工具耐久、站点引用、阶段顺序、资源引用、旧字段/外部模板隔离和冷却逻辑 |
| 资源静态校验 | 通过；65 个模型、33 张纹理、0 个缺失模型/纹理引用、0 个 Oraxen/ItemsAdder 资源差异 |

持久化测试读取到的 CE 字节数据包含 ASCII 序列：

```text
variant\0stage_15\0
```

这证明阶段由 CraftEngine furniture variant 写入实体持久化数据，而不是依赖 RookieArcheology 的额外数据库。

## 仍需客户端目视验收

以下项目需要真实 Minecraft 客户端、资源包加载和玩家输入，无法仅靠无头服务端证明视觉或手感，发布前应在测试服逐项点验：

- 资源包在客户端无紫黑方块，所有 65 个模型的比例、旋转和贴图显示正确。
- 左键正确/错误工具、潜行拆除、最终掉落、耐久扣除、ActionBar、声音和粒子符合预期。
- 大灯笼与小手电右键切换的显示效果正确。
- 普通家具实际破坏后掉落自身。
- 两名玩家同时快速点击时不会跳阶段或重复掉落。

静态配置、注册表和冷却单元测试已覆盖这些流程的主要约束，但客户端视觉与真实输入仍应作为最终人工验收环节。
