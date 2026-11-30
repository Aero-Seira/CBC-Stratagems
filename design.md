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
- **发射参数（`launch`）**：`spawn_height`、`spawn_scatter`、`power`、`spread`。每条齐射还可独立配置下表中的字段。

| JSON 字段 | 默认值 | 可选行为 |
| --- | --- | --- |
| `motion_mode` | `"ballistic"` | `"glide"` 沿初速直线飞行，自由飞行期间的重力和阻力为零 |
| `smoke_trail` | `true` | `false` 关闭飞行烟迹，曳光组件仍可使用 |
| `no_ricochet` | `false` | `true` 禁止方块跳弹，CBC 继续判定穿透或停止 |
| `impact_effect` | `"default"` | `"sparks"` 使用 CBC 金属火花，`"none"` 隐藏方块命中粒子；声音、水花和爆炸由 CBC 处理 |
| `durability_mass` | 弹种值 | 有限浮点数 0–128，设置初始质量与耐久质量，0 在首次方块接触处停止 |
| `penetration` | 弹种值 | 有限浮点数 0–128，参与 CBC 的硬度差与质量损失计算 |
| `toughness` | 弹种值 | 有限浮点数 0–128，参与 CBC 的命中碎裂判定 |
| `origin_lock` | `"none"` | `"volley"` 按齐射索引跨重复轮次锁定，`"strike"` 在选择该模式的齐射间共享发射点 |
| `fire_sound` | 无 | 已注册音效或资源包音效 ID。成功生成后在发射点播放，同一标记每 tick 每个 ID 最多一次 |

### 1.2 单一调度源（`StratagemFireSchedule`）

对于每条齐射，第 `r` 轮（`0 <= r < repeat`）第 `i` 发（`0 <= i < shots`）的开火时刻固定为：

```text
exactFireTick = start_ticks + r * repeat_interval_ticks + i * shot_interval_ticks
fireTick = floor(exactFireTick + 1e-9)
```

- 全部展开后的 `ScheduledShot` 按 `(exactFireTick, order)` 稳定排序。发射间隔接受 0 至 6000 之间的有限小数，旧整数 JSON 保留原时序。
- 计划总时长 `totalDurationTicks = max(lastFireTick + 1)`（空计划为 `0`）。
- 服务端 `StratagemMarkerEntity` 打击执行、`StratagemTerminalScreen` 详情统计、`StratagemEditorScreen` 时间轴预览三处全部调用 `StratagemFireSchedule`，禁止复制展开逻辑。

### 1.3 落点策略（`StratagemTargetingSpec`）

| `type` | 关键参数 | 计算规则 |
| --- | --- | --- |
| `precise` | 无 | 直接瞄准 `markerPos` |
| `random_area` | `radius` | 在以 `markerPos` 为圆心、半径 `radius` 的水平圆盘内按面积均匀采样（`sqrt(rand) * radius`） |
| `vector_path` | `start_offset_x/z`, `end_offset_x/z`, `path_speed` | 速度为 0（默认）时按本轮发次线性均分路径，单发取起点。正值以格/秒计，从整条齐射的起始时刻连续推进，抵达终点后停留 |
| `auto_lock` | `lock_radius`, `hostile_only` | 在以 `markerPos` 为中心、边长 `2 * lock_radius` 的立方体内搜索最近活体生物（排除施放者，开启 `hostile_only` 时仅限 `Enemy`）；无目标时回退到 `markerPos` |

`path_speed` 接受 0 至 512 之间的有限数值。正速度下，每发沿路径前进的总距离为 `path_speed * max(0, exactFireTick - start_ticks) / 20`，上限为路径长度。轮间等待也计入经过时间，同 tick 内各发按精确时间各自取点。路径长度不超过 `1e-6` 格时取起点。

每条齐射可独立设置 `targeting.relative_to_thrower` 与 `trajectory.relative_to_thrower`，两项均默认 `false`。绝对坐标下，编辑器画布向右是东（+X），向上是北（−Z）。相对坐标下，同一张画布向右（+X）是投掷者右手方向，向上（−Z）是出手时的水平前方。例如从 `(0, 0)` 到 `(0, -32)` 的路径会向前推进 32 格。旋转保留连续偏航角，Minecraft yaw 0° 朝南，90° 朝西。圆盘采样的偏移同样随之旋转，自动锁定直接采用实体的世界坐标。

