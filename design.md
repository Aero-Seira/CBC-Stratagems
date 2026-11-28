# CBC-Stratagems 技术设计文档

> 本文档是 **CBC-Stratagems** 的权威架构与技术规格说明，与当前代码实现保持同步。
> - 原始玩法设想见 [`docs/stratagem-concept.md`](docs/stratagem-concept.md)
> - CBC 与原版源码调研证据见 [`research/cbc-source-map.md`](research/cbc-source-map.md)
> - 代码地图、路线图与验收清单见 [`docs/implementation-plan.md`](docs/implementation-plan.md)

---

## 0. 范围与设计前提

- **目标平台与依赖**：Minecraft `1.21.1` / NeoForge `21.1.225` / Create `6.0.10-280` / Create Big Cannons `5.11.6+mc.1.21.1` / RPL `2.1.2`。
- **核心目标**：手持呼叫装置输入方向指令 → 切换为可投掷信标 → 落点红光柱与屏幕投影倒计时 → 倒计时结束后从高空生成并发射 CBC 炮弹；同时提供终端方块与自定义战备编辑器，产出可复用 JSON。
- **长期非目标（当前阶段不实现）**：
  - Forge `1.20.1` 兼容层。
  - 非火力打击类战备（支援炮台、装备补给/容器展示），当前仅保持战备数据与执行入口可扩展。
  - 在运行时覆写 CBC 全局弹药属性（爆炸威力、穿深、阻力等仍由 CBC `munition_properties` 决定）。
- **核心设计原则**：
  1. **服务端权威**：解锁、冷却、输入匹配、环境/阻隔校验、炮弹发射、自定义保存权限均在服务端裁决。
  2. **单一调度源**：火力计划展开统一走 `StratagemFireSchedule`。
  3. **兼容边界隔离**：通过注册表炮弹 `ItemStack` 自动兼容 CBC 本体及附属模组，CBC 内部类引用收敛至 `compat/cbc/`。

---

## 1. 火力计划与调度模型

### 1.1 统一时间线模型（`fire_plan.volleys`）

每个战备由 `StratagemDefinition` 描述，顶层包含 `id`、`name`、`icon`、`command`、`cooldown_ticks`、`countdown_ticks` 与 `fire_plan`。

`StratagemFirePlan` 采用单一时间线模型，仅由一组齐射（`volleys: List<StratagemFireEntry>`）构成，不再使用早期的 `phases` / `type(instant|fire_grid)` 双范式。每条 `StratagemFireEntry` 包含：

- **炮弹栈（`projectile_stack`）**：`id`、`count`，可选 `fuze`（`id`、可选 `timer_ticks`、`detonation_distance`）、`tracer`（`id`）、`fluid`（`id`、`amount`）。
- **时序参数**：`start_ticks`（相对打击开始）、`shots`、`shot_interval_ticks`、`repeat`、`repeat_interval_ticks`。
- **落点策略（`targeting`）**：见 §1.3。
- **弹道寻路（`trajectory`）**：见 §1.4。
- **发射参数（`launch`）**：`spawn_height`、`spawn_scatter`、`power`、`spread`。

### 1.2 单一调度源（`StratagemFireSchedule`）

对于每条齐射，第 `r` 轮（`0 <= r < repeat`）第 `i` 发（`0 <= i < shots`）的开火时刻固定为：

```text
fireTick = start_ticks + r * repeat_interval_ticks + i * shot_interval_ticks
```

- 全部展开后的 `ScheduledShot` 按 `(fireTick, order)` 稳定排序。
- 计划总时长 `totalDurationTicks = max(lastFireTick + 1)`（空计划为 `0`）。
- 服务端 `StratagemMarkerEntity` 打击执行、`StratagemTerminalScreen` 详情统计、`StratagemEditorScreen` 时间轴预览三处全部调用 `StratagemFireSchedule`，禁止复制展开逻辑。

### 1.3 落点策略（`StratagemTargetingSpec`）

