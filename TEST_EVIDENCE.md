# RookieArcheology 0.2.0 当前验证

## 本次结论

当前源码按全新插件处理，不包含旧配置探测、配置备份迁移、旧家具扫描或删除功能，也不提供 `/ra legacy`。大型化石直接按 CE 家具 ID、variant 和 `stage_hits` 工作，不依赖实例版本标记。

2026-09-02 在 Windows、Java 21 环境执行干净构建：

~~~powershell
.\gradlew.bat clean build --no-build-cache --console=plain
~~~

结果为 `BUILD SUCCESSFUL`。共执行 36 个 JUnit 测试，失败 0、错误 0、跳过 0；`e2e/mineflayer/v2.js` 也通过 Node 语法检查。

当前 JAR SHA-256：`d4bc949bcc523fba6678b76494cd70c985e39d928b23e3b4247a598ed5f5ea20`。

## 自动检查范围

- 当前配置、CE 物品、家具 variant、模型和纹理引用保持一致。
- 70 个 CE 物品、35 个家具定义、3 套大型发掘、5 个原版掉落池、3 条修复配方、5 件藏品和 6 个奖励定义通过一致性检查。
- 插件只声明 CraftEngine 硬依赖，没有 ItemsAdder/Oraxen 运行时依赖。
- `plugin.yml`、命令实现、主插件入口和源码结构均检查为无升级/清理入口。
- 分发 ZIP 只包含当前 JAR、CE 内容包、配置/安装文档和本轮 JUnit XML；不再携带其他 JAR 的 Mineflayer 报告。

## 尚未由本次构建证明的内容

删除兼容代码后尚未重新运行完整 Paper + CraftEngine + Mineflayer 实机流程，因此历史报告不能当成本 JAR 的通过结论。发布到正式服前应按 [SMOKE_TEST.md](SMOKE_TEST.md) 在隔离服重新执行原版刷洗、大型化石、修复菜单、奖励、博物馆和重启测试。

Mineflayer 也不能证明模型渲染。可疑方块内古物露出、紫黑贴图、家具视觉对齐、展品比例和灯具外观仍必须由真实 Minecraft 1.21.4 客户端人工验收。
