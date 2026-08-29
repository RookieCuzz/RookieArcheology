# Mineflayer 端到端测试

这套测试让 Mineflayer 作为 Minecraft 1.21.4 协议客户端真实登录 Paper，发送装备、视角、左键 `ATTACK`、右键 `INTERACT_AT`、潜行和命令数据包。它不是直接调用 RookieArcheology Java 方法的模拟测试。

## 安全前提

只在一次性测试服运行。第一阶段会强制加载测试区块、填充 `x=-2..80, y=100, z=-6..9` 的平台、传送玩家、清空背包，并清除每个测试锚点 5 格内的非玩家实体。不要对生产世界执行。

测试脚本固定连接：

- 地址：`127.0.0.1:25570`
- Minecraft：`1.21.4`
- 测试玩家：`RookieE2E`
- 认证：`offline`，仅用于本机隔离测试服
- CraftEngine：`26.8.1`
- RookieArcheology：`0.1.2`

服务端应只安装 CraftEngine 和 RookieArcheology，将 `RookieE2E` 写入 `ops.json`，并让 CraftEngine 内容包在启动时正常加载。待测 JAR 必须位于项目的 `build/libs/RookieArcheology-0.1.2.jar`，脚本会把它的 SHA-256 写入报告。

## 运行

安装锁定版本的依赖：

```powershell
cd e2e\mineflayer
npm ci
```

启动一次性服务器并等待控制台出现 `Done`，然后运行第一阶段：

```powershell
npm run test:phase1
```

第一阶段应以 `phase-complete PASS` 结束，报告总状态暂时是 `AWAITING_RESTART`。此时用服务端 `stop` 命令完整保存并关闭服务器；不要删除世界，也不要使用插件热重载代替重启。

用同一个世界重新启动服务器，等待 `Done` 后运行：

```powershell
npm run test:phase2
```

第二阶段会读取第一阶段留下的坐标和预期状态，验证家具 variant 与玩家工具耐久跨重启保存，再从第 4/16 阶段实际采集到结束。成功时报告顶层 `status`、两个 phase 以及全部 assertion 都应为 `PASS`。

## 证据

- `evidence/mineflayer-e2e-report.json`：结构化环境、断言、实体快照、阶段、耐久和掉落结果。
- `evidence/mineflayer-e2e-transcript.log`：带时间戳的聊天、目标实体和发出的 `use_entity` 数据包记录。
- `evidence/mineflayer-e2e-initial-failure.*`：修复前首次真实客户端运行留下的残留基座、Shulker 和 Interaction 回归证据。

Mineflayer 能验证协议实体的位置、类型、元数据和交互结果，但不会像 Mojang 客户端那样渲染服务器资源包。PNG 像素、模型美术比例及音效/粒子的主观效果仍需真人客户端目视、试听一次。