| `type` | 关键参数 | 计算规则 |
| --- | --- | --- |
| `precise` | 无 | 直接瞄准 `markerPos` |
| `random_area` | `radius` | 在以 `markerPos` 为圆心、半径 `radius` 的水平圆盘内按面积均匀采样（`sqrt(rand) * radius`） |
| `vector_path` | `start_offset_x/z`, `end_offset_x/z` | 按本轮发次进度 `shotIndex / (shotCount - 1)` 从起点偏移线性插值到终点偏移 |
| `auto_lock` | `lock_radius`, `hostile_only` | 在以 `markerPos` 为中心、边长 `2 * lock_radius` 的立方体内搜索最近活体生物（排除施放者，开启 `hostile_only` 时仅限 `Enemy`）；无目标时回退到 `markerPos` |

每条齐射可独立设置 `targeting.relative_to_thrower` 与 `trajectory.relative_to_thrower`，两项均默认 `false`。绝对坐标下，编辑器画布向右是东（+X），向上是北（−Z）。相对坐标下，同一张画布向右（+X）是投掷者右手方向，向上（−Z）是出手时的水平前方。例如从 `(0, 0)` 到 `(0, -32)` 的路径会向前推进 32 格。旋转保留连续偏航角，Minecraft yaw 0° 朝南，90° 朝西。圆盘采样的偏移同样随之旋转，自动锁定直接采用实体的世界坐标。

### 1.4 弹道路径、发射点与环境阻隔校验

- **路径解析（`StratagemEnvironment.resolveFirePath`）**：
  - `fixed`：按从北向顺时针方位角 `spawn_bearing_degrees` 与水平距离 `spawn_distance` 计算固定水平偏移。相对模式下 0° 从投掷者前方来袭，90° 从右侧来袭。方位表示生成点相对落点的方向，落地阻隔预检与实际发射均使用同一投掷朝向。
  - `auto`：有效搜索半径 `r_max = min(search_radius, spawn_height / tan(min_elevation_degrees))`，按 `radius_steps × bearing_steps` 离散采样，选择阻隔跨度最小的候选路径（阻隔并列时优先水平偏移更大者，形成更明显的斜射入角）。
- **发射点与方向**：
  - `spawnPos = clampY(targetPos + firePath.horizontalOffset + randomHorizontal(spawn_scatter) + up(spawn_height))`，Y 夹在世界 `[minBuildHeight + 1, maxBuildHeight - 1]` 内。
  - 发射方向为 `normalize(targetPos - spawnPos)`，传入 CBC `projectile.shoot(dir.x, dir.y, dir.z, power, spread)`。
- **两段环境/阻隔校验（当前实现）**：
  1. **呼叫输入与信标投掷前（`blocksCallerInput`）**：维度有天花板（`dimensionType().hasCeiling()`）**或** 玩家处于地表下方超过 8 格（`!canSeeSky && heightmap(MOTION_BLOCKING_NO_LEAVES) - y > 8`）时阻断输入或拒绝投掷。浅屋檐、树冠下允许呼叫，深洞穴与下界禁用。
  2. **信标落地首次 tick（`validateEnvironment`）**：确认维度无天花板后，对所有 volley 从 `markerPos + (0, 0.25, 0)` 到解析出的 `firePoint` 按 4 采样/格统计碰撞箱非空方块沿射线的首尾跨度（`blockingBlockSpan`）。任一 volley 跨度大于 `max_obstruction_blocks` 则立即取消 marker、播放 `strike_denied` 且不进入冷却。
- **已知设计局限（计划在后续版本深化）**：
  - 落地阻隔只检查 `markerPos`，未覆盖 `random_area` / `vector_path` / `auto_lock` 的实际离散落点。
  - 阻隔检测为直线跨度估算，尚未建立重力/阻力的抛物线弹道模型。
  - 冷却在落地阻隔通过后立即开始；若后续单发发射失败，当前不退还冷却。

### 1.5 JSON 规范格式与 Legacy 兼容

规范配置示例（`data/<ns>/cbc_stratagems/stratagems/*.json`）：

