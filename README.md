# CBC-Stratagems 机械动力火炮：战略配备

Spread the managed democracy through out the overword.

基于 **Create: Big Cannons** 将 HELLDIVERS 2 战略配备的炮击编排系统引入 Minecraft，助你以绝地潜兵的方式掌控民主炮火之力。

> 当前状态：`v0.1.0` 测试版开发中，核心链路、统一时间线火力调度与游戏内终端/编辑器已实现，随附 12 个内置战备。
> 
> 纯粹 vibeCoding 模组，作者个人学习游玩使用，不保证兼容性和性能，也不对此项目承担任何权利责任。
> 
> 以下介绍由 AI 生成，可能包含过时和不准确信息。

## 核心特性

- **呼叫装置与指令输入**：主手持战略配备呼叫装置（`stratagem_device`）长按右键或通过可选快捷键打开输入面板，使用 `WASD` 输入无前缀冲突的方向指令；输入完成后装置原地切换为可投掷信标。
- **许可证解锁与独立冷却**：主手装置 + 副手许可证（`stratagem_license`）解锁对应战备；每个战备在服务端维护独立冷却。创造模式默认解锁全部已启用战备并免冷却，两项可通过服务端 gameplay 配置独立切换。
- **信标、光柱与投影 HUD**：信标落地生成标记实体（`stratagem_marker`），渲染红色信标光柱；玩家准星看向光柱时通过 2D 屏幕投影卡片展示战备图标、名称与抵达/打击倒计时。
- **统一时间线火力计划（`fire_plan.volleys`）**：支持多组齐射编排（起始时刻、连发、重复轮次）、4 种落点策略（`precise` / `random_area` / `vector_path` / `auto_lock`）以及自动寻路/固定方位弹道与阻隔校验。
- **CBC 与附属炮弹兼容**：从注册表选择大炮弹、机炮穿甲弹、高射榴弹和机枪弹。大炮弹支持引信、曳光与流体组件，机炮弹沿用 CBC 的曳光与引信行为。使用相同弹药接口的附属模组也可接入。
- **游戏内终端与编排编辑器**：通过战略配备终端方块（`stratagem_terminal`）查看目录与火力详情，并在权限允许时直接创建、复制、编辑、禁用或删除自定义战备（以 JSON 持久化到世界目录）。
- **数据包与资源包可定制**：战备定义支持 datapack JSON，屏幕主题与 Marker 卡片布局支持资源包覆盖，所有交互与打击节点均已预留自定义 `SoundEvent`。

## 运行与依赖版本

| 组件 | 版本 |
| --- | --- |
| Minecraft | `1.21.1` |
| NeoForge | `21.1.225` |
| Create | `6.0.10-280` |
| Create Big Cannons | `5.11.6+mc.1.21.1` |
| Ritchie's Projectile Library | `2.1.2` |

- Mod ID：`cbc_stratagems`
- Java 根包：`com.aeroseira.cbcstratagems`

## 快速开始

### 构建与启动

```bash
# 完整清理并构建
./gradlew clean build

# 启动开发客户端
./gradlew runClient
```

Windows 环境将 `./gradlew` 替换为 `gradlew.bat`。

### 游戏内常用调试命令

需要权限等级 `2`：

```mcfunction
# 获取指定战备的许可证（支持 Tab 自动补全当前已注册战备 ID）
/cbcstratagems license <stratagem_id> [count]

# 示例：获取轨道精准攻击与 120mm 弹幕许可证
/cbcstratagems license cbc_stratagems:orbital_precision_strike
/cbcstratagems license cbc_stratagems:orbital_120mm_he_barrage
```

12 个内置战备的定义位于 `src/main/resources/data/cbc_stratagems/cbc_stratagems/stratagems/`。

## 文档导航

| 文档 | 用途 |
| --- | --- |
| [design.md](design.md) | 权威技术设计与架构说明（模块边界、数据模型、网络协议、CBC 适配策略） |
| [docs/implementation-plan.md](docs/implementation-plan.md) | 里程碑归档、包与注册清单、下一阶段路线图与验证清单 |
| [docs/session-handoff.md](docs/session-handoff.md) | 当前工作区动态状态、手工测试进度与即时待办 |
| [AGENT.md](AGENT.md) | 仓库开发规范与 AI 协作硬性规则 |
| [docs/stratagem-concept.md](docs/stratagem-concept.md) | 原始玩法设想（历史基线） |
| [research/cbc-source-map.md](research/cbc-source-map.md) | CBC 与原版源码调研证据（历史归档） |

## 许可证

模组代码与原创音效采用 [MIT License](LICENSE)。声音库包含模组母带及经作者授权的 BAQjun/sbw-helldivers 音频。[上游项目](https://github.com/BAQjun/sbw-helldivers) · [逐事件来源与替换说明](resourcepacks/cbc_stratagems_hd2_audio_override/README.md)
