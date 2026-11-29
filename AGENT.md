# AGENT.md - CBC-Stratagems 仓库工作指引

## 仓库定位与当前阶段

**CBC-Stratagems** 是一个面向 **NeoForge 1.21.1** 的 Minecraft 模组仓库，实现类似《绝地潜兵 2》的战略配备呼叫系统，并通过 **Create Big Cannons (CBC)** 发射炮弹执行火力打击。

- 前置阶段（玩法设想、CBC 源码调研、初版设计、核心链路 M1–M12）已完成。
- 当前仓库处于 **v0.1.x 迭代开发阶段**：可以直接进行缺陷修复、架构重构、功能实现与内容扩展，但所有改动必须遵守下方架构红线并保持文档同步。

## 文档职责地图（开工前先查对应文档）

| 文档 | 职责 | 何时阅读 / 更新 |
| --- | --- | --- |
| `design.md` | **权威架构与技术设计**（系统边界、数据格式、网络协议、交互状态机、CBC 适配策略） | 改核心逻辑、数据模型、网络包或 UI 架构前必读；改动后同步更新 |
| `docs/implementation-plan.md` | **代码地图、路线图与验收清单**（实际包结构、注册清单、已归档里程碑、下一阶段排期） | 认领下一阶段任务或新增注册项/模块时阅读并更新 |
| `docs/session-handoff.md` | **轻量动态交接记录**（未提交状态、近期变更、当前待验证项） | 每次会话开始必读，结束时按需刷新 |
| `research/cbc-source-map.md` | CBC 与原版源码调研证据（只读归档） | 涉及 CBC 内部发射/组件/属性行为时查阅；补充新调研结论须附源码路径与行号 |
| `docs/stratagem-concept.md` | 原始玩法设想与范围边界（只读归档） | 确认核心玩法边界和非目标功能 |

## 硬性工程规则

### 1. 平台与范围边界
- **目标版本优先 NeoForge 1.21.1**：不提前引入 Forge 1.20.1 兼容层。
- **严守非目标边界**：`docs/stratagem-concept.md` 中标记为未来扩展的非火力打击功能（如支援炮台、装备补给）当前只保留架构扩展点，不擅自实现。

### 2. CBC 兼容性红线
- **禁止修改或复制 CBC 源码**，禁止直接调用 `MountedBigCannonContraption#fireShot` 或复制炮管装填/后坐/故障逻辑。
- **禁止假设未验证的 CBC 内部 API**：若需新增 CBC 交互，必须先查证源码并在 `research/cbc-source-map.md` 留痕；找不到直接能力时先明确说明，再设计适配方案。
- **附属模组兼容优先**：炮弹一律通过注册表 `ItemStack`（大炮弹用 `ProjectileBlock<?>` 方块物品，机炮弹用 CBC 弹头或弹药物品工厂）接入，不硬编码炮弹实体白名单，不在本模组复制炮弹伤害/穿深/爆炸数值。
- **CBC 内部类严格隔离在 `compat/cbc/`**：所有对 `rbasamoyai.createbigcannons.*` 的直接引用都必须放在 `com.aeroseira.cbcstratagems.compat.cbc` 包内，严禁在其他包新增越界导入（当前已实现全仓严格隔离）。

### 3. 核心架构不变式
- **单一调度源**：`StratagemFirePlan`（`volleys`）的开火时刻展开、总发数与总时长统计必须统一调用 `StratagemFireSchedule`，严禁在服务端实体、终端或编辑器中复制计算逻辑。
- **服务端权威**：解锁状态、冷却、WASD 指令匹配、环境与阻隔校验、炮弹发射、自定义战备保存权限一律以服务端为准；客户端缓存与预校验仅用于即时反馈。
- **网络协议显式版本化**：增删改网络包或 `StreamCodec` 字段时，必须同步递增 `ModPackets.PROTOCOL_VERSION` 并更新 `design.md`。
- **数据向后兼容**：修改战备 JSON Schema 时，尽量在 Codec decode 层兼容既有格式，或明确标注破坏性变更与迁移方式。

### 4. 修改、测试与交接规范
- 代码改动完成后，至少执行 `./gradlew clean build` 验证编译与打包通过；涉及游戏内交互、渲染或资源热重载的改动，须在交接清单中写明手工验证步骤。
- 架构决策、数据格式、网络协议或阶段状态发生变化时，同步更新 `design.md`、`docs/implementation-plan.md` 与 `docs/session-handoff.md`，避免文档与代码漂移。