```json
{
  "name": { "translate": "stratagem.cbc_stratagems.debug_380mm_he_barrage" },
  "icon": "cbc_stratagems:textures/icon/orbital_380mm_he_barrage.png",
  "command": ["right", "down", "up", "up", "left", "down", "down"],
  "cooldown_ticks": 200,
  "countdown_ticks": 160,
  "fire_plan": {
    "volleys": [
      {
        "projectile_stack": {
          "id": "createbigcannons:he_shell",
          "count": 1,
          "fuze": { "id": "createbigcannons:impact_fuze" }
        },
        "start_ticks": 0,
        "shots": 3,
        "shot_interval_ticks": 20,
        "repeat": 6,
        "repeat_interval_ticks": 100,
        "targeting": { "type": "random_area", "radius": 36.0 },
        "trajectory": {
          "mode": "auto",
          "max_obstruction_blocks": 16,
          "search_radius": 56.0,
          "min_elevation_degrees": 30.0,
          "bearing_steps": 16,
          "radius_steps": 2
        },
        "launch": {
          "spawn_height": 96,
          "spawn_scatter": 0.0,
          "power": 16.0,
          "spread": 0.0
        }
      }
    ]
  }
}
```

- **Legacy 自动转换**：decode 时同时兼容旧顶层 `artillery` 列表及旧 `fire_plan.phases`（`instant`/`fire_grid`），按旧游标语义逐 tick 等价折叠为 `volleys`；encode 始终输出规范 `volleys` 格式。禁止同一文件混用新旧字段。
- **校验上限（`StratagemValidator`）**：
  - `command`：非空、长度 `<= 16`，全局生效战备满足“无前缀重复”。
  - `cooldown_ticks` / `countdown_ticks`：`[0, 72000]`。
  - `volleys`：`[1, 64]`；总发数 `<= 1024`；总时长 `<= 72000`。
  - `start_ticks` / `shot_interval_ticks` / `repeat_interval_ticks`：`[0, 6000]`；`shots`：`[1, 256]`；`repeat`：`[1, 64]`。
  - `spawn_height`：`(0, 512]`；`power`：`(0, 128]`；`spread`：`[0, 32]`；`spawn_scatter` / 各类半径与偏移绝对值：`[0, 512]`；`max_obstruction_blocks`：`[0, 512]`；`min_elevation_degrees`：`(0, 90)`；`bearing_steps`：`[1, 64]`；`radius_steps`：`[1, 16]`。

---

## 2. CBC 炮弹适配与兼容性策略

### 2.1 源码证据基础

- CBC 炮弹由 `ProjectileBlock#getProjectile(Level, ItemStack)` 创建，并由 `FuzedProjectileBlock` / `FluidShellBlock` 负责将 `ItemStack` 上的 fuze、tracer、fluid 组件迁移到实体（`ProjectileBlock.java:106-116`、`FuzedProjectileBlock.java:63-67`、`FluidShellBlock.java:81-88`）。
- CBC 炮管发射末端也是 `setPos` → `setChargePower` → `shoot` → `addFreshEntity`（`MountedBigCannonContraption.java:455-464`）。
- 弹药伤害、爆炸威力、穿深、韧性、重力与阻力由 CBC `MunitionPropertiesHandler` 与其数据包驱动（`MunitionPropertiesHandler.java:37-66`）。
- **未找到**：CBC 没有公开的“任意位置发射炮弹”高层 API，也没有从任意 `EntityType` 反查炮弹物品与组件的通用 API。

### 2.2 适配层设计（`compat/cbc/`）

- **`CbcProjectileLauncher`**：
  1. 根据 `StratagemProjectileStackSpec` 构造 `ItemStack`，写入 `CBCDataComponents.FUZE`（含 `FUZE_TIMER`、`DETONATION_DISTANCE`）、`CBCDataComponents.TRACER`、`CBCDataComponents.FLUID_CONTENT`（通过 `EndFluidStack` 写入 `CustomData`）。
  2. 检查物品为 `BlockItem` 且方块为 `ProjectileBlock<?>`。
  3. 若为 `FuzedProjectileBlock` 且未显式配置引信，自动补默认 `createbigcannons:impact_fuze`，避免无引信哑弹。
  4. 调用 `projectileBlock.getProjectile(level, stack)`，依次执行 `setOwner(owner)`、`setPos(spawnPos)`、`setChargePower(power)`、`shoot(dir, power, spread)`、`level.addFreshEntity(projectile)`。
  5. 返回结构化结果 `CbcProjectileLaunchResult`（`SUCCESS` / `NOT_BLOCK_ITEM` / `NOT_CBC_PROJECTILE_BLOCK` / `CREATE_FAILED` / `INVALID_DIRECTION` / `SPAWN_FAILED`）。
