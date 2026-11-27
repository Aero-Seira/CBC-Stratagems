# CBC-Stratagems 实现与迭代规划

> 本文档维护仓库的**实际代码地图、已完成里程碑归档、下一阶段路线图与验收清单**。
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
    StratagemInputClient.java        # WASD 捕获、移动抑制、输入 HUD
    StratagemMarkerOverlay.java      # 光柱 2D 屏幕投影卡片（图标/名称/倒计时）
    StratagemMarkerRenderer.java     # Marker 3D 红色信标光柱渲染
    StratagemTerminalScreen.java     # 终端目录与火力计划预览界面
    StratagemEditorScreen.java       # 四区自定义战备编排编辑器
    ui/
      StratagemUiTheme.java          # UI 主题加载与屏幕调色板
      StratagemScreen.java           # 管理屏基类（统一背景/标题/音效）
  compat/cbc/
    CbcProjectileLauncher.java       # CBC 炮弹构造、组件写入与发射适配
    CbcProjectileLaunchResult.java   # 发射结果枚举
    CbcProjectileCatalog.java        # 注册表 CBC 炮弹候选扫描
  entity/
    StratagemBeaconProjectile.java   # 可投掷战略配备信标实体
    StratagemMarkerEntity.java       # 落点标记、阻隔校验、倒计时与打击调度
  item/
    StratagemDeviceItem.java         # 呼叫装置/信标双形态物品 + 许可证解锁入口
    StratagemDeviceMode.java         # CALLER / BEACON 枚举
    StratagemLicenseItem.java        # 战略配备许可证物品
  network/                           # 协议版本 6（5 S2C + 4 C2S，typed StreamCodec）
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
    StratagemTrajectorySpec.java / StratagemTrajectoryMode.java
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
- `assets/cbc_stratagems/cbc_stratagems/ui/default.json`：屏幕配色与 Marker 悬浮卡片主题。
- `assets/cbc_stratagems/textures/icon/`：战备图标纹理（现有 `orbital_precision_strike.png`、`orbital_380mm_he_barrage.png`）。
- `assets/cbc_stratagems/sounds.json`：9 个音效事件占位定义。
- `data/cbc_stratagems/cbc_stratagems/stratagems/`：内置调试战备（`debug_test.json`、`debug_380mm_he_barrage.json`）。

---

## 2. 已注册内容清单（现状）

