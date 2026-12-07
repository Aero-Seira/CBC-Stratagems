# CBC-Stratagems 技术设计文档

> 本文档是 **CBC-Stratagems** 的权威架构与技术规格说明，与当前代码实现保持同步。
> - 原始玩法设想见 [`docs/stratagem-concept.md`](docs/stratagem-concept.md)
> - CBC 与原版源码调研证据见 [`research/cbc-source-map.md`](research/cbc-source-map.md)
> - 代码地图、路线图与验收清单见 [`docs/implementation-plan.md`](docs/implementation-plan.md)

---

## 0. 范围与设计前提

- **目标平台与依赖**：Minecraft `1.21.1` / NeoForge `21.1.225` / Create `6.0.10-280` / Create Big Cannons `5.11.6+mc.1.21.1` / RPL `2.1.2`。
- **核心目标**：手持呼叫装置输入方向指令 → 投掷信标 → 落点光柱与屏幕抵达倒计时 → 高空 CBC 炮弹按飞行时间提前发射，在预计时刻抵达。终端与编辑器可导出战备 JSON。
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

内置目录包含 12 个战备，资源 ID 的命名空间为 `cbc_stratagems`。名称键使用 `stratagem.cbc_stratagems.<id>`。下表为服务端基准值，20 tick 为一秒。三种飞鹰战备按 150 秒补给时间均摊到各自的基础使用次数，撕裂者沿用 HD1 的呼叫与冷却时间。

| ID | 呼叫倒计时（tick） | 冷却（tick） |
| --- | ---: | ---: |
| `orbital_precision_strike` | 40 | 1800 |
| `orbital_gatling_barrage` | 40 | 1400 |
| `orbital_airburst_strike` | 40 | 1800 |
| `orbital_120mm_he_barrage` | 100 | 3600 |
| `orbital_380mm_he_barrage` | 120 | 4800 |
| `orbital_gas_strike` | 40 | 1500 |
| `orbital_railcannon_strike` | 20 | 3600 |
| `eagle_strafing_run` | 50 | 600 |
| `eagle_cluster_bomb` | 80 | 750 |
| `eagle_500kg_bomb` | 70 | 3000 |
| `hellbomb` | 100 | 6000 |
| `shredder_missile_strike` | 180 | 4200 |

`StratagemFirePlan` 采用单一时间线模型，仅由一组齐射（`volleys: List<StratagemFireEntry>`）构成，不再使用早期的 `phases` / `type(instant|fire_grid)` 双范式。每条 `StratagemFireEntry` 包含：

- **炮弹栈（`projectile_stack`）**：`id`、`count`，可选 `fuze`（`id`、可选 `timer_ticks`、`detonation_distance`）、`tracer`（`id`）、`fluid`（`id`、`amount`、可选 `potion` 与 `bottle_type`）。
- **时序参数**：`start_ticks`（相对打击开始）、`shots`、`shot_interval_ticks`、`repeat`、`repeat_interval_ticks`。
- **落点策略（`targeting`）**：见 §1.3。
- **弹道寻路（`trajectory`）**：见 §1.4。
- **发射参数（`launch`）**：`spawn_height`、`spawn_scatter`、`power`、`spread`。每条齐射还可独立配置下表中的字段。

| JSON 字段 | 默认值 | 可选行为 |
| --- | --- | --- |
| `motion_mode` | `"ballistic"` | `"glide"` 沿初速直线飞行，自由飞行期间的重力和阻力为零 |
| `smoke_trail` | `true` | `false` 关闭飞行烟迹，曳光组件仍可使用 |
| `no_ricochet` | `false` | `true` 禁止方块跳弹，CBC 继续判定穿透或停止 |
| `impact_effect` | `"default"` | `"sparks"` 使用 CBC 金属火花，`"none"` 隐藏固体命中粒子。专用弹首面停止时的声音规则见下文 |
| `durability_mass` | 弹种值 | 有限浮点数 0–128，设置初始质量与耐久质量，0 在首次方块接触处停止 |
| `penetration` | 弹种值 | 有限浮点数 0–128，参与 CBC 的硬度差与质量损失计算 |
| `toughness` | 弹种值 | 有限浮点数 0–128，参与 CBC 的命中碎裂判定 |
| `origin_lock` | `"none"` | `"volley"` 按齐射索引跨重复轮次锁定，`"strike"` 在选择该模式的齐射间共享发射点 |
| `fire_sound` | 无 | 以该发的发射为基准，默认在成功发射处播放。同一标记每 tick 每个 ID 最多一次 |
| `incoming_sound` | 无 | 以该发预计抵达为基准，在信标处播放。飞鹰引擎和掠过音各按每轮齐射去重，同一飞鹰音同时填入两栏时采用开火栏 |
| `fire_sound_offset_ticks` | 0 | −400 到 +200 的整数，负值提前、正值延后，最早在部署时播放 |
| `incoming_sound_offset_ticks` | 自动 | 同一范围。缺省时普通音提前 28 tick、轨道空爆弹来袭提前 32 tick、飞鹰掠过提前 24 tick、引擎提前 80 tick。显式 0 在预计命中时播放 |
| `impact_sound` | 无 | 弹体首次接触方块或实体时播放，已触发状态随弹体保存 |
| `explosion_sound` | 弹种默认 | 战备爆炸包携带的主爆覆盖音，参与客户端峰值控制。CBC 原生引信在实际起爆回调播放所选声部 |

### 1.2 单一调度源（`StratagemFireSchedule`）

对于每条齐射，第 `r` 轮（`0 <= r < repeat`）第 `i` 发（`0 <= i < shots`）的目标抵达偏移沿用调度字段：

```text
exactFireTick = start_ticks + r * repeat_interval_ticks + i * shot_interval_ticks
fireTick = floor(exactFireTick + 1e-9)
```

- 全部展开后的 `ScheduledShot` 按 `(exactFireTick, order)` 稳定排序。发射间隔接受 0 至 6000 之间的有限小数，旧整数 JSON 保留原时序。
- 计划总时长 `totalDurationTicks = max(lastFireTick + 1)`（空计划为 `0`）。
- 每发的发射偏移为 `fireTick - travelTicks`。非零倒计时的预计抵达基准为配置值加 20 tick。自定义弹道若需要更长的飞行时间，最早在部署时发射，实际接触可晚于预计时刻。零倒计时沿用飞行提前量，可在部署当 tick 发射。相同发射 tick 保留原计划顺序；不同速度的齐射可以按抵达顺序的逆序发射。
- 服务端 `StratagemMarkerEntity` 打击执行、`StratagemTerminalScreen` 详情统计、`StratagemEditorScreen` 时间轴预览三处全部调用 `StratagemFireSchedule`，禁止复制展开逻辑。

### 1.3 落点策略（`StratagemTargetingSpec`）