- **`CbcProjectileCatalog`**：扫描 `BuiltInRegistries.ITEM`，自动发现所有 `BlockItem` 且 `Block instanceof ProjectileBlock<?>` 的物品与 `FuzeItem` 引信物品，同时向 `StratagemValidator` 提供 `isProjectileItem` / `isFuzeItem` 判定入口，天然覆盖 CBC 本体与附属模组。

### 2.3 兼容红线与隔离状态

- **不支持边界**：第一阶段不支持只注册实体、不提供 `ProjectileBlock` 物品模型的 entity-only 附属炮弹。
- **禁止依赖**：禁止调用 `MountedBigCannonContraption#fireShot` 或复制炮管装填/故障/后坐逻辑；禁止为附属炮弹维护硬编码白名单。
- **包隔离状态**：所有 `rbasamoyai.createbigcannons.*` 直接引用已完全收敛在 `compat/cbc/`（发射、弹种目录与主爆适配）。

### 2.4 服务端打击破坏

带标记的 380mm 与 500kg 主爆可通过服务端配置启用三维球形射线开挖、逐 tick 球壳冲击波与受遮挡影响的实体伤害。CBC 适配层保留原有声音和演出包。服务端调度、掉落上限、扩展事件及下一阶段的裂变／聚变时序见[打击破坏规格](docs/destruction-design.md)。

---

## 3. 物品、交互状态机与输入闭环

### 3.1 物品与数据组件

- **`stratagem_device`（`StratagemDeviceItem`，最大堆叠 1）**：单一物品承载“呼叫装置”与“信标”两种形态，避免切换物品栈导致附魔/改名/组件丢失。
  - `cbc_stratagems:device_mode`：`CALLER` 或 `BEACON`。
  - `cbc_stratagems:selected_stratagem`：锁定的战备 `ResourceLocation`（仅 `BEACON` 态有效）。
- **`stratagem_license`（`StratagemLicenseItem`）**：
  - `cbc_stratagems:license_stratagem`：绑定的战备 `ResourceLocation`。
  - 主手持呼叫形态的装置、副手持许可证时，右键解锁对应战备。生存模式消耗 1 张，创造模式保留许可证。主手已变为信标球时，使用键始终用于蓄力。

### 3.2 呼叫装置状态机

```text
CALLER_IDLE
  ├─ 主手持呼叫形态的装置，长按使用键 ─────────────────→ CALLER_USING
  └─ 主手 + 副手许可证右键 ──────────────────────────────→ 解锁战备（状态不变）

CALLER_USING
  ├─ 服务端匹配完整已解锁且未冷却战备 ──→ 写入 BEACON + selected_stratagem，关闭面板 ──→ BEACON_READY
  ├─ 输入无匹配 / 命中冷却中战备 ───────→ 清空当前序列并提示（保持 CALLER_USING）
  ├─ 命中未解锁战备 / 松键 / 切槽 / 开屏 / 断线 / 换维度 ─→ 取消会话 ────────→ CALLER_IDLE
  └─ 移动进入阻隔区域（洞穴 >8 格/有顶维度）─→ 清空序列并标记 BLOCKED（离开后恢复）

BEACON_READY
  └─ 松开呼叫时的使用键，再次按住 ──→ BEACON_CHARGING（原版拉弓动作，20 tick 满蓄）

BEACON_CHARGING
  ├─ 切换热栏 ──→ 取消本次蓄力，原槽物品保留 BEACON_READY
  └─ 松开使用键 ──→ 保存球形物品快照，手中装置恢复 CALLER 并清除 selected_stratagem
                   ├─ 环境、战备定义、解锁、冷却复检通过且实体生成成功 ──→ BEACON_THROWN
                   └─ 校验或实体生成失败 ──→ CALLER_IDLE

BEACON_THROWN
  └─ 信标命中方块或实体 ─→ 生成 StratagemMarkerEntity（落地校验通过则开始冷却并倒计时）──→ CALLER_IDLE
```

### 3.3 WASD 输入采集与同步保障

- **客户端（`StratagemInputClient`）**：
  - 收到 `COMPLETE` 或先观察到手中物品进入 `BEACON` 时立即关闭呼叫面板。当前按键保持 `completedUntilRelease`，直到松开。蓄力中切换热栏也需松键后才能操作下一件装置。
  - 呼叫与蓄力均使用原版「使用」键，默认是鼠标右键。备用的 `open_stratagem_panel` 映射默认未绑定。
  - `ClientTickEvent.Pre` 读取原始移动键状态并在面板活跃时抑制移动输入（配合 `MovementInputUpdateEvent` 清零移动冲量），保证 WASD 优先级归本模组。
  - `ClientTickEvent.Post` 仅在按键上升沿发送 `ServerboundStratagemInputPacket(direction, sequence)`；每次新会话 `inputSequence` 重置为 `0`。