### 1.4 弹道路径、发射点与环境阻隔校验

- **路径解析（`StratagemEnvironment.resolveFirePath`）**：
  - `fixed`：按从北向顺时针方位角 `spawn_bearing_degrees` 与水平距离 `spawn_distance` 计算固定水平偏移。相对模式下 0° 从投掷者前方来袭，90° 从右侧来袭。方位表示生成点相对落点的方向，落地阻隔预检与实际发射均使用同一投掷朝向。
  - `auto`：有效搜索半径 `r_max = min(search_radius, spawn_height / tan(min_elevation_degrees))`，按 `radius_steps × bearing_steps` 离散采样，选择阻隔跨度最小的候选路径（阻隔并列时优先水平偏移更大者，形成更明显的斜射入角）。
- **发射点与方向**：
  - 每发独立求 `targetPos`。首次锁定时，以当发落点加路径偏移和生成高度求基点，Y 限于 `[minBuildHeight + 1, maxBuildHeight - 1]`。无锁时逐发重算。每发围绕基点独立施加水平 `spawn_scatter`，为 0 时精确复用基点。标记 NBT 保存整轮基点与按齐射索引记录的基点。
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
  "name": { "translate": "stratagem.cbc_stratagems.orbital_380mm_he_barrage" },
  "icon": "cbc_stratagems:textures/icon/orbital_380mm_he_barrage.png",
  "command": ["right", "down", "up", "up", "left", "down", "down"],
  "cooldown_ticks": 3600,
  "countdown_ticks": 70,
  "fire_plan": {
    "volleys": [
      {
        "projectile_stack": {
          "id": "cbc_stratagems:heavy_he_shell",
          "count": 1,
          "fuze": { "id": "createbigcannons:impact_fuze" },
          "tracer": { "id": "createbigcannons:tracer_tip" }
        },
        "start_ticks": 0,
        "shots": 3,
        "shot_interval_ticks": 20,
        "repeat": 6,
        "repeat_interval_ticks": 100,
        "targeting": { "type": "random_area", "radius": 32.0 },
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

- CBC 大炮炮弹由 `ProjectileBlock#getProjectile(Level, ItemStack)` 创建，并由 `FuzedProjectileBlock` / `FluidShellBlock` 负责将 `ItemStack` 上的 fuze、tracer、fluid 组件迁移到实体（`ProjectileBlock.java:106-116`、`FuzedProjectileBlock.java:63-67`、`FluidShellBlock.java:81-88`）。
- CBC 炮管发射末端也是 `setPos` → `setChargePower` → `shoot` → `addFreshEntity`（`MountedBigCannonContraption.java:455-464`）。
- 弹药伤害、爆炸威力、穿深、韧性、重力与阻力由 CBC `MunitionPropertiesHandler` 与其数据包驱动（`MunitionPropertiesHandler.java:37-66`）。
- **未找到**：CBC 没有公开的“任意位置发射炮弹”高层 API，也没有从任意 `EntityType` 反查炮弹物品与组件的通用 API。

### 2.2 适配层设计（`compat/cbc/`）

- **`CbcProjectileCatalog`** 按命名空间与路径排序、缓存可选物品 ID。大炮弹按 `BlockItem` 的 `ProjectileBlock<?>` 判定。机炮弹通过 `AutocannonRoundItem` 或 `AutocannonAmmoItem` 的 `getEntityType(defaultStack)` 判定，引信使用 `FuzeItem`，曳光物品按 CBC 配方匹配 `CBCItems.TRACER_TIP`。编辑器与服务端校验共用该目录。
- **`CbcProjectileLauncher`** 从物品默认栈创建配置指定数量的副本。大炮弹由方块工厂读取引信、曳光和流体组件，带引信槽的大炮弹沿用碰炸引信缺省值。机炮弹使用 CBC 的 `getAutocannonProjectile(stack, level)` 工厂。AP、高射榴弹和机枪弹可按各自物品 ID 配置。通用机炮弹药筒的 `ItemStack` 入口支持已装弹的栈，弹头的 `FUZE` 和机炮曳光标志随弹生效。
- 两类实体均设置发射者、生成点与装药，按目标方向调用 `shoot` 后加入服务端世界。机炮弹寿命读取 CBC 钢制机炮材质的 `projectileLifetime`。高射榴弹按所配引信产生 CBC 的 `FlakExplosion` 和破片。
- 四种专用弹共用 CBC 引信、曳光和炮管装填流程。实体类型确定打击档位，CBC 引信决定起爆时机。实炮发射空引信槽炮弹时保留空槽；战备发射时沿用缺省碰炸引信。原生 CBC 弹药从两种入口发射时都使用自身的起爆逻辑。
- 四种外壳模型从地面起高 24、31、28、32 像素。放置态与装填快照默认使用 `in_flight=false`。弹体渲染时选择朝北的 `in_flight=true` 模型，烘焙时沿弹轴校准支点并缩放外壳，朝向与曳光绘制沿用 CBC。物品、放置方块与 Flywheel 实例共用同一组头部和底部引信附件。

### 2.3 兼容红线与隔离状态

- **不支持边界**：第一阶段不支持只注册实体、不提供可发射弹药物品的 entity-only 附属炮弹。
- **禁止依赖**：禁止调用 `MountedBigCannonContraption#fireShot` 或复制炮管装填/故障/后坐逻辑；禁止为附属炮弹维护硬编码白名单。
- **包隔离状态**：所有 `rbasamoyai.createbigcannons.*` 直接引用已完全收敛在 `compat/cbc/`（发射、弹种目录、专用弹注册与渲染）。

### 2.4 服务端打击破坏

马赫波与常规外圈共用脆弱方块判定。天然地层和松土受保护，未标记的模组装饰方块可按低于泥土基准的静态硬度和抗爆性参与清扫。判定按方块状态缓存，数据包重载标签时刷新。

四种专用弹在服务端由引信回调启动对应的打击破坏。默认倍率下，380mm 在起爆时一次开挖半径 11–13 格的球形核心，同时对两倍核心半径内的实体造成伤害和击退，随后结束。500kg 瞬时开挖半径 26–30 格的核心，外波分 10 道球壳推进至 52–60 格。实体默认按距离承受全额暴露伤害和冲量，服主可用 `destruction.entityDamageShielding` 启用掩体减伤。裂变与聚变在起爆地形上判定地表热闪光视线，接地与地下起爆时按水平欧氏距离与四象限轮转推进连续坑面。空爆时按各列原始柱顶到爆心的水平距离和下落高度确定到达 tick，同一 4×4 小片中的高塔与低地可分别命中。每列一次掘到终深，外圈结构扫描上限逐渐收向原地表。马赫波按白色穹顶的服务端半径推进。独立的四象限游标只枚举一次 4×4 小片，按起爆时柱顶的三维距离启用小片，各列与断开的脆弱方块分别等到球面抵达。爆心距正下方地表达到脆弱半径时跳过该扫描。外缘 80% 至 100% 按固定种子的 4×4 斑块平滑衰减。小片在持续波抵达后触发实体接触，原版爆炸粒子沿当 tick 实际开挖的平均半径均匀分布。尘裙与持续波共享加速后的推进曲线，尘裙生成持续至演出时长的 95%，底部烟雾追随本地已加载区块的碰撞面。烟柱对坑底的追随权重从根部的 1 平滑降至半高处的 0。默认保留裸露岩层的原材质，服务器可通过 `destruction.alterBlockMaterials` 开启焦化。聚变额外在第 0–9 tick 施加 EMP。每次启用破坏的专用弹起爆发布一次扩展事件。关闭破坏时仍发送带离地距离的打击特效。核爆读取爆心上方连续天然岩土的厚度。五次平滑曲线按覆盖厚度与 0.85 倍中心坑深之比，从地表全强度过渡到封闭洞室。浅埋时地表冲击波与热闪光从岩土顶面传播，侧面露天的岩柱按地表起爆处理。水面与水下起爆均以原始海床计算挖深，核心将普通方块与流体清为空气，保留不可破坏方块及达到阈值的宿主。外圈射线中纯水每格消耗 0.06 透射预算。服务器按独立配额唤醒暴露的流体边界。核心横向半径分别为 56 格与 76 格。爆心以下逐列按方块中心与三维核心球的交点拆分开挖区间，球外流体保留。持续波按实体中心到爆心的三维距离衰减，地表粒子也按采样点的三维距离限界。地表起爆时，核心内穿过爆心水平面的高柱从原柱顶切至以爆心为基准的碗底，外圈逐渐减弱对崖顶的削平。干燥空爆的挖深与削坡均按爆心下方的间距衰减。主线程复制区块数据，工作线程按列规划坡度与连续开挖区间，主线程按到达时间提交。同一批次内，核爆按区段合并可安全直写的列区间，逐格登记区块同步，按区段合并寻路更新。方块实体和自定义移除回调沿用原版方块写入流程。普通模组方块按当前位置的物理属性透射和开挖，硬遮挡阈值 `destruction.shieldResistanceThreshold` 默认为 3,600,000。服务器在起爆时读取破坏半径、威力、阈值与实体遮挡设置。威力控制掘进、穿透与实体打击，波的水平范围与时序由半径参数决定。树冠从实际命中的树干或叶片逐列向上清理，每格检查起爆时的掩体。预算、材质与时序见[打击破坏规格](docs/destruction-design.md)。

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

两端共享的 `StrikeWaveMath.shockRadius` 同时驱动半球外观、贴地凝结和抵达判定。裂变从 2.00 马赫、聚变从 2.35 马赫起步，分别在约 145、200 格（每次可浮动 8%）减速到每 tick 17.15 格。可见波面消散后，声波继续传播。裂变与聚变的强破坏区名义半径分别为 95、119 格。岩层切深在强区球面边缘归零。松土剥蚀延伸至强区与断木半径之间距离的 32%，裂变与聚变的名义上限分别为 111.45、143.15 格。默认威力下，强区边缘的松土切深分别为 2.2、2.6 格。向外，8 格与 2.8 格尺度的噪声叠加逐列扰动，形成深浅相间的土坑和残存草皮，越靠近松土上限，浅坑越稀疏。弱区前 60% 内，石砖、木板和原木沿球面距离依次得以保留。八格连续噪声与距原地表的高度共同决定树干断点。裂变约 146–180 格、聚变约 195–245 格形成秃树林，马赫波清除暴露的叶冠、草木和玻璃。四档预设均按开挖前的离地距离平滑调整火球下沿、云高与抛散轨迹数。核爆尘裙和吸入柱随持续波抵达地面逐渐生成，贴地凝结采用马赫波的三维交线。火雨随下落位置采样当前地形。真实核爆按玩家眼部位置判定，客户端依据起爆 gameTime 推进，迟到时补算波面首次抵达的 tick。纯演出预览继续采样相机。爆音、震屏与视场脉冲共用该 tick。

`impact_shockwave` 以相机射线求球面交点，在像素格内偏移场景采样，按四档覆盖率绘制凝结边缘。Fancy 在爆炸可见期间将原版云绘入独立颜色和深度目标，烟团与光晕使用云层覆盖率以及绘云前的世界深度。Fabulous 在透明合成后将主颜色与世界深度配对，并采样原版云层目标。烟团与星芒先于折射绘制。着色器对目标像素和偏移采样位置都检查前景遮挡。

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
  1. **基础信息区**：可编辑 `custom/` ID（新建时客户端预检合法性与冲突、服务端冲突直接报错）、显示名称、自定义图标路径与实时预览，或从当前资源包的 `textures/icon/**/*.png` 搜索带缩略图的图标、WASD 指令录入板（实时前缀冲突高亮）、冷却/倒计时、启用开关。
  2. **炮弹与组件区**：炮弹（`CbcProjectileCatalog`）、引信（`FuzeItem`）、曳光（CBC 曳光弹头）、流体（全流体）均采用带筛选框的模态下拉列表（物品带图标），引信计时/引爆距离与流体量采用纯数字输入。
  3. **时间轴区**：可视化齐射时间线，拖动齐射 marker 调整 `start_ticks`，编辑发数/间隔/重复/重复间隔，淡色预览重复轮次。间隔以 0.25 tick 步进，也接受直接输入小数。可滚动的发射区提供弹道覆盖、发射点锁定和开火音效。数值可步进或直接输入，清空并确认可恢复弹种默认值。音效列表置顶四种 CBC 开火声，支持筛选注册音效、输入资源包 ID 和试听。
  4. **落点坐标系区**：切换 4 种 targeting 类型并在 2D 坐标系中直接拖动对应几何（散布圆/矢量起终点/锁定半径），相对投掷朝向可单独切换，启用时画布显示“前方 ↑”。矢量路径上的圆点标出选中齐射各轮的计划落点。输入路径速度时即时预览，Esc 恢复原值；步进按钮每次调整 1 格/秒。固定弹道区另有独立朝向开关。
- **精确数值输入**：点击步进按钮之间的数值，直接输入原始 tick 数或坐标。Enter 或小键盘回车提交，Esc 撤销本次输入。鼠标切换控件、滚动参数栏或保存时先提交当前数值。所有步进与输入共用字段范围；数量上限取自弹药物品，固定方位角按 360° 取模。矢量起终点的四个有符号坐标与画布双向同步，自动弹道可编辑方位和半径采样数。
- **保存与放弃保护**：客户端预检 + 服务端复验（含前缀冲突拒绝，避免“保存成功但被静默禁用”），具体错误由 `ClientboundStratagemSaveResultPacket` 逐条回显；存在未保存修改时 ESC/返回弹出放弃确认。

---

## 6. 网络协议（`ModPackets`，Protocol Version `18`）

协议 18 在发射参数末尾依次追加三个可选 float、发射点锁定枚举和可选音效 ID。实体独立同步并保存弹道覆盖，读档保留穿透后剩余质量。六种内置战备均使用 `strike`。旧 JSON 缺省时逐发求发射点、使用弹种属性且无开火音效。

协议 17 将发射间隔编码为 double，随齐射传输四项发射设置。服务端在生成前设置实体同步标志并保存到 NBT，保存校验错误按可翻译组件传输。

协议 16 将起爆包末尾的接地标记改为开挖前的离地距离（float，单位为格）。正无穷表示采样范围内无支撑面，NaN 供预览在创建时采样一次本地地形。协议 15 将玩家眼位进入马赫波的服务端 tick 单播给本人，计时先于击退生效。协议 14 在起爆包末尾追加 groundAtIgnition（boolean），记录服务端开挖前的接地状态，供迟到的客户端重放。协议 13 在起爆包末尾新增 blastId（long），并按跟踪区块同步已提交表面的修订。协议 12 引入服务端起爆 tick、共享随机种子与半径倍率。协议 11 在落点的 `StreamCodec` 末尾追加 `path_speed`（double）。客户端与服务端须使用同一协议版本。全链路使用 NeoForge `PayloadRegistrar` 与 typed `StreamCodec`（无 JSON 字符串透传通道）：

| 方向 | Payload | 职责 |
| --- | --- | --- |
| S → C | `ClientboundStratagemDefinitionsPacket` | 登录、`/reload`、自定义变更后同步生效战备摘要（含完整 `StratagemFirePlan`） |
| S → C | `ClientboundPlayerStratagemDataPacket` | 同步玩家已解锁战备集合、冷却结束时间戳与无冷却开关 |
| S → C | `ClientboundStratagemInputStatePacket` | 同步输入状态（`INACTIVE`/`ACTIVE`/`COMPLETE`/`FAILED`）、当前输入序列、反馈类型与提示文本 |
| S → C | `ClientboundOpenStratagemTerminalPacket` | 打开或刷新终端界面，携带全量目录（含禁用项）与 `canCustomize` 权限标记 |
| S → C | `ClientboundStratagemSaveResultPacket` | 回显自定义战备保存结果、新 ID 或逐条校验错误 |
| S → C | `ClientboundStratagemImpactFxPacket` | 坐标、强度、预设、起爆 gameTime、变化种子、半径倍率、blastId 与开挖前离地距离。纯预览使用 tick −1、倍率 1、ID 0 |
| S → C | `CbcBlockImpactPacket` | 为自选方块命中特效携带 CBC 原始命中包及粒子模式，炮弹移除后仍可播放 |
| S → C | `BlastArrivalPacket` | 爆炸 ID 与相对起爆时刻的穿越 tick。旁观者同样收到本人的穿越时刻 |
| S → C | `BlastSurfacePacket` | 爆炸 ID、区块坐标、修订号、提交 tick、最多 32 个接触点。点含局部 X/Z、真实表面 Y、法向、流体标记及进度 |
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