| `type` | 关键参数 | 计算规则 |
| --- | --- | --- |
| `precise` | 无 | 直接瞄准 `markerPos` |
| `random_area` | `radius` | 在以 `markerPos` 为圆心、半径 `radius` 的水平圆盘内按面积均匀采样（`sqrt(rand) * radius`） |
| `vector_path` | `start_offset_x/z`, `end_offset_x/z`, `path_speed` | 速度为 0（默认）时按本轮发次线性均分路径，单发取起点。正值以格/秒计，从整条齐射的起始时刻连续推进，抵达终点后停留 |
| `auto_lock` | `lock_radius`, `hostile_only` | 以信标为球心，在半径内按最大生命值降序、距离升序捕获有效活体。排除施放者、旁观者和无敌实体，`hostile_only` 限定 `Enemy`。已有目标在 1.25 倍半径内保持锁定，更高生命值的威胁可抢占锁定。开火使用目标当前包围盒中心，失锁时瞄准信标 |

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
- CBC 原生流体弹按当前数据包的 `fluid_shell_capacity` 校验装量，默认范围为 1–2,000 mB。例：`"fluid": {"id":"create:potion","amount":1000,"potion":"minecraft:poison","bottle_type":"splash"}`。药水 ID 来自原版药水注册表，瓶型可选 `regular`、`splash`、`lingering`。指定药水时瓶型缺省为 `regular`。旧定义仅含流体 ID 与装量，仍按原样导出。
- 发射器把药水内容和 Create 瓶型写入 `EndFluidStack` 的组件补丁，经 `FLUID_CONTENT` 交给 CBC 方块工厂。CBC 5.11.6 在液滴命中生物时施加药水效果，命中方块时生成携带药水的 `GasCloudEntity`。三种瓶型共用这些命中规则。
- 两类实体均设置发射者、生成点与装药，按目标方向调用 `shoot` 后加入服务端世界。机炮弹寿命读取 CBC 钢制机炮材质的 `projectileLifetime`。高射榴弹按所配引信产生 CBC 的 `FlakExplosion` 和破片。
- 七种专用弹共用 CBC 引信、曳光和炮管装填流程。轨道弹接触方块或实体即可触发一次动能打击。其他禁穿专用弹携带标准撞击引信时首面触爆，其余情况由已装引信决定起爆时机。实炮发射空引信槽炮弹时保留空槽；战备发射时沿用缺省碰炸引信。原生 CBC 弹药从两种入口发射时都使用自身的起爆逻辑。
- 模型沿 +Y 指向目标，每 16 个模型单位为一格。380mm 外壳高 28，橄榄绿弹肩在 Y=20.5 接入 22.5° 和 45° 两段斜面，钝顶承接头引信。500kg 与撕裂者均高 48，弹身宽分别为 7.5 和 6。两者的 22.5° 单段锥面分别从放置高度 Y=38.5、40 延伸至 46.5，再接宽 0.875 的弹尖。弹身使用 128×128 图集，侧面每模型单位对应两个纹素，斜面保留独立的 64×64 裁边遮罩。
- 两款三格弹的原始网格占 Y=−16..32，主体根变换沿 +Y 平移一格。物品视图按烘焙后的 Y=0..48 取景。带引信物品在复合模型外层显式使用单位变换，由弹体和引信子模型分别应用自己的根变换。飞行子模型覆盖主体平移，绕原始中心 (8,8,8) 等比放大至 1.1 倍。
- 发射型地狱火外壳高 37.5。尾帽、黄环、肋板舱体与四片黄边襟翼位于 Y=0..18.5，翼展 22.5、翼厚 1.5。宽 9.75 的方形舱体经对边宽 13、15.75 的八角法兰过渡到对边宽 18 的正八角底座。正面、侧面和 45° 对角投影均宽 18，22.5° 时最宽 19.483。深炭灰铆接肋板占 Y=20..30，黄黑斜纹带占 30..31.5，暗钢底唇占 31.5..32。八片 45° 梯形斜甲从 Y=32 收至 36.5，对边宽 9 的八角钝顶帽在 Y=37.5 承接头引信。
- 地狱火主体使用 NeoForge 复合模型。尾段保留 20 个原版元素，轴向与绕 Y 轴转 45° 的子模型共用一个 OBJ 网格。每个宽 18 的侧面边长 7.456，纹理横跨 15 个纹素。法兰、顶帽和舱翼接缝仅铺外露多边形，舱翼接缝只在轴向实例绘制。外壳与斜甲、台面各用一张 128×128 图集。
- 地狱火的原始元素和旋转支点下移 8 单位，主体根变换上移半格。带引信物品在复合模型外层使用单位变换；飞行子模型按原始网格中心校准后缩放 1.25 倍。倒置子模型覆盖主体变换，根平移为 −0.5 格，旋转后 Y′=32−Y。石面上方依次是暗钢底唇（0..0.5）、警戒带（0.5..2）和装甲鼓体及法兰（2..13.5）。底引信在尾槽 Y′=30.5..32，前端斜面和钝顶帽位于地下 5.5 单位内。
- 倒置地狱火的选框与碰撞箱覆盖 X/Z=0..16、Y′=0..24。普通方块实体渲染器和 Flywheel 共用引信姿态，倒置绕方块中心旋转后上移一格。地狱火与两款三格弹的引信渲染包围盒沿放置方向扩两格，倒置地狱火再向上扩一格。
- 放置态与装填快照默认使用 `in_flight=false`。弹体渲染时选择朝北的 `in_flight=true` 模型，烘焙时沿弹轴校准支点并缩放外壳，朝向与曳光绘制沿用 CBC。物品、放置方块与 Flywheel 实例共用同一组头部和底部引信附件。

500kg、地狱火与撕裂者的数据包默认穿透为 0，耐久质量为 2。专用弹以编辑器覆盖后的有效属性判定首面碰撞。穿透或初始质量为零时停止，已装 CBC 撞击引信在碰撞点立即引爆，其他引信保留自身时机。380mm 默认穿透为 1、质量为 2。正穿透与正质量沿用 CBC 方块命中流程。

首面停止时先向命中方块发送原生弹体回调，再处理引信。服务端按 CBC 装甲提供器返回的每个材质状态各排入一个非偏转命中包，位置取碰撞点，方向取本 tick 速度与受力之和的反向。`default` 由 CBC 根据材质选择粒子和声音，`sparks` 使用 CBC 金属火花并保留材质音。该停止分支的 `none` 省略整个 CBC 命中包，500kg 接触音和延时引信仍独立播放。轨道炮默认使用专属命中特效，显式选择 `sparks` 可额外请求一次 CBC 命中。普通 CBC 弹沿用自身的命中判定，选择 `none` 时仍保留原有材质音。

固体命中包按碰撞点所在区块的实际追踪玩家发送。高速弹可在服务端更新实体位置前跨入玩家视野。`default` 使用 CBC 原生网络封装，其他模式使用现有的 `CbcBlockImpactPacket`。水花沿用 CBC 的发包路径。

三种新增弹药均使用 28 单位高的放置模型、头底引信附件和居中的飞行模型。集束弹与空爆弹的默认穿透和耐久质量均为零。轨道弹的弹药属性提供额外装药 8，内置轨道炮战备以 128 格每 tick 的初速发射。

### 2.3 兼容红线与隔离状态

- **不支持边界**：第一阶段不支持只注册实体、不提供可发射弹药物品的 entity-only 附属炮弹。
- **禁止依赖**：禁止调用 `MountedBigCannonContraption#fireShot` 或复制炮管装填/故障/后坐逻辑；禁止为附属炮弹维护硬编码白名单。
- **包隔离状态**：所有 `rbasamoyai.createbigcannons.*` 直接引用已完全收敛在 `compat/cbc/`（发射、弹种目录、专用弹注册与渲染）。