- **服务端（`StratagemInputManager`）**：
  - 内存维护 `Map<UUID, PlayerStratagemInputSession>`（不持久化）。
  - 单 tick 限频 `MAX_INPUTS_PER_TICK = 4`；序号防乱序允许最大跳跃 `MAX_SEQUENCE_GAP = 16`，异常序号取消会话。
  - `ServerTickEvent.Post` 持续检查主手物品与环境阻隔状态变化，玩家登出或切换维度时自动清理会话。

---

## 4. 实体、视觉表现、主题与音效

### 4.1 信标与 Marker 实体

- **`StratagemBeaconProjectile`（`stratagem_beacon`）** 在松键时记录水平偏航角，信标与落地 Marker 均以浮点 NBT 字段 `thrower_yaw` 保存它，旧存档缺省为 0°。服务端按 `0.60 + 1.35 × BowItem.getPowerForTime(ticks)` 设置投掷速度，蓄力取 0–20 tick，散布为 `1.0F`。实体继承 `ThrowableItemProjectile`，使用 `ThrownItemRenderer` 渲染。命中方块或实体后生成 `StratagemMarkerEntity`、播放 `beacon_land` 并销毁自身。
- **`StratagemMarkerEntity`（`stratagem_marker`）**：
  - 构造配置时从 `StratagemRegistry` 快照 `countdownTicks` 与 `firePlanSnapshot`，防止信标落地后 `/reload` 导致单次打击混用新旧配置；`firePlanSnapshot` 通过 `StratagemFirePlan.CODEC` + `NbtOps.INSTANCE` 随实体 NBT 持久化（解码失败时记日志并安全回退注册表）。
  - 同步实体数据：`DATA_STRATAGEM_ID`、`DATA_REMAINING_TICKS`（抵达倒计时）、`DATA_ACTIVE_REMAINING_TICKS`（打击中剩余时长，统一由 `StratagemFireSchedule.totalDurationTicks` 计算）。
  - 全部炮弹发射完成后，按 `ceil(distance / max(0.1, power)) - 10` ticks 估算光柱隐去时间 `beamDiscardGameTime`，避免最后一发尚未落地光柱就突兀消失。

### 4.2 双层视觉呈现

1. **3D 世界渲染（`StratagemMarkerRenderer`）**：
   - 调用原版公开静态方法 `BeaconRenderer.renderBeaconBeam`（源码证据：`BeaconRenderer.java:52-131`），绘制红色光柱（`0xFFFF3030`，高度 `256`，内/外半径 `0.16` / `0.22`）。
   - 未采用原版 `Display.TextDisplay`（其关键 setter 为 private，见 `Display.java:796-887`），也未采用 3D billboard 字体绘制。
2. **2D 屏幕投影 HUD（`StratagemMarkerOverlay`）**：
   - 玩家准星对准视野内的 marker 光柱（距离 `<= max_distance`、视线夹角 `<= max_angle_degrees`）时，将光柱最近点投影到屏幕坐标并夹在视口边界内。
   - 绘制半透明卡片、战备真实图标（来自 `summary.icon()`，缺失时回退 `icon_placeholder`）、名称、抵达/打击中倒计时。
3. **呼叫输入面板 HUD（`StratagemInputClient.onRenderGui`）**：
   - 主手持呼叫形态的装置并长按使用键时，`StratagemInputOverlay` 在左侧按命名空间与路径列出已解锁且仍生效的战备。超过视口或行数上限时，标题显示可见范围，滚轮浏览列表。输入改变时，若所有匹配项均在视口外，则滚到首个匹配项。
   - 每行绘制图标、名称、方向码和就绪状态。服务端确认的匹配前缀为金色，后续箭头为白色，其余行淡化。冷却按同步的截止 tick 向上取整显示秒数，开启 `debug.noCooldown` 后立即显示就绪。非法指令、环境阻隔与锁定命中显示红色提示。