| 类型 | 注册项 | 说明 |
| --- | --- | --- |
| Block | `stratagem_terminal` | 2 格多方块终端（`FACING` + `BedPart`），右键打开管理终端 |
| Item | `stratagem_device`, `stratagem_license`, `stratagem_terminal` | 呼叫装置/信标双态物品、许可证物品、终端方块物品 |
| EntityType | `stratagem_beacon`, `stratagem_marker` | 投掷信标与落点标记实体 |
| DataComponent | `device_mode`, `selected_stratagem`, `license_stratagem` | 持久化 + 网络同步 |
| Attachment | `player_stratagem_data` | `copyOnDeath()`，存解锁与冷却 |
| KeyMapping | `open_stratagem_panel` | 可选辅助打开键，默认未绑定 |
| SoundEvent | `ui_open`, `ui_close`, `input`, `input_failed`, `input_complete`, `beacon_throw`, `beacon_land`, `strike_denied`, `strike_start` | 全部已接入调用点，音频待补齐 |
| Config (SERVER) | `terminal.creativePlayersOnlyCanCustomize` | 默认 `true` |
| Command | `/cbcstratagems license <stratagem> [count]` | 权限等级 2，支持战备 ID 自动补全 |
| Network | Protocol `6`，9 个 Payload | 详见 [`design.md` §6](../design.md#6-网络协议modpacketsprotocol-version-6) |

---

## 3. 已完成里程碑归档（M1–M12）

| 里程碑 | 内容摘要 | 状态 |
| --- | --- | --- |
| M1–M2 | NeoForge 1.21.1 模组骨架与基础注册层（物品、方块、实体、组件、附件、网络、音效、按键、创造栏） | 已完成 |
| M3–M4 | 数据驱动战备加载、校验与冲突隔离；玩家解锁/冷却持久化及主手装置 + 副手许可证解锁流程 | 已完成 |
| M5–M6 | 呼叫装置状态机、WASD 边沿输入与移动抑制、服务端会话校验；信标投掷、Marker 落地、环境与阻隔校验 | 已完成 |
| M7–M8 | Marker 红色光柱渲染与 2D 屏幕投影卡片；`CbcProjectileLauncher` 与组件适配（引信/曳光/流体） | 已完成 |
| M9–M10 | 非法战备隔离、调试战备（`debug_test` / `debug_380mm_he_barrage`）验证链路 | 已完成 |
| M11 | `stratagem_terminal` 方块与终端管理界面（目录、详情预览、复制/禁用/删除、世界目录 JSON 持久化） | 已完成 |
| M12 | 统一时间线模型（`fire_plan.volleys` + `StratagemFireSchedule`）与四区编排编辑器（含可编辑 `custom/` ID、下拉组件选择器、typed `StreamCodec`、错误回显） | 已完成（待游戏内全量验收） |

---

## 4. 下一阶段路线图（Roadmap）

### Phase 1（P0）：0.1.x 稳定性收尾与打磨

**目标**：完成当前 0.1.0 全部未验证改动的手工回归，清理已知技术债，补齐基础客户端表现，形成可稳定游玩的基线版本。

- **P1.1 全量手工验收**
  - 按 §5 验证清单在游戏内完成回归测试（重点：新世界无 `/reload` 保存自定义战备、Legacy 格式转换、连续 20+ 次输入面板开关、编辑器下拉选择器与冲突校验、`F3+T` 热重载与 Marker 存档恢复）。
- **P1.2 已知技术债清理（已完成）**
  - [x] **`StratagemMarkerOverlay` 热重载**：注册独立 `RegisterClientReloadListenersEvent`，`F3+T` 同时刷新 `screen` 与 `marker_overlay`，解析失败安全回退默认布局。
  - [x] **恢复 `compat/cbc/` 严格隔离**：在 `CbcProjectileCatalog` 提供 `isProjectileItem` / `isFuzeItem` 供 `StratagemValidator` 复用，`compat/cbc/` 之外实现零 `rbasamoyai.createbigcannons.*` 导入。
  - [x] **Marker 存档健壮性**：`StratagemMarkerEntity` NBT 通过 `StratagemFirePlan.CODEC` + `NbtOps.INSTANCE` 持久化 `fire_plan_snapshot`，解码失败安全回退注册表。
  - [x] **清理死纹理引用**：移除 `StratagemMarkerRenderer` 中不存在的 `textures/entity/stratagem_marker.png` 引用，改为返回 `BeaconRenderer.BEAM_LOCATION`。
- **P1.3 输入面板 HUD 主题化与基础音画补齐**
  - 升级 `StratagemInputClient.onRenderGui`：接入 `StratagemUiTheme` 与可替换纹理/样式，展示已解锁战备列表、指令箭头、高亮已匹配前缀、冷却倒计时与阻隔提示（贴近 HD2 体验）。
  - 为 `sounds.json` 的 9 个事件补齐默认基础音效（或合法免费/自制短音），确保无资源包时也有清晰听觉反馈。

**完成标准（DoD）**：`./gradlew clean build` 通过；§5 清单全绿；`compat/cbc/` 之外零 `rbasamoyai.createbigcannons.*` 导入；`F3+T` 可同时刷新屏幕配色、输入面板与 Marker 卡片。

---

### Phase 2（P1）：内置战备内容与生存玩法闭环

**目标**：从“仅有两个调试战备 + 命令行发许可证”演进为“开箱即用的内置战备包 + 完整生存获取链路”。

- **P2.1 内置战备集设计与参数调优**
  - 将 `debug_test` / `debug_380mm_he_barrage` 整理为正式内置战备集（按需保留或移出纯 debug 条目），覆盖本模组全部落点与齐射能力，例如：
    - 轨道精准打击（`precise`，单发高爆/穿甲）
    - 轨道 120mm / 380mm 高爆弹幕（`random_area`，多轮重复齐射）
    - 轨道推进/步行弹幕（`vector_path`，沿线推进）
    - 轨道自动锁定精准打击（`auto_lock`，优先敌对目标）
    - 轨道流体/烟雾/曳光特种弹幕（展示 fluid/tracer/延时或近炸引信组合）
  - 统一校验全部内置指令的“无前缀冲突”与手感顺畅度。
- **P2.2 美术与本地化补齐**
  - 为内置战备补齐统一风格的 32×32 图标纹理。
  - 完善 `en_us.json`、`zh_cn.json` 以及物品/方块模型与纹理。
  - 创造模式标签页动态列出已注册战备对应的绑定 `stratagem_license` 变体，减少对 `/cbcstratagems license` 命令的依赖。
- **P2.3 生存模式玩法闭环**
  - 设计并添加 `stratagem_device`、`stratagem_terminal` 的生存模式合成配方（贴合 Create / CBC 科技线）。
  - 明确生存模式获取 `stratagem_license` 的机制（如工作台/机械动力合成配方、结构战利品、或通过终端消耗资源兑换），开工前先定方案并同步回 `design.md`。

**完成标准（DoD）**：玩家在纯生存世界无需指令即可获得呼叫装置与首批战备许可证，内置战备覆盖 4 种 targeting 且全部通过无冲突校验与实测。

---

### Phase 3（P2）：火力与弹道机制深化

**目标**：提升复杂地形与多落点战备的打击可靠性与真实感。

- **P3.1 多落点阻隔校验**
  - 改进 `StratagemEnvironment.validateObstructions`：针对 `random_area`、`vector_path`、`auto_lock` 采样多个代表性目标点（而非只检查 `markerPos` 单点），或支持“落地初筛 + 逐发动态寻路”组合策略。
- **P3.2 弹道模型与环境判定调优**
  - 结合 CBC 炮弹重力与初速建立近似抛物线弹道估算，改善长距离/低仰角斜射落点偏差与阻隔误判。
  - 基于游戏内实测微调默认 `max_obstruction_blocks`、洞穴深度判定阈值（当前 `8` 格）以及非完整方块（树叶、液体、栅栏等）的计入规则，必要时开放为服务端配置项。
- **P3.3 冷却与异常恢复策略**
  - 评估并实现发射失败时的冷却处理策略（例如首发射击即因配置/加载异常失败时自动退还冷却，或提供配置开关）。
  - 明确已删除战备在 `PlayerStratagemData` 中孤儿 ID 的清理/保留策略，避免旧存档冷却显示异常。

**完成标准（DoD）**：在山地、树林、建筑群与洞穴边缘场景中，阻隔提示与实际炮弹落点表现一致，无误扣冷却的明显痛点。

---

### Phase 4（P3）：自定义生态增强

**目标**：让整合包作者、服主和玩家更方便地制作、分享和管理自定义战备。

- **P4.1 JSON 导入/导出与数据包复用**
  - 编辑器/终端支持将单个或全部自定义战备导出为标准 datapack 目录结构或剪贴板 JSON，并支持从 JSON 导入草稿进行二次编辑。
- **P4.2 多人服务器权限细分**
  - 在 `terminal.creativePlayersOnlyCanCustomize` 之外增加服务端 OP 权限等级门槛或自定义权限配置，区分“只读浏览”、“创建个人草稿”与“写入服务器生效战备”。
- **P4.3 炮弹与附属兼容扩展**
  - 针对主流 CBC 附属模组进行炮弹/引信/流体兼容性验证，补齐组件参数编辑能力与容错日志。

---

### 长期方向（当前非目标，暂不排期）

- 支援炮台与装备补给类非火力战备（保留 `StratagemDefinition` 架构扩展空间）。
- Forge `1.20.1` 移植（待 1.21.1 架构与数据模型完全稳定后再评估）。

---

## 5. 核心验收与回归测试清单

### 数据加载与兼容
- [ ] `debug_test` 与 `debug_380mm_he_barrage` 正常加载并同步至客户端。
- [ ] 将任一 JSON 临时改为旧 `fire_plan.phases` 或顶层 `artillery` 格式，确认按旧时序逐 tick 等价执行。
- [ ] 非法 JSON、越界参数或存在前缀冲突的战备被隔离并记日志，不影响其他有效战备。
- [ ] 新世界进入后**不执行 `/reload`** 直接保存自定义战备，确认内置/datapack 战备不丢失；重进世界确认自定义战备自动生效。

### 许可证、输入闭环与状态机
- [ ] `/cbcstratagems license <id>` 支持 Tab 自动补全当前生效战备 ID。
- [ ] 主手装置 + 副手许可证可解锁（生存消耗 1 个，创造不消耗），不扫描背包其他槽位。
- [ ] 主手右键长按（及绑定可选键 `open_stratagem_panel`）打开面板，WASD 仅输入指令不移动角色；连续开关输入面板 20+ 次不丢会话。
- [ ] 切换槽位、打开其他界面、松键、换维度会取消未完成输入；输入完成切为 `BEACON` 态；投掷不消耗物品且立刻回到 `CALLER` 态。

### 环境、阻隔、Marker 与 CBC 发射
- [ ] 下界与地下深度 > 8 格洞穴无法输入/投掷；露天与浅屋檐正常可用。
- [ ] 落点路径阻隔超 `max_obstruction_blocks` 时取消打击、播 `strike_denied` 且不进入冷却。
- [ ] 信标落地显示红色光柱；准星看向光柱显示 2D 投影卡片（图标、名称、抵达倒计时、打击中倒计时）；打击结束后光柱按估算时长隐去。
- [ ] 炮弹从高空按 `volleys` 时序发射，引信（含计时/引爆距离）、曳光、流体组件与 CBC 爆炸/穿透正常生效。

### 终端、编辑器与主题热重载
- [ ] 创造模式右键 `stratagem_terminal` 可浏览目录、查看火力计划详情，执行复制/启用/禁用/删除后界面刷新且状态正确；生存模式受 `creativePlayersOnlyCanCustomize` 限制。
- [ ] 编辑器新建时可改 `custom/` ID（非法/重复报错）；炮弹/引信/曳光/流体下拉列表筛选与图标正常；拖动时间轴与落点坐标系正常；故意制造校验错误/指令前缀冲突时红字逐条回显且拒绝保存；未保存 ESC 弹放弃确认。
- [ ] 修改 `assets/cbc_stratagems/cbc_stratagems/ui/default.json` 后按 `F3+T`，验证主题热重载生效。

---

## 6. 持续风险与关注项

- **CBC 内部类变更风险**：`ProjectileBlock`、`FuzedProjectileBlock`、`FuzeItem`、`CBCDataComponents`、`EndFluidStack` 属 CBC 内部实现，升级 CBC 时须第一时间核对 `compat/cbc/`。
- **双端状态同步风险**：长按输入会话、序号同步、玩家冷却与 Marker 倒计时跨客户端/服务端，高延迟下需保持服务端权威并容忍合理序号抖动。
- **渲染与版本升级风险**：`BeaconRenderer.renderBeaconBeam` 与屏幕投影矩阵依赖客户端渲染接口，MC 小版本升级时需回归测试。
- **玩法参数平衡风险**：`max_obstruction_blocks=16`、洞穴 8 格深度阈值及炮弹初速 `power` 需通过实战反馈持续调参。