### 2.4 服务端打击破坏

马赫波与常规外圈共用脆弱方块判定。天然地层和松土受保护，未标记的模组装饰方块可按低于泥土基准的静态硬度和抗爆性参与清扫。判定按方块状态缓存，数据包重载标签时刷新。

机炮弹头 `cbc_stratagems:strafe_autocannon_round` 可装入 CBC 弹药筒。战备编辑器通过注册表发现弹头。内置飞鹰机枪扫射沿投掷方向设置 96 格路径，三组齐射各发 20 枚惯性引信弹，组内间隔 1 tick。裸弹在实体或固体首面接触时起爆，装引信时由 CBC 的飞行、路径、碰撞和寿命回调决定。固体命中先调用方块自身的投射物回调，随后停止飞行。显式配置 `impact_effect: sparks` 才附加 CBC 材质命中包。

`tactical.strafe.radius` 默认 5 格，`tactical.strafe.damage` 默认 18 点。以实体碰撞盒中心计算距离，球内伤害线性降至边缘的 6 点。球外为零。按 NeoForge 爆炸事件保留的实体应用带 `bypasses_cooldown` 标签的伤害。同一发的触发状态随实体保存。关闭 `destruction.enabled` 仍发送命中效果及声音覆盖 ID。客户端每发创建接触星芒、2–4 条地形裁切残影、乳白色 CBC 火花与一缕薄雾，256 格内每 tick 最多播放两次扫射命中声。

服务端 `tactical.strafe.breakBlocks` 默认开启。扫射爆炸只检查中心落在球内、已加载且在建筑高度内的方块。候选方块须无流体、非空气、未带 `minecraft:dirt` 标签，硬度满足 `0 ≤ hardness < 0.5`，对本次爆炸的抗性也须严格小于 0.5。爆心到方块中心的射线可穿过脆弱方块，遇其他方块时按实际碰撞形状判断遮挡。因此暴露的玻璃、树叶和短草会被清除，土墙后的玻璃仍保留。扫射先以 `DESTROY` 将暴露候选提交给 `ExplosionEvent.Detonate`，再复核事件保留位置的加载状态与材质并调用 `removeBlock(pos, false)`。关闭此配置时以 `KEEP` 提交空方块列表，实体伤害仍生效。

三种大炮战术弹在服务端分别读取 `destruction.cluster`、`destruction.airburst` 与 `destruction.railcannon`。集束与空爆沿用可重载的掩体标签 `cbc_stratagems:fragile_cover`，轨道弹使用独立的穿甲伤害类型。每次局部命中先向保护监听器提供实际方块、实体列表。

空爆向下最多探测 160 格。爆心下方深度不超过 12 格时沿用配置半径，更高时每格深度增加 0.42 格半径，上限为配置值的三倍（默认 54 格）。实弹按覆盖面积发出 64–420 条射线，遇到未加载区块即停止。保护过滤和实际伤害结算后，最多 12 个实体中心替换地面采样，优先占用未命中的槽位。集束弹筒在半径内分区随机取点并打乱顺序，每枚子弹药独立抽取第 1–5 tick；调度器在编辑和探测预算内处理同 tick 到期的全部子爆。

飞鹰集束弹沿投掷朝向的横轴从 −32 格扫至 +32 格，共投放 12 枚碰炸弹筒，间隔 1 tick。弹体使用炭黑色分配舱、窄黄环、金黄色弹鼻与四片尾翼。轨道空爆弹采用黄铜底、拉丝银色弹壳、黄环与橙色双段弹鼻。内置战备从偏置轨道位置发射六轮，每轮五发，轮距 100 tick，近炸距离 48 格。

