# CBC-Stratagems 实现与迭代规划

> 本文档维护仓库的**实际代码地图、已完成里程碑归档、v0.2.0 初版可玩版本开发计划、后续路线图与验收清单**。
> 系统架构与协议规范见 [`design.md`](../design.md)；当前会话动态进度见 [`docs/session-handoff.md`](session-handoff.md)。

---

## 1. 实际代码结构地图

Java 根包：`com.aeroseira.cbcstratagems`

```text
com.aeroseira.cbcstratagems
  CBCStratagems.java                 # 模组入口与服务端/通用注册
  CBCStratagemsClient.java           # 客户端事件、渲染器与主题重载注册
  block/
    StratagemTerminalBlock.java      # 2 格水平战略配备终端方块
  client/
    StratagemClientState.java        # 客户端战备/玩家/输入状态缓存
    StratagemInputClient.java        # WASD 捕获、移动抑制、会话与听觉反馈
    StratagemInputOverlay.java       # 左侧可滚动战备列表、方向码与状态横幅
    StratagemMarkerOverlay.java      # 光柱 2D 屏幕投影卡片（图标/名称/倒计时）
    StratagemMarkerRenderer.java     # Marker 3D 红色信标光柱渲染
    StratagemTerminalScreen.java     # 终端目录与火力计划预览界面
    StratagemEditorScreen.java       # 四区自定义战备编排编辑器
    EditorNumericField.java          # 步进与直接输入共用的数值解析、夹限与方位角回绕
    vfx/
      StrikeImpactVfx.java           # 客户端粒子预算与事件订阅
      ImpactPlume.java / ImpactGround.java / ImpactParticle.java / ImpactTrail.java
      ImpactGeometry.java / ImpactSceneCopy.java / ImpactFeedback.java
    ui/
      StratagemUiTheme.java / InputOverlayTheme.java  # 三段主题同步重载
      StratagemScreen.java           # 管理屏基类（统一背景/标题/音效）
  compat/cbc/
    CbcProjectileLauncher.java       # CBC 炮弹构造、组件写入与发射适配
    CbcProjectileLaunchResult.java   # 发射结果枚举
    CbcProjectileCatalog.java        # 大炮弹、机炮弹、引信及 CBC 曳光弹头目录
    CbcLaunchModifiers.java / mixin/ # 实体同步、飞行、跳弹与命中粒子
    CbcBlockImpactPacket.java / CbcBlockImpactClient.java # CBC 方块命中播放
    CbcStrikeShells.java / CbcStrikeShellsClient.java  # 专用弹注册、属性与渲染
    StrikeShellFuzeRenderer.java                       # 放置引信与 Flywheel 实例共享物品引信模型
    StrikeShellBlock.java / StrikeShellProjectile.java  # CBC 装填、引信与打击回调
  destruction/                       # 分世界任务、服务器共享预算、常规射线开挖、核爆同心环单遍掘进、三维球壳、遮挡与扩展事件
    CanopySweep.java                     # 常规与核爆共用的逐格树冠清理与掩体检查
    NuclearDestruction.java / ThermalFlash.java / FusionEmp.java / NuclearSurface.java
    CraterProfile.java / CraterPlanner.java / ReliefEnvelope.java  # 爆心基准碗底、原始海床耦合与外圈削坡
    NuclearCrater.java / IgnitionTerrain.java / TerrainTransmission.java  # 起爆快照、连续覆土厚度采样、从坑口计算透射、按环提交列区间
    RockColumns.java / ClearedBlocks.java   # 核爆分区批写、逐格同步与存活边界通知
    BlastSurfaces.java
  mixin/IgnitionTerrainMixin.java    # 服务端区块首次修改前的地形版本
  entity/
    StratagemBeaconProjectile.java   # 可投掷战略配备信标实体
    StratagemMarkerEntity.java       # 落点标记、阻隔校验、倒计时与打击调度
  item/
    StratagemDeviceItem.java         # 呼叫装置/信标双形态物品 + 许可证解锁入口
    StratagemDeviceMode.java         # CALLER / BEACON 枚举
    StratagemLicenseItem.java        # 战略配备许可证物品
  network/                           # 协议版本 18（9 S2C + 4 C2S，typed StreamCodec）
  player/
    PlayerStratagemData.java         # 解锁集合与独立冷却（Attachment 持久化）
    PlayerStratagemCooldown.java
    PlayerStratagemDataManager.java  # 玩家数据读写与双端同步
  registry/
    ModAttachments.java / ModBlocks.java / ModConfigs.java / ModCreativeTabs.java
    ModDataComponents.java / ModEntityTypes.java / ModItems.java
    ModKeyMappings.java / ModPackets.java / ModSoundEvents.java
  stratagem/
    StratagemDefinition.java / StratagemDefinitionSummary.java
    StratagemFirePlan.java / StratagemFireEntry.java / StratagemFireSchedule.java
    StratagemTargetingSpec.java / StratagemTargetingType.java / StratagemTargetMode.java / StratagemTargetDistribution.java
    StratagemTrajectorySpec.java / StratagemTrajectoryMode.java / StratagemOrientation.java
    StratagemLaunchSpec.java / StratagemProjectileStackSpec.java / StratagemProjectileSpec.java / StratagemArtilleryEntry.java
    StratagemCommand.java / StratagemCommands.java
    StratagemEnvironment.java / StratagemValidator.java
    StratagemRegistry.java / StratagemReloadListener.java / StratagemCustomManager.java
    StratagemTerminalEntry.java / StratagemTerminalAction.java
    input/
      StratagemInputManager.java / PlayerStratagemInputSession.java
      StratagemInputStatus.java / StratagemInputFeedback.java
```