### 4.3 UI 主题与资源包覆盖

资源包可覆盖 `assets/cbc_stratagems/cbc_stratagems/ui/default.json`。`StratagemUiTheme` 在准备阶段解析三个段，在应用阶段一次替换主题并清除图标存在性缓存。F3+T 会重载三个界面。旧资源包缺少新段时使用内置默认值，文件解析失败时保留上次主题。

- `screen` 提供终端和编辑器的 10 个 ARGB 配色键。
- `marker_overlay` 控制卡片宽高、内边距、图标尺寸与 UV、文字偏移、颜色、视锥距离与角度。
- `input_overlay` 的尺寸以 GUI 缩放后的像素计，支持下表中的键。两类 HUD 均允许段内 `icon_placeholder` 覆盖顶层同名键。缺失定义图标时使用该占位图。

| 呼叫面板键 | 默认值与用途 |
| --- | --- |
| `x`, `y`, `width` | 左上角 (8, 30)，宽 188；按视口约束位置 |
| `padding`, `gap`, `row_gap` | 内边距 3，图标与文字间距 6，行间距 1 |
| `icon_size`, `arrow_size`, `arrow_gap`, `max_rows` | 图标 32，箭头 9，箭头间距 2，最多 7 行；长指令自动换行 |
| `arrow_up`, `arrow_down`, `arrow_left`, `arrow_right` | 完整 PNG 资源路径，默认 `cbc_stratagems:textures/ui/arrow_<方向>.png`，白色透明底图随输入状态着色 |
| `header_color`, `background_color`, `text_color`, `muted_color` | 标题底、行底、可用文字与箭头、淡化内容 |
| `accent_color`, `danger_color`, `error_background_color` | 匹配前缀与强调线、拒绝提示文字、拒绝提示底色。颜色接受 `#AARRGGBB` 或 `#RRGGBB` |

`tools/generate_ui_assets.py` 生成其余 12 张 32×32 战备图标、4 张方向箭头、信标球纹理、许可证数据卡和终端顶面。物品属性 `cbc_stratagems:beacon` 将腕板切换为 16×16 金属球，球面带有绯红色环带及发光核心。`cbc_stratagems:pulling` 仅在手中球体蓄力时为 1，`cbc_stratagems:pull` 在 20 tick 内从 0 线性增长到 1。环带在第 10、20 tick 逐级点亮。环带与核心使用独立的自发光纹理层，金属外壳随环境光照变化。飞行中的信标使用出手前的球形快照。双语提示显示同步战备名与蓄力操作，许可证同时展示指令和定义中的基础冷却。

### 4.4 音效事件（`ModSoundEvents`）

`tools/generate_ui_audio.py` 使用带通噪声、机械触点回弹和衰减时间各异的金属共振合成 9 个原创音效，由 `tools/impact_vorbis.py` 写出 48 kHz 单声道 Vorbis，标签为 `LICENSE=MIT`。

| 事件 | 听觉反馈 |
| --- | --- |
| `ui_open` / `ui_close` | 腕板翻起、卡定后带一小段无线电底噪；关闭时仅有低沉的锁扣声 |
| `input` / `input_failed` | 每次方向键上升沿播放 40 ms 微动开关声；输入遭拒时播放两下低沉的短振动 |
| `input_complete` | 两段锁定提示接信标插销卡入声，与收起面板同步 |
| `beacon_throw` / `beacon_land` | 出手时的风切与金属弹片声；落地时球壳撞击、回弹，随后光束短暂起鸣 |
| `strike_denied` / `strike_start` | 通信拒绝振鸣后切断静噪；批准时有低沉的电台按键声和远处闷响 |

`sounds.json` 将每个事件绑定到同名文件。玩家可在个人资源包中放置 `assets/cbc_stratagems/sounds/<事件名>.ogg` 并按 F3+T 重载。

### 4.5 核爆冲击波

`ImpactPlume.shockRadius(tick)` 同时驱动半球外观、贴地凝结和抵达判定。裂变从 2.00 马赫、聚变从 2.35 马赫起步，分别在约 155、220 格（每次可浮动 8%）减速到每 tick 17.15 格。可见波面消散后，声波继续传播。客户端逐 tick 检查相机距离，锁定第一次抵达。爆音、震屏与视场脉冲共用该 tick。