原有四档的实体伤害在服务端每次命中时读取 `destruction.damage`。380mm 与 500kg 的峰值分别为 800、1700 HP。裂变与聚变热闪光峰值分别为 5020、12000 HP。基线、尖峰、马赫波、持续波与 EMP 伤害参数和默认值见[破坏设计](docs/destruction-design.md#entity-damage-curves)。中英文配置界面从 NeoForge 的模组列表进入。

原有四种常规及核打击由服务端引信回调启动。默认倍率下，380mm 在起爆时一次开挖半径 11.385–13.455 格的非均匀材质敏感弹坑，同时对两倍核心半径内的实体造成伤害和击退，随后结束。500kg 瞬时开挖半径 26.91–31.05 格的核心，外波分 5 道球壳推进至 1.25 倍半径（33.6–38.8 格）。常规核心中纯水与熔岩每格分别消耗 1.0 与 1.2 能量，含水固体按宿主上下文抗爆值消耗能量，三维方向起伏与逐射线扰动共同决定坑壁。贴地浅角度射线额外形成成簇的坑缘缺口。常规核心清除方块后，对耗尽射线命中且露出坑面的存活方块逐坐标尝试一次 CBC 数据包转化。转化受 CBC 的 `projectilesChangeSurroundings` 开关和领地权限控制，沙砾等重力方块会收到调度刻。500kg 外波对脆弱方块的命中率从 1.1625 倍核心半径起平滑降至外缘的零。实体默认按距离承受全额暴露伤害和冲量，服主可用 `destruction.entityDamageShielding` 启用掩体减伤。裂变与聚变在起爆地形上判定地表热闪光视线，接地与地下起爆时按水平欧氏距离与四象限轮转推进连续坑面。空爆时按各列原始柱顶到爆心的水平距离和下落高度确定到达 tick，同一 4×4 小片中的高塔与低地可分别命中。每列一次掘到终深，外圈结构扫描上限逐渐收向原地表。马赫波按白色穹顶的服务端半径推进。独立的四象限游标只枚举一次 4×4 小片，按起爆时柱顶的三维距离启用小片，各列与断开的脆弱方块分别等到球面抵达。爆心距正下方地表达到脆弱半径时跳过该扫描。外缘 80% 至 100% 按固定种子的 4×4 斑块平滑衰减。小片在持续波抵达后触发实体接触，原版爆炸粒子沿当 tick 实际开挖的平均半径均匀分布。尘裙与持续波共享加速后的推进曲线，尘裙生成持续至演出时长的 95%，底部烟雾追随本地已加载区块的碰撞面。烟柱对坑底的追随权重从根部的 1 平滑降至半高处的 0。默认保留裸露岩层的原材质，服务器可通过 `destruction.alterBlockMaterials` 开启焦化。聚变额外在第 0–9 tick 施加 EMP。每次启用破坏的专用弹起爆发布一次扩展事件。关闭破坏时仍发送带离地距离的打击特效。核爆读取爆心上方连续天然岩土的厚度。五次平滑曲线按覆盖厚度与 0.85 倍中心坑深之比，从地表全强度过渡到封闭洞室。浅埋时地表冲击波与热闪光从岩土顶面传播，侧面露天的岩柱按地表起爆处理。水面与水下起爆均以原始海床计算挖深，核心将普通方块与流体清为空气，保留不可破坏方块及达到阈值的宿主。外圈射线中纯水每格消耗 0.06 透射预算。服务器按独立配额唤醒暴露的流体边界。核心横向半径分别为 56 格与 76 格。爆心以下逐列按方块中心与三维核心球的交点拆分开挖区间，球外流体保留。持续波按实体中心到爆心的三维距离衰减，地表粒子也按采样点的三维距离限界。地表起爆时，核心内穿过爆心水平面的高柱从原柱顶切至以爆心为基准的碗底，外圈逐渐减弱对崖顶的削平。干燥空爆的挖深与削坡均按爆心下方的间距衰减。主线程复制区块数据，工作线程按列规划坡度与连续开挖区间，主线程按到达时间提交。同一批次内，核爆按区段合并可安全直写的列区间，逐格登记区块同步，按区段合并寻路更新。方块实体和自定义移除回调沿用原版方块写入流程。普通模组方块按当前位置的物理属性透射和开挖，硬遮挡阈值 `destruction.shieldResistanceThreshold` 默认为 3,600,000。服务器在起爆时读取破坏半径、威力、阈值与实体遮挡设置。威力控制掘进、穿透与实体打击，波的水平范围与时序由半径参数决定。树冠从实际命中的树干或叶片逐列向上清理，每格检查起爆时的掩体。预算、材质与时序见[打击破坏规格](docs/destruction-design.md)。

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

- **`StratagemBeaconProjectile`（`stratagem_beacon`）** 在松键时记录水平偏航角，信标与落地 Marker 均以浮点 NBT 字段 `thrower_yaw` 保存它，旧存档缺省为 0°。服务端按 `0.60 + 1.35 × BowItem.getPowerForTime(ticks)` 设置投掷速度，蓄力取 0–20 tick，散布为 `1.0F`。客户端按水平移动距离累积滚动四元数。墙面与天花板接触会衰减并反射速度，余下的 tick 内继续检测碰撞。朝上的碰撞面立即部署；首次弹跳后 80 tick 仍未部署则结束。
- 信标的服务端跟踪范围为 16 区块，基础渲染半径为 256 格。九种本模组炮弹的跟踪范围与 Marker 相同，均为 64 区块，实际分发受服务端视距限制。原生 CBC 炮弹沿用各自的实体注册范围。
- CBC 炮弹基类的距离剔除使用 640 格基础半径，信标与炮弹均乘以 `max(0.5, Entity.getViewScale())`。炮弹的渲染包围盒各面外扩 2 格，速度平方大于 0.0001 时再沿正反两个方向纳入一 tick 位移，以覆盖插值中的长弹体。碰撞沿用实体原有包围盒。
- **`StratagemMarkerEntity`（`stratagem_marker`）**：
  - 构造配置时从 `StratagemRegistry` 快照 `countdownTicks` 与 `firePlanSnapshot`，防止信标落地后 `/reload` 导致单次打击混用新旧配置；`firePlanSnapshot` 通过 `StratagemFirePlan.CODEC` + `NbtOps.INSTANCE` 随实体 NBT 持久化（解码失败时记日志并安全回退注册表）。
  - 倒计时归零后，`DATA_ARRIVAL_TICKS` 在前 10 tick 显示“即将抵达 00:00”，后 10 tick 显示“即将抵达”。随后按计划抵达，持续齐射由 `DATA_ACTIVE_REMAINING_TICKS` 显示剩余时间。最后一个计划落点抵达时隐去光柱。
  - 估时使用已解析的发射高度、水平距离、初速和近炸距离。滑翔用直线时间向上取整。弹道在当前维度按 CBC 弹体的重力与阻力逐 tick 估算，最多 400 步。角散布、移动目标、掩体和延时引信会影响实际接触或起爆时刻。
  - 可提前确定的共享原点或散布路径逐发采样并随 NBT 保存。自动瞄准使用发射当 tick 的目标中心，随即停止跟踪音。标记保存有效倒计时、下次调度的 elapsed tick、飞行时间、发射游标和待播开火音的实际坐标，读档时从 elapsed tick 重建声音进度。
  - 含 `AUTO_LOCK` 的标记从生成时选择追踪激光，收到首个实际发射点后开始绘制。每发开火当 tick 将 `lock_shot` 和 `lock_started` 置为 −1，下一发可重新播放锁定音。还有自动瞄准弹待发时保持激光，末发为自动瞄准时保持至标记移除。只剩普通弹待发时立即切回垂直光柱。
  - NBT 保存 `auto_lock_active`、已采样的 `lock_origin` 和目标 UUID（若有）。旧标记按已有发射游标、计划与准备好的原点恢复。飞行中目标死亡或暂未载入时，激光与 HUD 均以信标位置为近端，仍连接同一发射点。
  - 进入抵达阶段时服务端广播实体事件 64。客户端收到事件或观察到剩余 3 tick 以内时保留提示音自然尾音，更早撤销则在 2 tick 内淡出。最后一发预计命中时标记移除，尚待播放的正偏移音效交给维度存档 `cbc_stratagems_delayed_sounds`。
  - 信标通过环境校验后，呼叫者在动作栏收到打击开始通知。所有倒计时长度均使用同一落地音。

### 4.2 双层视觉呈现

1. **3D 世界渲染（`StratagemMarkerRenderer`）**：
   - 飞行与着地共用八面体金属外壳和自发光红带。上壳八瓣在 14 tick 内展开，三层光柱同步渐亮，半径分别为 0.028、0.065、0.13 格。追踪激光沿目标中心至实际发射点绘制。
   - 未采用原版 `Display.TextDisplay`（其关键 setter 为 private，见 `Display.java:796-887`），也未采用 3D billboard 字体绘制。
2. **2D 屏幕投影 HUD（`StratagemMarkerOverlay`）**：
   - 玩家准星对准视野内的 marker 光柱（距离 `<= max_distance`、视线夹角 `<= max_angle_degrees`）时，以当帧视图和投影矩阵求光柱与准星水平行的交点，在可见线段旁绘制标签。
   - 绘制半透明卡片、战备真实图标（来自 `summary.icon()`，缺失时回退 `icon_placeholder`）、金色名称、米数与抵达/打击中倒计时。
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

内置图标共 19 张，均为 32×32 PNG。10 张轨道图标共用行星网格，7 张飞鹰图标共用朝右下方的 Eagle-1 剪影。试验型地狱火使用 HD2 金色边框与蘑菇云，撕裂者使用 HD1 导弹剪影与本模组的珊瑚红边框。飞鹰凝固汽油弹、烟雾打击和 110 mm 火箭巢可直接在编辑器的图标选择器中选用。

`tools/generate_ui_assets.py` 保留精准打击和 380 mm 高爆弹幕两张原图，将其余 17 张图标的几何图形以 256×256 绘制并缩至 32×32。该脚本也生成 4 张方向箭头、信标球纹理、许可证数据卡和终端顶面。物品属性 `cbc_stratagems:beacon` 将腕板切换为 16×16 金属球，球面带有绯红色环带及发光核心。`cbc_stratagems:pulling` 仅在手中球体蓄力时为 1，`cbc_stratagems:pull` 在 20 tick 内从 0 线性增长到 1。环带在第 10、20 tick 逐级点亮。环带与核心使用独立的自发光纹理层，金属外壳随环境光照变化。飞行中的信标由专用方块风格模型渲染。双语提示显示同步战备名与蓄力操作，许可证同时展示指令和定义中的基础冷却。

### 4.4 音效事件（`ModSoundEvents`）

装有延迟碰炸引信的裂变弹首次接触时默认播放一次 `hellbomb_impact`（320 格），可由 `impact_sound` 覆盖。内置 `hellbomb` 使用设为 200 tick 的延迟惯性引信。两种引信均在爆炸波抵达时播放 `impact_fission`（640 格）。

55 个事件引用 128 个单声道 44.1 kHz Vorbis 文件。所有事件均有双语字幕，固定范围为 64–640 格。完整变体、范围和上游文件名见[音效映射表](resourcepacks/cbc_stratagems_hd2_audio_override/README.md)。

裂变和聚变主爆均由 SBW Hellbomb 的 blast、close、low、tail、echo 五层在浮点 PCM 中混合。裂变沿用第一组变体，旧裂变母带以 0.90 倍速、190 Hz 四阶低通和 −12 dB 相对峰值铺底，前 120 ms 淡入。聚变使用第 4/3/2/4/2 个变体，主声降至 0.84 倍速，五层分别延迟 0、0、140、680、1600 ms。旧聚变母带以 0.90 倍速、170 Hz 四阶低通和 −11 dB 相对峰值在 150 ms 内淡入。总线软饱和后分别导出 15.863 秒与 19.900 秒的单声道母带。

120 mm、380 mm 和 500 kg 各有三条纯 HD2 主爆录音。120 mm 使用 CBC 的 `he_shell` 和 512 格 HEAVY 曲线。集束子爆有六条三层变体，空爆主爆有三条六层变体。空爆弹来袭有四条录音，移除 800 ms 事件初延迟后从调用时刻起播，缺省偏移为 −32 tick。开火与来袭继续使用同一调度器。编辑器和战备 JSON 可通过独立的 `impact_heavy_synth`、`impact_super_heavy_silo`、`impact_airburst_legacy`、`impact_cluster_bomblet_legacy` 选取先前发布的母带。

有效输入按服务端确认的前缀长度播放第 1–8 步，完成时叠加就绪音，错误输入仅播失败音。自己的标记进入 00:03、00:02 时分别播放 `stratagem_inbound_3`、`stratagem_inbound_2`（音量 0.25、0.28）。00:01 复用第二声并升至 1.12 倍音高。从正值降到 00:00 时只播放一次 `stratagem_inbound_1`（音量 0.85，原音高）。双击的第二下约在 0.55 秒，与 10 tick 后的抵达标签相接。首次观察到已归零的标记时保持静音。事件 64 与移除同 tick 到达时也保留完整尾音。冷却末三秒的音量均为 0.22，就绪声为 0.55。所有关联标记提前撤销才用两 tick 淡出，切换世界时释放旧提示，保护超时为 120 tick。就绪声要求客户端已观察到有效冷却跨过结束时刻。追踪音跟随目标，按待发射序号启动一次，发射时停止；兼容事件 `railcannon_charge` 仍可手动选用。

信标投掷、落地和拒绝经 `ui_sound` 单发给呼叫者，音量依次为 0.8、1、0.8，音高均为 1。落地只播 `beacon_land`。投射物保留落地振动和标靶计分，跳过可触发方块音效的命中回调。打击开始使用动作栏，`strike_start` 事件继续供资源包使用。它们与本人的入场、冷却、就绪提示都使用 MASTER、相对位置和无衰减。轨道炮锁定音跟随目标实体。

`world_sound` 携带声音 ID、三维坐标、曲线枚举和音高。发射、来袭、接触、原生 CBC 的自定义爆炸音按曲线半径分发；战术与主爆沿既有特效包到达。世界音使用 BLOCKS 和绝对坐标。1.21.1 的 `SoundEngine` 独立调用 `Channel.setSelfPosition`、`setRelative(false)` 和 `disableAttenuation()`，后者将每个声源的 OpenAL 距离模型设为 AL_NONE。每 tick 按当前相机距离更新线性振幅，公式为 `near / (1 + (d/knee)^p)`，乘以半径最后 15% 的反向 smoothstep。主爆和等离子声按已知母带峰值预留振幅，多声叠加共享 0.88 峰值预算。

| 类别 | near | knee（格） | p | 半径（格） |
| --- | ---: | ---: | ---: | ---: |
| 发射 | 0.72 | 220 | 1.10 | 640 |
| 来袭 | 0.58 | 95 | 1.20 | 384 |
| 接触、引信 | 0.68 | 95 | 1.20 | 320 |
| 120 mm、380 mm、原生自定义爆炸 | 0.88 | 120 | 1.25 | 512 |
| 500 kg | 0.94 | 145 | 1.20 | 512 |
| 裂变、聚变 | 1.00 | 185 | 1.15 | 640 |
| 聚变等离子 | 0.50 | 140 | 1.20 | 448 |
| 轨道炮 | 0.92 | 135 | 1.20 | 448 |
| 空爆、集束开舱 | 0.85 | 115 | 1.25 | 384 |
| 子爆 | 0.72 | 90 | 1.25 | 320 |
| 扫射 | 0.62 | 85 | 1.25 | 288 |

发射声传播 80 格/tick，截断到整 tick，最长 2 tick。来袭提示立即播放。碰撞和常规爆炸以 17.15 格/tick 传播，核爆主声与激波到达同步。聚变等离子声沿同一波面提前 6 tick，最早在起爆时出现。提前或同步开火声至少领先来袭提示 6 tick，确保最远听众仍有 4 tick 的间隔。部署时已无提前空间的短 ETA 顺延来袭音。显式正开火偏移按配置执行，超出信标寿命的提示移交可存档队列。500 kg 延迟碰炸引信激活后，接触与引信声相隔 6 tick。

轨道炮开火引用轨道精准打击音档，电磁冲击独立注册。集束开舱的四个变体突出燃烧地雷的中高频。六个子爆保留反步兵地雷的完整衰减并叠加燃烧地雷瞬态。三个空爆将重炮与破片爆炸的峰值对齐，轨道弹结合重型主爆与空降舱接触声。

个人音频由 `tools/build_audio_override_pack.py` 递归匹配 55 个事件名，或读取事件名到相对文件名的 JSON 映射。FFmpeg 先混为 44.1 kHz 单声道，再以 libvorbis 质量 5 编码并解码复测 −1.5 dBFS 峰值。默认将缺失槽位的原声原样打包；`--only-provided` 仅写入已提供的事件定义与音频，其余事件继承资源包栈。转换全部成功后才替换输出 ZIP。

### 4.5 500kg 火云与核爆冲击波

500kg 的柱高基准为 68 格。第 0 tick 柱体已达本次云高的 63%，第 16 tick 达约 98%。火芯贯穿烟柱，云冠中心有明火，外围的暗烟从下方受光。起爆包在前 4 tick 到达时，客户端立即从当前画质的共享新生与存活预算中取样，使火云与暖色闪光在同一帧出现。贴地尘裙从本次尘环半径的 14% 开始外推。约第 12–55 tick，明火逐渐转为炭灰色卷云，柱根收细上提。后续消散沿用像素翻页纹理和体积密度着色。[游戏内 500kg 演示参考](https://helldivers.wiki.gg/wiki/Special:Redirect/file/Eagle_500kg_Bomb_Preview_Video.mp4)

两端共享的 `StrikeWaveMath.shockRadius` 同时驱动半球外观、贴地凝结和抵达判定。裂变从 2.00 马赫、聚变从 2.35 马赫起步，分别在约 145、200 格（每次可浮动 8%）减速到每 tick 17.15 格。可见波面消散后，声波继续传播。裂变与聚变的强破坏区名义半径分别为 95、119 格。岩层切深在强区球面边缘归零。松土剥蚀延伸至强区与断木半径之间距离的 32%，裂变与聚变的名义上限分别为 111.45、143.15 格。默认威力下，强区边缘的松土切深分别为 2.2、2.6 格。向外，8 格与 2.8 格尺度的噪声叠加逐列扰动，形成深浅相间的土坑和残存草皮，越靠近松土上限，浅坑越稀疏。弱区前 60% 内，石砖、木板和原木沿球面距离依次得以保留。八格连续噪声与距原地表的高度共同决定树干断点。裂变约 146–180 格、聚变约 195–245 格形成秃树林，马赫波清除暴露的叶冠、草木和玻璃。四档预设均按开挖前的离地距离平滑调整火球下沿与云高。380mm 和 500kg 地爆各采样 0–3 条抛散轨迹，离地后按接地权重减少。裂变与聚变地爆仅保留蘑菇云上升时的二级抛射。裂变的 5–7 条轨迹在第 16–56 tick 分批从火球核心升起，聚变的 6–9 条在第 18–70 tick 升起。另有等份的回落土块（两类数量最多相差一条），在第 14–29 tick 从地面升起。沿方位角交错排列的回落轨迹按滞空时间分层，裂变为 168–258 tick、聚变为 210–318 tick，再乘以单次演出的时长比例。土块在下降段接触采样地形时结束，未加载处沿用起爆接地高度。第 0–13 tick 两类轨迹均未启动。两档均沿用按接地权重缩减的轨迹池，权重 ≤ 0.05 时轨迹数为零。轨迹各自生成淡色烟尘和余烬。独立的火星层在云龄超过发射时长的 24% 后才产生云冠火雨。核爆尘裙和吸入柱随持续波抵达地面逐渐生成，贴地凝结采用马赫波的三维交线。火雨随下落位置采样当前地形。真实核爆按玩家眼部位置判定，客户端依据起爆 gameTime 推进，迟到时补算波面首次抵达的 tick。纯演出预览继续采样相机。爆音、震屏与视场脉冲共用该 tick。

`impact_shockwave` 以相机射线求球面交点，在像素格内偏移场景采样，按四档覆盖率绘制凝结边缘。Fancy 在爆炸可见期间将原版云绘入独立颜色和深度目标，烟团与光晕使用云层覆盖率以及绘云前的世界深度。Fabulous 在透明合成后将主颜色与世界深度配对，并采样原版云层目标。Iris 启用光影包时在世界颜色合成后的 AFTER_LEVEL 绘制烟团、光晕和无折射的波沿，跳过私有云层合成、附件替换与深度复制；阴影阶段跳过这组特效。烟团与星芒先于折射绘制。着色器对目标像素和偏移采样位置都检查前景遮挡。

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
- `gameplay.creativeAllUnlocked` 与 `gameplay.creativeNoCooldown` 分别控制创造玩家使用全部活动战备和免冷却，两项默认开启。服务端以 `instabuild` 判断，切换模式事件使用即将生效的游戏模式。临时权限只影响查询和新冷却写入，切回生存立即恢复持久解锁与尚未到期的截止时间。许可证、解锁命令与重置冷却仍操作玩家附件。
- 服务器在模式切换和配置重载时重新发送有效标记。客户端每次收到玩家数据或活动定义时重新生成按 ID 排序的可用列表，创造全解锁随自定义战备启停即时变化。免冷却期间客户端冷却表为空。
- 服务端 `debug.noCooldown` 默认关闭。开启后已记录的截止时间按就绪处理，期间跳过新冷却。关闭后，仍在有效期内的旧冷却恢复。命令切换与配置重载都会向在线玩家同步，登录时也同步当前开关。
- 权限等级 2 的管理员可用 `/cbcstratagems unlock <targets> <stratagem|all>` 解锁生效战备，`resetcooldown <targets>` 清空所选玩家的冷却，`debug nocooldown <true|false>` 保存全服无冷却开关。
- 创造栏按命名空间、路径顺序展示每个生效战备的绑定许可证。客户端从服务端同步的目录构建列表，目录增删后重新生成创造栏与搜索索引。
- *已知遗留*：战备被删除或改名后，旧存档玩家数据中可能残留孤儿 ID（仅占极少空间，不影响运行，后续可在同步/加载时按需清理或保留以便数据恢复）。

### 5.3 战略配备终端与编排编辑器

- **入口方块**：`StratagemTerminalBlock`（`stratagem_terminal`）为 2 格水平多方块（`FACING` + `BedPart`），任意一格右键均由服务端下发 `ClientboundOpenStratagemTerminalPacket`。
- **权限控制**：服务端配置 `ModConfigs.CREATIVE_PLAYERS_ONLY_CAN_CUSTOMIZE`（默认 `true`），决定是否仅创造模式玩家允许修改自定义战备。
- **终端屏（`StratagemTerminalScreen`）**：左侧为内置/自定义战备目录（标注禁用态），右侧展示基于 `StratagemFireSchedule` 的火力计划详情预览及管理操作（创建、编辑、复制为自定义、禁用/启用、删除）。复制操作自动分配不冲突的 `custom/` ID 且默认设为禁用，防止立刻触发指令冲突。
- **导出与导入**：终端可导出选中项并复制 JSON，或按 ID 导出全部自定义战备。客户端目录为 `<gameDir>/cbc_stratagems/exports/`。例如 `custom/orbital/test` 写入 `orbital/test.json`，可直接放入数据包 `data/cbc_stratagems/cbc_stratagems/stratagems/orbital/test.json`，得到内置 ID `cbc_stratagems:orbital/test`。名称组件与齐射字段均由原定义 Codec 读写。
- **导入屏（`StratagemImportScreen`）**：从文件或剪贴板读取最多 256 KiB 的 UTF-8 JSON，预览后可编辑目标 ID、选择覆盖或禁用，也可进入编辑器继续修改。批量导入按相对文件名排序，服务端按顺序校验并保存成功项，每批成功后统一重载一次。内置 ID 受保护；活动战备间拒绝指令前缀冲突，禁用草稿可保留相同指令，重新启用时复查。
- **编辑器屏（`StratagemEditorScreen`）**：基于 `StratagemScreen` 基类，按四区组织：
  1. **基础信息区**：可编辑 `custom/` ID（新建时客户端预检合法性与冲突、服务端冲突直接报错）、显示名称、自定义图标路径与实时预览，或从当前资源包的 `textures/icon/**/*.png` 搜索带缩略图的图标、WASD 指令录入板（实时前缀冲突高亮）、冷却/倒计时、启用开关。
  2. **炮弹与组件区**：炮弹（`CbcProjectileCatalog`）、引信（`FuzeItem`）、曳光（CBC 曳光弹头）、流体（有效源流体）均采用带筛选框的模态下拉列表（物品带图标），引信计时/引爆距离与流体量采用纯数字输入。首次选择 Create 药水流体时预选中毒药水（`minecraft:poison`），空装量取 1,000 mB 与当前容量的较小值。药水可按本地化名称或 ID 搜索，瓶型可循环选择。切换为其他流体或“无”会清除两项药水设置。终端在流体行下显示药水与瓶型。
  3. **时间轴区**：可视化齐射时间线，拖动齐射 marker 调整 `start_ticks`，编辑发数/间隔/重复/重复间隔，淡色预览重复轮次。间隔以 0.25 tick 步进，也接受直接输入小数。可滚动的发射区提供弹道覆盖、发射点锁定和开火音效。数值可步进或直接输入，清空并确认可恢复弹种默认值。音效列表置顶三种战备音效和四种 CBC 开火声，支持筛选注册音效、输入资源包 ID 和试听。
  4. **落点坐标系区**：切换 4 种 targeting 类型并在 2D 坐标系中直接拖动对应几何（散布圆/矢量起终点/锁定半径），相对投掷朝向可单独切换，启用时画布显示“前方 ↑”。矢量路径上的圆点标出选中齐射各轮的计划落点。输入路径速度时即时预览，Esc 恢复原值；步进按钮每次调整 1 格/秒。固定弹道区另有独立朝向开关。
- **精确数值输入**：点击步进按钮之间的数值，直接输入原始 tick 数或坐标。Enter 或小键盘回车提交，Esc 撤销本次输入。鼠标切换控件、滚动参数栏或保存时先提交当前数值。所有步进与输入共用字段范围；数量上限取自弹药物品，固定方位角按 360° 取模。矢量起终点的四个有符号坐标与画布双向同步，自动弹道可编辑方位和半径采样数。
- **保存与放弃保护**：客户端预检 + 服务端复验（含启用项的前缀冲突拒绝，避免“保存成功但被静默禁用”），具体错误由 `ClientboundStratagemSaveResultPacket` 逐条回显；存在未保存修改时 ESC/返回弹出放弃确认。

导入导出验收已通过 59 项离线 JUnit 与 7 项定向 GameTest，独立离线 clean 构建通过全部 115 项 GameTest。真实服务端验证了同一份导出文件按内置或自定义 ID 加载、草稿启用冲突与混合批次的逐项结果。产物与客户端手验项目见[会话交接](docs/session-handoff.md)。

---

## 6. 网络协议（`ModPackets`，Protocol Version `29`）

军绿的 `cbc_stratagems:he_shell_120mm` 继承 CBC 的 HE 方块和弹体。方块使用 CBC 原弹的属性，放置、装填和飞行共用 CBC 的几何，引信沿用 CBC 的头部或底部挂点。弹药属性以独立 ID 加载，随附 JSON 与 CBC 5.11.6 的 HE 完全相同。

该弹继承 CBC 的服务端 `ShellExplosion`。发往每位玩家的 `he_120mm_explosion` 包沿用 CBC 的爆炸编解码器，保留受影响方块、双威力与玩家击退。客户端按 CBC 的 `ShellExplosion` 生成爆风与烟云，仅将该波的音量设为零。服务端在引信起爆时另发一次 HEAVY 世界音，优先使用战备的 `explosion_sound`，默认使用 `cbc_stratagems:impact_120mm`。普通 CBC 炮和战备共用此路径。内置 120mm 弹幕使用 `cbc_stratagems:he_shell_120mm`。

当前协议为 **29**。玩家数据包依次编码持久解锁列表、冷却截止时间列表、有效无冷却标记和有效全解锁标记。发射参数的四个声音 ID 后依次传输有符号开火偏移（VarInt）和可选来袭偏移（存在位与 VarInt）。AUTO_LOCK 在倒计时按下一发的轨迹解析发射点。目标尚未出现时使用信标中心，获得目标后跟随实体中心瞄准。信标以一个含三个 double 的实体同步字段传递实际发射坐标。NBT 保存齐射或整轮锁定基点、待发射序号和该发采样后的散布位置。激光、HUD 和剔除使用相同端点。AUTO_LOCK 直接瞄准该点，开火时的角散布为零。轨道炮横向偏移 42 格、高 256 格、散布为零。弹体保存实际发射点，实弹命中后的光迹连接该点与命中位置。

`tactical_impact` 传递效果类型、爆心、最多 64 个世界坐标以及预览延迟。集束开舱传递子弹药落点。空爆依次写入两个 64 位掩码。第一个标记已确认的地形或实体接触，第二个标记其中实际受伤的实体。客户端按后者为实体命中预留可见残影。可选音效 ID 位于掩码之后。扫射命中使用新增的末尾枚举值 `STRAFE`，点列表为空。客户端与服务端均须使用协议 29。

空爆的视觉接触以效果激活为第 0 tick。爆心与命中点高差 ≤24 格时当 tick 命中，其余按三维距离除以 90 格/tick，以端点索引和激活时刻为种子在相邻整数间取整，最多 3 tick。56 格空爆的地面接触用时 0–1 tick，160 格约 1–2 tick。客户端从确认接触中无放回抽取 4–10 条投射线。粒子档位可降低数量，命中充足时至少保留 4 条，命中不足时只取真实接触。每条候选射线从距爆心 0.35–0.90 格的随机起点直达选定的地形或实体接触点。客户端先均匀抽取全长的 8%–42% 作为段长，再从能容纳这段长度的范围内均匀抽取起点。每条射线只绘制这一段共线的纯白细线，无光晕或侧线。按同次空爆各段可见部分的实际三维长度，将半宽线性映射至 0.014–0.052 格。等长时取上限。各段在第 0 tick 同时出现，前 0.50 tick 保持亮度，随后淡出，最短段在 1.1 tick、最长段在 2.1 tick 消失。

空爆中心立即产生一个原版爆炸粒子，周围另有 6–9 个。中心的 3–4 团火核和 4–5 团浅烟外，20–28 团银白色亮云沿近水平圆环以 0.70–1.50 格/tick 扩散，速度每 tick 乘 0.85–0.88。环烟在 1.5 tick 内显现，透明度 0.26–0.42，寿命 20–32 tick。各组按粒子档位缩减。

空爆从已选射线中标记 2–4 个优先接触点（不足两个则全部标记），有实体命中时优先保留一个。接地时客户端先处理这些接触点，再按粒子档位抽取其他确认接触。优先接触点保留半径 1.1 格、时长 1.35 tick 的小闪光。索引为 5 的倍数的接触保留一团淡雾。镜头冲击由最先抵达的接触触发，在 60 格内按距离线性衰减，并按 4 tick 的时间常数衰减。

集束开舱沿随机方向簇向下释放 3–5 条 1.5–4.5 格直线。子弹药在服务端打乱的第 1–5 tick 引爆，每枚向上释放 2–5 条 1.4–7.5 格直线。子爆从贴地爆口错开 0.15–0.38 格，按地形裁切后的实际长度设置白芯（标称 0.055–0.36 格）和光晕（0.16–1.05 格），短于标称下限的裁切段继续变细。全粒子档约三分之一子爆带一枚原版爆炸粒子。轨道炮保留连接发射点的红白光束。

客户端通过 `compat/cbc/CbcImpactSparks` 创建 CBC 原生火花。CBC 按相邻两次位置绘制破片，因此在客户端世界 tick 结束、粒子队列转入渲染前先执行一次原生运动。每个接触点单独抽取方位角、离竖直方向的倾角、初速、数量与奶白色基色（R=1、G=0.96–1、B=0.89–0.98）。每枚火花在该点的主轴周围发射。锥半径与轴向长度之比为 0.16–0.38，每枚有 1/18 概率放宽至 1.4 倍。单枚初速取该点初速的 0.74–1.24 倍，竖直分量至少为 0.08 格/tick。G、B 的单枚扰动不超过 0.015。每 tick 的三档出生预算分别为 768、384、192 枚，单点数量也随粒子档位折减。集束子爆按 5 + ⌊38u³⌋ 取整（u 在 [0, 1) 均匀抽取），使小束较常见，密集束仍可达到 42 枚。

| 接触类型 | 单点数量（全粒子档） | 初速（格/tick） | 离竖直方向的倾角 |
|---|---:|---:|---:|
| 空爆优先接触点 | 18–40 | 1.6–3.2 | 4°–60° |
| 其他空爆接触，强（18%） | 16–36 | 1.5–3.1 | 4°–60° |
| 中（42%） | 5–15 | 0.85–1.95 | 4°–60° |
| 弱（22%） | 2–5 | 0.45–1.10 | 4°–60° |
| 静默（18%） | 0 | — | — |
| 集束子弹药 | 5–42 | 0.75–3.2 | 6°–58° |
| 轨道炮 | 30–46 | 1.9–3.2 | 4°–22° |

协议 20 在 `FluidSpec` 的装量后依次传输可选药水 ID 和可选瓶型字符串。客户端和服务器须同时升级。

协议 19 增加双向导入请求与回执。刷新包先更新导入屏的终端目录缓存，全部成功后选中首个导入项并返回终端。部分失败时保留文件名、目标 ID 及诊断。

协议 18 在发射参数末尾依次追加三个可选 float、发射点锁定枚举和可选音效 ID。实体独立同步并保存弹道覆盖，读档保留穿透后剩余质量。当时的六种内置战备均使用 `strike`。旧 JSON 缺省时逐发求发射点、使用弹种属性且无开火音效。

协议 17 将发射间隔编码为 double，随齐射传输四项发射设置。服务端在生成前设置实体同步标志并保存到 NBT，保存校验错误按可翻译组件传输。

协议 16 将起爆包末尾的接地标记改为开挖前的离地距离（float，单位为格）。正无穷表示采样范围内无支撑面，NaN 供预览在创建时采样一次本地地形。协议 15 将玩家眼位进入马赫波的服务端 tick 单播给本人，计时先于击退生效。协议 14 在起爆包末尾追加 groundAtIgnition（boolean），记录服务端开挖前的接地状态，供迟到的客户端重放。协议 13 在起爆包末尾新增 blastId（long），并按跟踪区块同步已提交表面的修订。协议 12 引入服务端起爆 tick、共享随机种子与半径倍率。协议 11 在落点的 `StreamCodec` 末尾追加 `path_speed`（double）。客户端与服务端须使用同一协议版本。全链路使用 NeoForge `PayloadRegistrar` 与 typed `StreamCodec`（无 JSON 字符串透传通道）：

| 方向 | Payload | 职责 |
| --- | --- | --- |
| S → C | `ClientboundStratagemUiSoundPacket` | 发送给触发者的音效 ID 和音量 |
| S → C | `ClientboundStratagemWorldSoundPacket` | 按半径发送声音 ID、绝对坐标、距离曲线枚举和音高 |
| S → C | `ClientboundStratagemDefinitionsPacket` | 登录、`/reload`、自定义变更后同步目录条目（含来源、禁用状态与完整火力计划），刷新已打开的终端。HUD 只取活动条目 |
| S → C | `ClientboundPlayerStratagemDataPacket` | 同步玩家已解锁战备集合、冷却结束时间戳及对该玩家生效的无冷却、全解锁标记 |
| S → C | `ClientboundStratagemInputStatePacket` | 同步输入状态（`INACTIVE`/`ACTIVE`/`COMPLETE`/`FAILED`）、当前输入序列、反馈类型与提示文本 |
| S → C | `ClientboundOpenStratagemTerminalPacket` | 打开或刷新终端界面，携带全量目录（含禁用项）与 `canCustomize` 权限标记 |
| S → C | `ClientboundStratagemSaveResultPacket` | 回显自定义战备保存结果、新 ID 或逐条校验错误 |
| S → C | `ClientboundStratagemImpactFxPacket` | 坐标、强度、预设、起爆 gameTime、变化种子、半径倍率、blastId 与开挖前离地距离。纯预览使用 tick −1、倍率 1、ID 0 |
| S → C | `TacticalImpactPacket` | 集束投放、单枚子爆、空爆和轨道击的世界坐标及表现时序 |
| S → C | `CbcBlockImpactPacket` | 为自选方块命中特效携带 CBC 原始命中包及粒子模式，炮弹移除后仍可播放 |
| S → C | `BlastArrivalPacket` | 爆炸 ID 与相对起爆时刻的穿越 tick。旁观者同样收到本人的穿越时刻 |
| S → C | `BlastSurfacePacket` | 爆炸 ID、区块坐标、修订号、提交 tick、最多 32 个接触点。点含局部 X/Z、真实表面 Y、法向、流体标记及进度 |
| C → S | `ServerboundStratagemInputControlPacket` | 请求开启或取消呼叫输入会话 |
| C → S | `ServerboundStratagemInputPacket` | 上报单次方向键上升沿与递增 `sequence` |
| C → S | `ServerboundStratagemTerminalActionPacket` | 请求执行终端管理动作（复制、禁用/启用、删除） |
| S → C | `ClientboundStratagemImportResultPacket` | 成功数、失败数、成功 ID 与逐项错误 |
| C → S | `ServerboundImportCustomStratagemsPacket` | 每包最多 64 项，每项包含定义摘要、禁用及覆盖标记。服务端复查自定义权限 |
| C → S | `ServerboundSaveCustomStratagemPacket` | 提交完整 `StratagemDefinition`、禁用标记与覆盖标记 |

---

## 7. 已知设计缺口与后续演进方向

以下议题不阻塞当前 0.1.0 核心闭环，已按最新确定的 **v0.2.0 初版可玩（内容展示优先）** 与 **v0.3+ 后续规划** 写入 [`docs/implementation-plan.md`](docs/implementation-plan.md)：

1. **v0.2.0 近期演进（内容展示优先）**：
   - **内置 13 战备库与可选爆炸依赖联动**：基于纯 CBC 弹药交付 13 个零前缀冲突 HD2 战备，并增加条件加载机制对接 `Warium CE` + `CBC: Warium Projectiles`（可选软联动，解锁毒气/燃烧/集束/超重型 500kg 等高规格爆炸演出）。
2. **v0.3+ 中期演进（暂缓）**：
   - **生存模式闭环与飞鹰机库**：Create/CBC 合成配方、生存许可证解锁路径，以及飞鹰共享弹药次数与重新武装指令。
   - **火力与弹道深化**：多落点阻隔校验、结合重力/初速的抛物线弹道估算、发射失败冷却退还与孤儿战备数据策略。
   - **自定义生态增强**：更细粒度的服务端权限（OP 等级 / 权限节点）、更多附属炮弹组件覆盖。

### 区块防爆事件

四档自定义打击在调度前检查 NeoForge 爆炸 Start 取消结果。每次打击独立缓存 Detonate 对目标区块代表点的过滤结果，普通方块写入、区段批写和跨界通知共用该判定。缓存只覆盖按区块保护的方块编辑。实现与发布包实测见 [C 组兼容性记录](research/content-mod-compatibility.md)。