资源目录：
- `assets/cbc_stratagems/cbc_stratagems/ui/default.json`：终端配色、Marker 卡片与呼叫面板布局和配色。
- `assets/cbc_stratagems/textures/icon/`：§4.2 的 14 张图标及两张专用核弹图标，箭头位于 `textures/ui/`。
- `assets/cbc_stratagems/sounds.json`：9 个基础交互事件和 5 个爆炸事件的 Vorbis 资源映射。
- `data/cbc_stratagems/cbc_stratagems/stratagems/` 收录六个战备：`debug_test`、`debug_120mm_he_barrage`、`orbital_380mm_he_barrage`、`eagle_500kg_bomb`、`experimental_hellbomb`、`shredder_nuke`。

---

## 2. 已注册内容清单（v0.2.0 Sprint 2）

| 类型 | 注册项 | 说明 |
| --- | --- | --- |
| Block | `stratagem_terminal` | 2 格多方块终端（`FACING` + `BedPart`），右键打开管理终端 |
| Block / Item / EntityType | `heavy_he_shell`, `super_heavy_bomb`, `fission_shell`, `fusion_shell` | 380mm、500kg、裂变、聚变专用弹，可用于 CBC 实炮与战备编辑器 |
| BlockEntityType | `fuzed_strike_shell` | 四种弹体共用的 CBC 引信与曳光存储 |
| Item | `stratagem_device`, `stratagem_license`, `stratagem_terminal` | 呼叫装置/信标双态物品、许可证物品、终端方块物品 |
| EntityType | `stratagem_beacon`, `stratagem_marker` | 投掷信标与落点标记实体 |
| DataComponent | `device_mode`, `selected_stratagem`, `license_stratagem` | 持久化 + 网络同步 |
| Attachment | `player_stratagem_data` | `copyOnDeath()`，存解锁与冷却 |
| KeyMapping | `open_stratagem_panel` | 可选辅助打开键，默认未绑定 |
| SoundEvent | `ui_open`, `ui_close`, `input`, `input_failed`, `input_complete`, `beacon_throw`, `beacon_land`, `strike_denied`, `strike_start` | 9 个交互音效均已接入并附带 MIT 默认音频 |
| Config (SERVER) | `terminal.creativePlayersOnlyCanCustomize`、`debug.noCooldown`、`gameplay.cooldownMultiplier` | 默认分别为 `true`、`false`、`1.0` |
| Command | `/cbcstratagems` 下的 `license`、`unlock`、`resetcooldown`、`debug nocooldown`、`debug impactfx` | 权限等级 2，支持参数补全 |
| Network | Protocol `18`，13 个 Payload | 详见 [`design.md` §6](../design.md#6-网络协议modpacketsprotocol-version-18) |

打击破坏阶段 1 新增四项 `destruction.*` 服务端配置、`debug blast` 管理命令与 `StrikeDestructionEvent`。阶段 2 已接入裂变／聚变的热闪光、连续坑面、聚变 EMP、马赫波、小片剥蚀与区块锚点同步。`NuclearMachWave` 与持续波复用 `CraterRings` 的四象限顺序，按实时球面半径分别处理脆弱方块和相连树冠。`CraterSnapshot` 固化区块数据，`CraterPlanner` 与 `ReliefEnvelope` 根据快照生成逐列计划。`destruction.workerThreads` 控制后台规划线程数。服务器可通过 `destruction.powerMultiplier` 调节四档打击威力，默认 1.0。外露地层焦化由 `destruction.alterBlockMaterials` 控制，默认关闭。见[打击破坏规格](destruction-design.md)。

---

## 3. 已完成里程碑归档（M1–M12 + P1.2）

| 里程碑 | 内容摘要 | 状态 |
| --- | --- | --- |
| M1–M2 | NeoForge 1.21.1 模组骨架与基础注册层 | 已完成 |
| M3–M4 | 数据驱动战备加载、校验与冲突隔离；玩家解锁/冷却持久化与副手许可证解锁 | 已完成 |
| M5–M6 | 呼叫装置状态机、WASD 边沿输入与移动抑制、服务端会话校验；信标/Marker 环境与阻隔校验 | 已完成 |
| M7–M8 | Marker 红色光柱 + 2D 屏幕投影卡片；`CbcProjectileLauncher` 与引信/曳光/流体组件适配 | 已完成 |
| M9–M11 | 非法战备隔离、`stratagem_terminal` 方块与终端管理界面、世界目录 JSON 持久化 | 已完成 |
| M12 | 统一时间线模型（`fire_plan.volleys` + `StratagemFireSchedule`）与四区编排编辑器（协议版本 `6`） | 已完成 |
| P1.2 | `StratagemMarkerOverlay` 接入 `F3+T` 热重载；`compat/cbc/` 严格包隔离；Marker NBT 持久化 `fire_plan_snapshot`；清理死纹理引用 | 已完成 |

---

## 4. v0.2.0 初版可玩版本开发计划（内容展示优先）

### 4.1 已确认的版本策略与范围边界

- **内容展示优先**：聚焦创造模式开箱即用体验、HD2 标志性呼叫手感、震撼火力演出与丰富的内置战备库。
- **暂不做生存模式闭环**：呼叫装置/终端/许可证的生存合成配方与资源获取流程延后至 v0.3+。
- **全战备独立冷却**：轨道与飞鹰系列均采用现有独立冷却机制（飞鹰设较短冷却以体现高频特性）；飞鹰共享弹药池与重新武装留待 v0.3+。
- **Debug 模式无冷却**：服务端提供 `debug.noCooldown` 配置开关（及命令快速切换），开启后所有战备免冷却或立即就绪，便于展示与高频实机调参。
- **爆炸与重型弹药可选联动**：保持核心强依赖精简（仅依赖 Create + CBC + RPL），同时引入可选爆炸/弹药联动生态（优先调研并对接 `Warium CE` + `CBC: Warium Projectiles` + `GeckoLib`），通过条件加载实现“**纯 CBC 基座全量可玩，装入 Warium 联动自动解锁高规格冲击波/毒气/燃烧/集束/超重型演出**”。

---

### 4.2 HD2 × CBC 内置战备规划表（13 个基座战备 + Warium 联动增强）

所有指令码均沿用《绝地潜兵 2》原版并已校验**全局零前缀冲突**；所有 CBC 弹药 ID 均已在本地 `createbigcannons 5.11.6` 核实存在。

#### 轨道系列（Orbital，均以 `→` 开头）

| ID (`cbc_stratagems:*`) | 名称 | 指令 | CBC 本体弹药与组件 | 落点与齐射编排 | 呼叫 / 冷却 | Warium 可选增强映射 |
| --- | --- | --- | --- | --- | --- | --- |
| `orbital_precision_strike` | 轨道精准攻击 | `→ → ↑` | `he_shell` + `impact_fuze` + `tracer_tip` | `precise`，1 发重炮直击 | 3s / 60s | Heavy Ordinance Shell（更强冲击波与烟柱） |
| `orbital_gatling_barrage` | 轨道加特林火力网 | `→ ↓ ← ↑ ↑` | `drop_mortar_shell` + `impact_fuze` + `tracer_tip` | `random_area(r=10)`，24 发快射（间隔 5t） | 2s / 50s | Light/Artillery 速射弹幕 |
| `orbital_airburst_strike` | 轨道空爆攻击 | `→ → →` | `shrapnel_shell` + `proximity_fuze(dist=8)` + `tracer_tip` | `random_area(r=5)`，3 轮 × 1 发（轮间隔 50t） | 3s / 75s | Cluster Ordinance Shell 强化空爆 |
| `orbital_smoke_strike` | 轨道烟雾攻击 | `→ → ↓ ↑` | `smoke_shell` + `impact_fuze` | `vector_path`（相对朝向横向 `-10 → +10`，3 发） | 2s / 50s | 沿用 CBC `smoke_shell` |
| `orbital_120mm_he_barrage` | 轨道 120mm 高爆弹火力网 | `→ → ↓ ← → ↓` | `he_shell` + `impact_fuze` + `tracer_tip` | `random_area(r=18)`，5 轮 × 3 发 | 3.5s / 120s | Ordinance Shell 弹幕 |
| `orbital_napalm_barrage` | 轨道凝固汽油弹火力网 | `→ → ↓ ← → ↑` | `fluid_shell`（`minecraft:lava`, `1000mB`）+ `impact_fuze` + `tracer_tip` | `random_area(r=22)`，5 轮 × 3 发 | 3s / 120s | **Fire Ordinance Shell**（燃烧火海，不留永久岩浆块） |
| `orbital_walking_barrage` | 轨道步行火力网 | `→ ↓ → ↓ → ↓` | `he_shell` + `impact_fuze` + `tracer_tip` | `vector_path`（相对朝向向前 `Z: 0 → -45`，双齐射 6 轮推进） | 3.5s / 150s | Heavy Ordinance Shell 推进火力网 |
| `orbital_380mm_he_barrage` | 轨道380mm高爆弹火力网 | `→ ↓ ↑ ↑ ← ↓ ↓` | `cbc_stratagems:heavy_he_shell` + `impact_fuze` + `tracer_tip` | `random_area(r=32)`，6 轮 × 3 发 | 3.5s / 180s | Heavy / Super Heavy Ordinance 弹幕 |
| `orbital_railcannon_strike` | 轨道磁轨炮攻击 | `→ ↑ ↓ ↓ →` | `ap_shot`(`power=28`) + 同 tick 补 `ap_shell`(`delayed_impact_fuze`) + `tracer_tip` | `auto_lock(lock_radius=24, hostile_only=true)` | 1.5s / 120s | **Kinetic Ordinance Shell** 高动能直击 |
| `orbital_gas_strike` *(Warium 联动专属)* | 轨道毒气攻击 | `→ → ↓ →` | *(仅 Warium 联动加载时启用)* | `precise` + `random_area(r=4)`，1–2 发毒气覆盖 | 2s / 50s | **Toxic Gas Shell** |

#### 飞鹰系列（Eagle，均以 `↑ →` 开头，低仰角快速掠过）

| ID (`cbc_stratagems:*`) | 名称 | 指令 | CBC 本体弹药与组件 | 落点与齐射编排 | 呼叫 / 冷却 | Warium 可选增强映射 |
| --- | --- | --- | --- | --- | --- | --- |
| `eagle_strafing_run` | 飞鹰机枪扫射 | `↑ → →` | `drop_mortar_shell` + `impact_fuze` + `tracer_tip` | `vector_path`（相对朝向向前 `Z: 0 → -32`，10 发、间隔 2t），固定顺向低角切入 | 2s / 25s | 轻型机炮/高爆速射 |
| `eagle_airstrike` | 飞鹰空袭 | `↑ → ↓ →` | `he_shell` + `impact_fuze` + `tracer_tip` | `vector_path`（相对朝向横向 `-14 → +14`，5 发、间隔 3t），固定侧向掠过 | 2.5s / 35s | Ordinance Shell 横向地毯轰炸 |
| `eagle_cluster_bomb` | 飞鹰集束炸弹 | `↑ → ↓ ↓ →` | `shrapnel_shell` + `proximity_fuze(dist=6)` | `vector_path`（相对朝向横向 `-20 → +20`，7 发、间隔 2t） | 2.5s / 35s | **Cluster Ordinance Shell** 集束爆裂 |
| `eagle_500kg_bomb` | “飞鹰”500KG炸弹 | `↑ → ↓ ↓ ↓` | `cbc_stratagems:super_heavy_bomb` + `impact_fuze` + `tracer_tip` | `precise`，单发，相对投掷朝向 180°、水平距离 48 格 | 2s / 60s | **Super Heavy (Block Buster) Ordinance Shell**（单发巨型冲击波与蘑菇云） |

> 可选展示彩蛋（Warium 联动）：可追加战术核打击 / 地狱火炸弹（Fission / Fusion Shell），默认作为演示战备或由玩家在终端启用。

---

### 4.3 开发迭代拆解（Sprint 1–5）

#### Sprint 1：投掷朝向相对坐标 + Debug 无冷却 + 调试体验增强（已完成）

- **投掷朝向传递与相对坐标系**：
  - `StratagemBeaconProjectile` 捕获投掷者水平朝向 `throwerYaw` 并传入 `StratagemMarkerEntity`（持久化到 NBT）。
  - `StratagemTargetingSpec` 与 `StratagemTrajectorySpec`（`fixed` 模式）新增可选字段 `relative_to_thrower`（默认 `false`，兼容旧 JSON）：开启后落点矢量与固定入射方位按 `throwerYaw` 旋转。
  - `StratagemEditorScreen` 落点坐标系与弹道区同步支持 `relative_to_thrower` 开关及“前方 ↑”方向提示。
  - 网络协议由 9 升至 `PROTOCOL_VERSION = "10"`。画布 −Z 向前、+X 向右；固定生成方位 0° 在前方、90° 在右侧。
- **Debug 无冷却与倍率配置**：
  - `ModConfigs` 新增：
    - `debug.noCooldown`（默认 `false`；开启后同步客户端，已有冷却按就绪处理并跳过新冷却写入，关闭后恢复剩余冷却）
    - `gameplay.cooldownMultiplier`（默认 `1.0`，范围 0.0–10.0；内置与自定义战备的新冷却均取最近整数 tick）
- **开箱即用便利性**：
  - `ModCreativeTabs` 按 ID 排序列出服务端生效战备的绑定 `stratagem_license`。
  - `StratagemCommands` 补充：
    - `/cbcstratagems unlock <targets> <stratagem|all>`（一键解锁单个或全部战备）
    - `/cbcstratagems resetcooldown <targets>`（立即清空冷却）
    - `/cbcstratagems debug nocooldown <true|false>`（运行时切换无冷却模式）

`check` 依赖 `runGameTestServer`，`./gradlew clean build --no-daemon` 会在独立测试世界运行 Sprint 1 与 Sprint 2 回归。也可用 `./gradlew runGameTestServer --no-daemon` 单独运行。客户端界面、跨服目录刷新与双人冷却显示的实机复核步骤见 [会话交接](session-handoff.md)。

#### Sprint 2：HD2 风格左侧呼叫面板 HUD、物品表现与基础音效（已完成）
- **左侧战备呼叫面板（核心体验升级）**：
  - 重构 `StratagemInputClient.onRenderGui`：
    - 左侧面板列出玩家所有已解锁战备（32×32 图标 + 战备名 + 方向箭头序列 + 就绪/冷却秒数状态）。
    - 输入期间实时高亮已匹配前缀、淡化非候选战备、错误或环境阻隔时给出清晰红色反馈。
    - 面板布局、配色与方向箭头纹理统一纳入 `assets/cbc_stratagems/cbc_stratagems/ui/default.json`（新增 `input_overlay` 段）并接入 `RegisterClientReloadListenersEvent` 支持 `F3+T` 热重载。
- **待发与投掷**
  - 指令完成后立即收起面板，腕板切换为金属信标球。先松开使用键，再按住蓄力，环带在 10、20 tick 变亮。松键时服务器按原版弓的曲线从 0.60 到 1.95 计算速度。
  - 松键先将装置恢复为呼叫形态并清除选定战备。蓄力中切槽则保留待发球，松键后可重新蓄力。
  - `BeaconDeviceGameTests` 覆盖调用、取消、蓄力、实际投速、下界与地下阻隔、解锁与冷却、无效战备、生成事件取消及切槽。
- **视听资产补齐**
  - 9 个原创 MIT 音效使用干声机械触点与电台噪声合成，涵盖 40 ms 按键、双段锁定、投掷风声、金属球落地和打击确认。个人资源包可用 `assets/cbc_stratagems/sounds/<事件名>.ogg` 逐个覆盖。
  - 为全部 13+ 内置战备制作统一风格的 32×32 图标纹理；完善 `stratagem_device`（区分 `CALLER` / `BEACON` 态外观）、`stratagem_license`、`stratagem_terminal` 贴图与物品 Tooltip。

实现覆盖 §4.2 的 13 张基座图标和 1 张联动图标，战备 JSON 按 Sprint 4 排期交付。呼叫面板按 ID 排序，以滚轮浏览，错误与环境阻隔在列表上方提示。资源包字段及默认值见 [主题设计 §4.3](../design.md#43-ui-主题与资源包覆盖)。两份生成脚本分别为 `tools/generate_ui_assets.py`（Python + Pillow）与 `tools/generate_ui_audio.py`（Python 标准库 + 仓库 Vorbis 写入器）。

#### Sprint 3：爆炸依赖调研与 Warium 可选联动层
- **前置源码/制品调研（记录至 `research/`）**：
  - 核实 NeoForge `1.21.1` 上 `Warium CE`、`CBC: Warium Projectiles`（`cbcwariumce-*`）及 `GeckoLib` 的精确 Maven/CurseMaven 坐标、Mod ID、炮弹 Item ID 及 `ProjectileBlock` 继承关系。
  - 评估是否需在 `build.gradle` 中以 `compileOnly` / 可选开发运行依赖方式引入（确保不把 Warium 变成硬依赖，且单装 CBC 可无报错启动运行）。
- **条件战备加载机制**：
  - 在 `StratagemReloadListener` / `StratagemDefinition` 中支持可选 `required_mods`（或 `neoforge:conditions`）与可选优先级覆写策略，实现：
    - 未装 Warium 时加载纯 CBC 基座版 13 战备；
    - 装入 `CBC: Warium Projectiles` 时自动解锁毒气打击等专属战备，并可选启用 Warium 高规格爆炸弹种版本（燃烧弹、集束弹、动能弹、超重型 500kg、核弹演示）。
- **爆炸视觉与听觉增强（独立于 Warium 也有效）**：
  - 评估在 `StratagemMarkerEntity` / 客户端补充基础打击氛围（如高空来袭呼啸/冲击提示、可选轻度屏幕震动或光柱收束反馈），让纯 CBC 模式也有出色的视听张力。

#### Sprint 4：内置战备数据包制作与实机弹道调参
- 补齐 13 个基座战备与对应 Warium 联动战备数据。现有测试使用 `debug_test`，正式版 120mm 战备与调试版使用相同指令，不可同时启用。
- 补全 `en_us.json` 与 `zh_cn.json` 全量中英文词条。
- 实机逐一验证并调优参数：
  - `shrapnel_shell` + `proximity_fuze` 高空俯射空爆高度与弹片覆盖；
  - `fluid_shell`（熔岩）爆裂半径与客户端帧率开销；
  - `eagle_500kg_bomb` 单发入射方向、倒计时与破坏表现；
  - `orbital_walking_barrage`、`eagle_airstrike`、`eagle_strafing_run` 在不同朝向（东南西北斜角）下的相对坐标系精准度；
  - `orbital_railcannon_strike`（`auto_lock`）对敌对生物的命中表现。

#### Sprint 5：v0.2.0 展示级验收与发布整理
- 完成单人 + 专用服务端全量演示回归测试（纯 CBC 环境 + 装入 Warium 联动环境双配置验收）。
- 同步更新 `README.md`、`design.md`、`docs/implementation-plan.md` 与 `docs/session-handoff.md`，清理过渡文案，标记 `v0.2.0` 里程碑。

---

## 5. v0.3.x+ 后续规划（本阶段暂缓）

以下能力按依赖关系排在 v0.2.0 之后，不阻塞初版展示发布：

1. **生存模式玩法闭环**：呼叫装置、终端方块及战备许可证的 Create/CBC 风格合成配方或终端兑换解锁机制。
2. **飞鹰完整机库机制**：飞鹰共享弹药次数、`↑ ↑ ← ↑ →` 飞鹰重新武装指令与 HUD 剩余次数显示。
3. **火力与弹道机制深化**：多落点阻隔校验（覆盖 `random_area`/`vector_path`/`auto_lock`）、结合重力/初速的抛物线弹道估算、发射失败冷却退还策略、玩家数据孤儿战备 ID 清理策略。
4. **自定义生态增强**：编辑器 JSON 一键导入/导出、多人服务端 OP 等级/细粒度权限配置、更多 CBC 附属模组兼容验证。
5. **长期方向（当前非目标）**：支援炮台、装备补给、Forge `1.20.1` 移植。

---

## 6. 核心验收与回归测试清单

### 数据加载、条件联动与兼容
- [ ] 纯 CBC 环境下：全部 13 个内置基座战备正常加载、无前缀冲突，未装 Warium 时的联动战备被静默跳过不报错。
- [ ] Warium 联动环境下：`CBC: Warium Projectiles` 炮弹自动出现在编辑器炮弹下拉列表，且联动战备（含毒气/燃烧/集束/超重型 500kg）正常发射与引爆。
- [ ] 旧格式 `fire_plan.phases` 与顶层 `artillery` JSON 仍可按旧时序等价转换。
- [ ] 新世界进入后不做 `/reload` 直接保存自定义战备，内置战备不丢失；重进世界自定义战备自动生效。

### Debug 模式、许可证与呼叫 HUD
- [ ] 创造栏直接包含所有已加载战备的绑定许可证；`/cbcstratagems unlock @s all` 与 `resetcooldown` 正常生效。
- [ ] 开启 `debug.noCooldown` 后所有战备无冷却，可连续呼叫展示；关闭后恢复独立冷却与 `cooldownMultiplier` 缩放。
- [x] 主手长按使用键显示左侧战备列表，图标、前缀高亮、冷却与阻隔提示正常。客户端已验收移动键抑制、滚轮浏览与连续开关 24 次。
- [ ] 验收可选快捷键 `open_stratagem_panel` 的呼叫入口。
- [x] 0、10、20、40 tick 出手的实际投速符合曲线及满蓄上限。生成成功及各类拒绝路径均通过装置复位检查。
- [x] 9 个战术交互音效在 FFmpeg 中均可解码，48 kHz 单声道 Vorbis，`LICENSE=MIT`。最高真峰值 −4.4 dBTP，削波样本数为 0。

### 相对朝向、Marker 与 CBC 发射
- [ ] 玩家朝东/南/西/北及斜角投掷 `eagle_airstrike` / `eagle_cluster_bomb` 时，弹着线始终垂直于投掷视线；投掷 `eagle_strafing_run` / `orbital_walking_barrage` 时始终沿视线向前推进。
- [ ] 下界与地下深度 > 8 格洞穴无法输入/投掷；落点路径阻隔超阈值取消打击且不扣冷却。
- [ ] 信标落地显示红光柱与 2D 投影卡片（图标、名称、抵达/打击倒计时）；打击中途重进世界可从 NBT 恢复 `fire_plan_snapshot` 与 `throwerYaw`。
- [x] 客户端通过 `F3+T` 使用的资源包重载流程同时更新 `screen`、`marker_overlay` 与 `input_overlay` 主题配置。

### 终端与编辑器
- [ ] `stratagem_terminal` 目录、详情预览、复制/启用/禁用/删除正常；编辑器四区（含 `relative_to_thrower`、自定义 ID、下拉组件选择器、时间轴、落点坐标系、错误回显、脏标记放弃确认）全部正常。

---

## 7. 持续风险与关注项

- **CBC 与 Warium 内部依赖变更风险**：`ProjectileBlock`、`FuzeItem`、`CBCDataComponents`、`EndFluidStack` 及 Warium 弹药 ID 可能随上游更新变化，必须隔离在 `compat/cbc/` 与条件数据包中，且严禁将可选联动模组变成硬依赖。
- **大型爆炸性能与兼容风险**：`fluid_shell` 熔岩、`eagle_500kg_bomb` 及 Warium 核弹在高并发时开销大，需在实机测试中控制发数/间隔并注意避免与冲突类爆炸大改模组混用。
- **双端状态同步风险**：协议 `18` 两端需保持全 typed `StreamCodec` 一致性，高延迟下服务端始终保持权威裁决。
- **玩法参数调优风险**：`proximity_fuze` 空爆距离、`max_obstruction_blocks=16` 与洞穴 8 格深度阈值需在内置战备实战中持续校准。