`impact_shockwave` 以相机射线求球面交点，在像素格内偏移场景采样，按四档覆盖率绘制凝结边缘。Fancy 在天气后绘制，Fabulous 在透明合成后将主颜色与世界深度配对。烟团与星芒先于折射绘制。着色器对目标像素和偏移采样位置都检查前景遮挡。

---

## 5. 数据持久化、终端与编排编辑器

### 5.1 战备加载与合入生命周期

- **Datapack 战备**：路径 `data/<namespace>/cbc_stratagems/stratagems/*.json`，由 `StratagemReloadListener` 解析并用 `StratagemValidator` 校验；非法定义或存在指令前缀冲突的条目会被隔离并记录错误日志，不影响其他有效战备。
- **自定义战备与禁用表**：由 `StratagemCustomManager` 持久化在世界根目录：
  - `<world>/cbc_stratagems/stratagems/<path>.json` → 映射为 `cbc_stratagems:custom/<path>`。
  - `<world>/cbc_stratagems/disabled_stratagems.json` → 禁用战备 ID 数组（可禁用自定义或 datapack 战备）。
- **启动合入时序**：初始资源加载发生于服务器构造期（`ServerLifecycleHooks.getCurrentServer()` 为 `null`），此时先缓存 `datapackDefinitions` 并让 datapack 战备生效；待 `ServerStartedEvent` 世界路径可用后执行 `reloadFromDisk`，按 `datapack → custom（按 ID 排序且剔除前缀冲突项）` 合入生效注册表 `StratagemRegistry` 并向在线玩家广播。

### 5.2 玩家数据（`PlayerStratagemData`）

- 通过 NeoForge `AttachmentType`（`cbc_stratagems:player_stratagem_data`，启用 `copyOnDeath()`）保存在玩家实体上，包含：
  - `unlocked_stratagems: Set<ResourceLocation>`
  - `cooldowns: Map<ResourceLocation, Long>`（冷却结束 `gameTime`）
- `PlayerStratagemDataManager` 负责登录同步、解锁/冷却读写与配置变更广播。落地校验通过后，新冷却时长为 `Math.round(cooldown_ticks × gameplay.cooldownMultiplier)`，倍率范围 0.0–10.0，默认 1.0；结果为 0 时跳过写入。
- 服务端 `debug.noCooldown` 默认关闭。开启后已记录的截止时间按就绪处理，期间跳过新冷却。关闭后，仍在有效期内的旧冷却恢复。命令切换与配置重载都会向在线玩家同步，登录时也同步当前开关。
- 权限等级 2 的管理员可用 `/cbcstratagems unlock <targets> <stratagem|all>` 解锁生效战备，`resetcooldown <targets>` 清空所选玩家的冷却，`debug nocooldown <true|false>` 保存全服无冷却开关。
- 创造栏按命名空间、路径顺序展示每个生效战备的绑定许可证。客户端从服务端同步的目录构建列表，目录增删后重新生成创造栏与搜索索引。
- *已知遗留*：战备被删除或改名后，旧存档玩家数据中可能残留孤儿 ID（仅占极少空间，不影响运行，后续可在同步/加载时按需清理或保留以便数据恢复）。

### 5.3 战略配备终端与编排编辑器

- **入口方块**：`StratagemTerminalBlock`（`stratagem_terminal`）为 2 格水平多方块（`FACING` + `BedPart`），任意一格右键均由服务端下发 `ClientboundOpenStratagemTerminalPacket`。
- **权限控制**：服务端配置 `ModConfigs.CREATIVE_PLAYERS_ONLY_CAN_CUSTOMIZE`（默认 `true`），决定是否仅创造模式玩家允许修改自定义战备。
- **终端屏（`StratagemTerminalScreen`）**：左侧为内置/自定义战备目录（标注禁用态），右侧展示基于 `StratagemFireSchedule` 的火力计划详情预览及管理操作（创建、编辑、复制为自定义、禁用/启用、删除）。复制操作自动分配不冲突的 `custom/` ID 且默认设为禁用，防止立刻触发指令冲突。
- **编辑器屏（`StratagemEditorScreen`）**：基于 `StratagemScreen` 基类，按四区组织：
  1. **基础信息区**：可编辑 `custom/` ID（新建时客户端预检合法性与冲突、服务端冲突直接报错）、显示名称、图标路径与预览、WASD 指令录入板（实时前缀冲突高亮）、冷却/倒计时、启用开关。
  2. **炮弹与组件区**：炮弹（`CbcProjectileCatalog`）、引信（`FuzeItem`）、曳光（全物品）、流体（全流体）均采用带筛选框的模态下拉列表（物品带图标），引信计时/引爆距离与流体量采用纯数字输入。
  3. **时间轴区**：可视化齐射时间线，拖动齐射 marker 调整 `start_ticks`，步进编辑发数/间隔/重复/重复间隔，淡色预览重复轮次。
  4. **落点坐标系区**：切换 4 种 targeting 类型并在 2D 坐标系中直接拖动对应几何（散布圆/矢量起终点/锁定半径），相对投掷朝向可单独切换，启用时画布显示“前方 ↑”。固定弹道区另有独立朝向开关。
- **保存与放弃保护**：客户端预检 + 服务端复验（含前缀冲突拒绝，避免“保存成功但被静默禁用”），具体错误由 `ClientboundStratagemSaveResultPacket` 逐条回显；存在未保存修改时 ESC/返回弹出放弃确认。

---

## 6. 网络协议（`ModPackets`，Protocol Version `10`）

Sprint 1 将协议从 9 升至 10。落点与弹道的 typed codec 各追加一个朝向标志，玩家状态包追加无冷却标志。全链路使用 NeoForge `PayloadRegistrar` 与 typed `StreamCodec`（无 JSON 字符串透传通道）：

| 方向 | Payload | 职责 |
| --- | --- | --- |
| S → C | `ClientboundStratagemDefinitionsPacket` | 登录、`/reload`、自定义变更后同步生效战备摘要（含完整 `StratagemFirePlan`） |
| S → C | `ClientboundPlayerStratagemDataPacket` | 同步玩家已解锁战备集合、冷却结束时间戳与无冷却开关 |
| S → C | `ClientboundStratagemInputStatePacket` | 同步输入状态（`INACTIVE`/`ACTIVE`/`COMPLETE`/`FAILED`）、当前输入序列、反馈类型与提示文本 |
| S → C | `ClientboundOpenStratagemTerminalPacket` | 打开或刷新终端界面，携带全量目录（含禁用项）与 `canCustomize` 权限标记 |
| S → C | `ClientboundStratagemSaveResultPacket` | 回显自定义战备保存结果、新 ID 或逐条校验错误 |
| S → C | `ClientboundStratagemImpactFxPacket` | 同步打击演出的坐标、强度与预设 |
| C → S | `ServerboundStratagemInputControlPacket` | 请求开启或取消呼叫输入会话 |
| C → S | `ServerboundStratagemInputPacket` | 上报单次方向键上升沿与递增 `sequence` |
| C → S | `ServerboundStratagemTerminalActionPacket` | 请求执行终端管理动作（复制、禁用/启用、删除） |
| C → S | `ServerboundSaveCustomStratagemPacket` | 提交完整 `StratagemDefinition`、禁用标记与覆盖标记 |

---

## 7. 已知设计缺口与后续演进方向

以下议题不阻塞当前 0.1.0 核心闭环，已按最新确定的 **v0.2.0 初版可玩（内容展示优先）** 与 **v0.3+ 后续规划** 写入 [`docs/implementation-plan.md`](docs/implementation-plan.md)：

1. **v0.2.0 近期演进（内容展示优先）**：
   - **内置 13 战备库与可选爆炸依赖联动**：基于纯 CBC 弹药交付 13 个零前缀冲突 HD2 战备，并增加条件加载机制对接 `Warium CE` + `CBC: Warium Projectiles`（可选软联动，解锁毒气/燃烧/集束/超重型 500kg 等高规格爆炸演出）。
2. **v0.3+ 中期演进（暂缓）**：
   - **生存模式闭环与飞鹰机库**：Create/CBC 合成配方、生存许可证解锁路径，以及飞鹰共享弹药次数与重新武装指令。
   - **火力与弹道深化**：多落点阻隔校验、结合重力/初速的抛物线弹道估算、发射失败冷却退还与孤儿战备数据策略。
   - **自定义生态增强**：编辑器一键导入/导出独立 JSON、更细粒度的服务端权限（OP 等级 / 权限节点）、更多附属炮弹组件覆盖。
