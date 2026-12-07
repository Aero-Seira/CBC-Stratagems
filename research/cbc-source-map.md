# CBC 源码调研记录

## 调研环境

- CBC 来源：本地克隆 `.external/CreateBigCannons`，上游 `https://github.com/Cannoneers-of-Create/CreateBigCannons`。
- 分支/tag/提交：`v5.11.6+mc.1.21.1`，提交 `8ed710affc72932f3e798ed05f8084bc796708c4`。
- 版本参数：`.external/CreateBigCannons/gradle.properties` 声明 Minecraft `1.21.1`、NeoForge `21.1.225`、Create `6.0.10-280`、RPL `2.1.2`。
- 调研日期：2026-06-19。
- 原版/NeoForge 映射源码：`/Users/aeroseira/.gradle/caches/neoformruntime/intermediate_results/sourcesWithNeoForge_e807be61268e78e8e0cd6595848023661857cb19_output.zip`。

## 阶段结论

- 火力核心不复杂：CBC 已有从炮弹 `ItemStack`/`ProjectileBlock` 创建 `AbstractBigCannonProjectile` 的路径，炮管最终发射动作也是 `setPos`、`setChargePower`、`shoot`、`addFreshEntity`：`MountedBigCannonContraption.java:455-464`。
- 兼容附属炮弹的简单入口是保留“炮弹物品栈”作为配置数据，让 CBC 的 `ProjectileBlock#getProjectile(level, stack)` 负责迁移 tracer/fuze/fluid 等状态：`ProjectileBlock.java:106-116`、`FuzedProjectileBlock.java:63-67`、`FluidShellBlock.java:81-88`。
- 需要本模组自写的主要是呼叫装置输入、信标投掷实体、落点光柱/倒计时渲染和战备数据格式；CBC 未找到这些现成能力，相关结论见第 3、4、6 节。

## 1. 炮弹生成与发射链路

### 炮弹实体基类

- CBC 炮弹总基类是 `AbstractCannonProjectile`，继承 `net.minecraft.world.entity.projectile.Projectile`，并实现 `IEntityWithComplexSpawn`；构造函数从弹药属性读取实体伤害和炮弹质量：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/munitions/AbstractCannonProjectile.java:61-83`。
- 核心 tick 不走简单 vanilla throwable 逻辑，而是在 `tick()` 中处理移动、阻力/重力、碰撞、入地、chunkload 等：`AbstractCannonProjectile.java:97-184`。
- 弹道力由 `getForces()` 组合阻力和重力：`AbstractCannonProjectile.java:188-190`。重力/阻力读取弹药属性、维度倍率和流体阻力：`AbstractCannonProjectile.java:607-628`。
- 连续碰撞、穿透、反弹、停止、实体命中和爆炸队列都在 `clipAndDamage()` 中处理：`AbstractCannonProjectile.java:218-345`。
- 大炮炮弹基类是 `AbstractBigCannonProjectile`，增加曳光、炮弹模型朝向、方块穿透/反弹判定、装药附加参数：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/munitions/big_cannon/AbstractBigCannonProjectile.java:47-112`、`:127-156`、`:155-244`、`:251-256`。
- 带引信的大炮炮弹基类是 `FuzedBigCannonProjectile`，保存 `ItemStack fuze` 和 `explosionCountdown`，在 tick、clip、impact 时调用 `FuzeItem` 钩子：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/munitions/big_cannon/FuzedBigCannonProjectile.java:19-39`、`:41-64`。
- 自动炮弹是另一套子类 `AbstractAutocannonProjectile extends AbstractCannonProjectile`，带寿命、位移和独立 trail 逻辑：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/munitions/autocannon/AbstractAutocannonProjectile.java:39-105`。第一版空袭炮火更适合先以 big cannon projectile 为主。

### 投射物渲染剔除（NeoForge 21.1.225）

构建使用的映射源码中，`net/minecraft/world/entity/Entity.java:1681–1700` 按相机距离平方调用实体距离判定，默认半径取包围盒平均边长 × 64 × 视距倍率；同文件第 3030–3032 行返回碰撞盒作为默认剔除盒。`net/minecraft/client/renderer/entity/EntityRenderer.java:52–62` 在默认渲染路径依次执行实体距离和视锥判定。对照上述 CBC 基类源码位置，并以 `javap` 检查实际 5.11.6 JAR，炮弹总基类、大炮弹与机炮弹基类、流体弹和 HE 弹均未声明这两个剔除方法。本模组在总基类混入覆写后，运行时实例通过同一虚方法分派取得新范围。

### 炮弹实体实例化

- Big cannon 炮弹方块抽象类是 `ProjectileBlock`。它提供三种 `getProjectile` 重载：从装填结构块列表、从 `ItemStack`、从世界方块位置创建关联实体，默认均调用 `getAssociatedEntityType().create(level)`：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/munitions/big_cannon/ProjectileBlock.java:106-116`。
- `ProjectileBlock#getAssociatedEntityType()` 是炮弹方块到实体类型的抽象绑定点：`ProjectileBlock.java:155`。示例：`SolidShotBlock#getAssociatedEntityType()` 返回 `CBCEntityTypes.SHOT`：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/munitions/big_cannon/solid_shot/SolidShotBlock.java:25-28`；`HEShellBlock#getAssociatedEntityType()` 返回 `CBCEntityTypes.HE_SHELL`：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/munitions/big_cannon/he_shell/HEShellBlock.java:30-33`。
- 惰性炮弹 `InertProjectileBlock` 在 `getProjectile` 中把 tracer 从结构块、物品或方块实体拷贝到炮弹实体：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/munitions/big_cannon/InertProjectileBlock.java:30-49`。
- 带引信炮弹 `FuzedProjectileBlock` 在 `getProjectile` 中设置 tracer 和 fuze：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/munitions/big_cannon/FuzedProjectileBlock.java:49-75`。
- 流体炮弹 `FluidShellBlock#getProjectile(Level, ItemStack)` 还从 `CBCDataComponents.FLUID_CONTENT` 读取流体内容：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/munitions/big_cannon/fluid_shell/FluidShellBlock.java:81-88`。

### 机炮弹的物品入口与引信

对 Gradle 编译依赖 `com.rbasamoyai:createbigcannons:5.11.6+mc.1.21.1`（JAR SHA-1 `b209fe9879b27e74b742db9127a1b88d49323abe`）使用 `javap -c -l -p` 检查工厂、调用栈和行号。以下相对路径均位于 CBC 的 `src/main/java/rbasamoyai/createbigcannons/`。

- `munitions/autocannon/ap_round/APAutocannonRoundItem.java:22` 与 `munitions/autocannon/flak/FlakAutocannonRoundItem.java:35-41` 的散装弹头继承 `AutocannonRoundItem`。后者从弹头的 `FUZE` 取出引信栈并写入实体。`munitions/autocannon/bullet/MachineGunRoundItem.java:35-52` 实现独立接口 `AutocannonAmmoItem`，曳光状态来自布尔组件 `AUTOCANNON_TRACER`。
- `munitions/autocannon/AutocannonCartridgeItem.java:58-89` 从弹药筒的 `PROJECTILE` 组件取出弹头，将实体查询与构造委托给弹头。空筒查询返回空值。`writeProjectile(round, cartridge)` 的第一个参数是弹头。
- `cannon_control/contraption/MountedAutocannonContraption.java:358-373` 在工厂返回实体后设置曳光和材质决定的寿命，再调用 `shoot` 与 `addFreshEntity`。`index/CBCAutocannonMaterials.java:44-59` 声明钢制机炮的默认寿命为 60 tick。战备发射读取生效中的材质属性。
- `munitions/autocannon/flak/FlakAutocannonProjectile.java:35-46,71-79` 由引信触发原生 `FlakExplosion` 和 `FLAK_BURST`。`munitions/autocannon/flak/FlakExplosion.java` 直接继承 `CustomExplosion.Impl`。大炮弹主爆桥接的事件类型为 `ShellExplosion`。

### CBC 炮管发射路径

- Mounted big cannon 的开火入口是 `MountedBigCannonContraption#fireShot(ServerLevel, PitchOrientedContraptionEntity)`：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/cannon_control/contraption/MountedBigCannonContraption.java:266-270`。
- 开火时 CBC 扫描已装填的炮管方块、推进药和炮弹结构，收集 `projectileBlocks`、累计 `chargesUsed`、`spread`、膛压/后坐等：`MountedBigCannonContraption.java:292-389`。
- 当炮弹结构完整时，CBC 通过 `ProjectileBlock#getProjectile(level, projectileBlocks)` 创建炮弹实体，并把炮弹自带的 `addedChargePower()` 加进装药：`MountedBigCannonContraption.java:367-373`；尾部补齐多方块炮弹时还有同样路径：`MountedBigCannonContraption.java:390-428`。
- CBC 计算炮口生成点和方向：`MountedBigCannonContraption.java:434-437`。
- 实际发射动作是 `projectile.setPos(spawnPos)`、`projectile.setChargePower(chargesUsed)`、`projectile.shoot(vec.x, vec.y, vec.z, chargesUsed, spread)`、`level.addFreshEntity(projectile)`：`MountedBigCannonContraption.java:455-464`。
- CBC 炮管路径没有在这里调用 `setOwner`；它给炮架/载具短时间加入不可命中列表：`MountedBigCannonContraption.java:459-462`。不可命中列表由 `AbstractCannonProjectile#addUntouchableEntity` 管理：`AbstractCannonProjectile.java:641-650`。
- Drop mortar 路径也用同样的 `setPos`、`setChargePower`、`shoot`、`addFreshEntity` 模式：`MountedBigCannonContraption.java:685-704`。

### 参数与散布

- 最小发射参数：炮弹来源 `ItemStack` 或 `ProjectileBlock`、世界 `Level`、生成坐标、发射方向、power/charge、spread。tracer、fuze、fluid 等弹药状态应留在 `ItemStack` 组件里，由 `ProjectileBlock#getProjectile(level, stack)` 迁移到实体。
- `AbstractCannonProjectile#setChargePower(float)` 在总基类中是空实现：`AbstractCannonProjectile.java:630`。Big cannon 子类通过 `AbstractBigCannonProjectile` 暴露 `addedChargePower()`、`minimumChargePower()`、`canSquib()`、`addedRecoil()`：`AbstractBigCannonProjectile.java:251-256`。
- 散布累计发生在 `MountedBigCannonContraption.PropellantContext#addPropellant`，读取推进药 power/recoil/stress/spread：`MountedBigCannonContraption.java:722-740`。炮管材料还能按炮管行程降低 spread：`MountedBigCannonContraption.java:279`、`:313-315`、`:364-365`。
- 未找到 CBC 提供“在任意位置生成并发射 CBC 炮弹”的单独公开 API。基于 CBC 自身发射代码，后续可封装一个很薄的适配器：`ProjectileBlock#getProjectile(level, itemStack)` -> `setPos` -> `setChargePower` -> `shoot` -> `addFreshEntity`。这是从现有代码路径归纳出的可行入口，不是 CBC 现成 API。

## 2. 炮弹类型与数据模型

### 注册类型

- CBC big cannon 实体注册在 `CBCEntityTypes`：`SHOT`、`HE_SHELL`、`SHRAPNEL_SHELL`、`BAG_OF_GRAPESHOT`、`AP_SHOT`、`TRAFFIC_CONE`、`AP_SHELL`、`FLUID_SHELL`、`SMOKE_SHELL`、`MORTAR_STONE`：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/index/CBCEntityTypes.java:66-75`。
- Drop mortar shell 单独注册并接入 munition properties handler：`CBCEntityTypes.java:77-83`。
- 爆裂/子弹片实体包括 `SHRAPNEL_BURST`、`FLAK_BURST`、`GRAPESHOT_BURST`、`FLUID_BLOB_BURST`：`CBCEntityTypes.java:85-111`。
- Autocannon projectile 包括 `AP_AUTOCANNON`、`FLAK_AUTOCANNON`、`MACHINE_GUN_BULLET`：`CBCEntityTypes.java:137-139`。
- Big cannon projectile helper `cannonProjectile` 注册渲染器、RPL 精确运动 tag，并调用 `MunitionPropertiesHandler.registerProjectileHandler(type, handler)`：`CBCEntityTypes.java:152-173`。
- 自带 big cannon 炮弹方块/物品注册在 `CBCBlocks`，并标记 `CBCTags.CBCItemTags.BIG_CANNON_PROJECTILES`：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/index/CBCBlocks.java:1011-1151`。tag 本身定义在 `.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/CBCTags.java:177-182`。
- 基础炮弹物品 `ProjectileBlockItem` 读取 tracer 组件用于 tooltip：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/munitions/big_cannon/ProjectileBlockItem.java:13-26`；`FuzedProjectileBlockItem` 读取 fuze 组件用于 tooltip：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/munitions/FuzedProjectileBlockItem.java:19-43`。

### JSON / DataPack 属性

- 弹药属性 handler 注册在 `CBCMunitionPropertiesHandlers`，big cannon inert/common shell/shrapnel/grapeshot/fluid/smoke/mortar/drop mortar、autocannon 和 burst 都有独立 handler：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/index/CBCMunitionPropertiesHandlers.java:17-34`。
- `MunitionPropertiesHandler.ReloadListenerProjectiles` 从 datapack 路径 `munition_properties/projectiles` 读取 JSON，按 JSON 的 resource location 匹配 `EntityType`，再调用对应 handler：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/munitions/config/MunitionPropertiesHandler.java:31-66`。
- projectile/block propellant/item propellant handler 注册方法分别是 `registerProjectileHandler`、`registerBlockPropellantHandler`、`registerItemPropellantHandler`：`MunitionPropertiesHandler.java:135-151`。
- 属性同步到客户端通过 `writeBuf/readBuf/syncTo/syncToAll`：`MunitionPropertiesHandler.java:153-188`；reload listener 注册在 `CBCCommonEvents#onAddReloadListeners`：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/CBCCommonEvents.java:250-256`；datapack reload/player sync 时会同步 munition properties：`CBCCommonEvents.java:220-247`。
- 通用属性存储容器是 `PropertiesTypeHandler`，内部按 type 保存 properties，支持 JSON load、network load/write、`getPropertiesOf(type)`：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/munitions/config/PropertiesTypeHandler.java:17-54`。

### 属性字段

- 弹道属性 `BallisticPropertiesComponent` 包含 `gravity`、`drag`、`quadratic_drag`、`durability_mass`、`penetration`、`toughness`、`deflection`：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/munitions/config/components/BallisticPropertiesComponent.java:12-25`。
- 实体伤害属性 `EntityDamagePropertiesComponent` 包含 `entity_damage`、无敌/护甲忽略、击退等：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/munitions/config/components/EntityDamagePropertiesComponent.java:11-22`。
- 爆炸属性 `ExplosionPropertiesComponent` 支持统一 `explosive_power` 或拆分 `block_damaging_explosive_power` / `entity_damaging_explosive_power`：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/munitions/config/components/ExplosionPropertiesComponent.java:11-23`。
- Big cannon 发射属性 `BigCannonProjectilePropertiesComponent` 包含 `added_charge_power`、`minimum_charge_power`、`can_squib`、`added_recoil`：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/munitions/big_cannon/config/BigCannonProjectilePropertiesComponent.java:8-17`。
- `he_shell.json` 示例同时定义实体伤害、弹道、装药、引信、爆炸、穿透/韧性/偏转：`.external/CreateBigCannons/src/main/resources/data/createbigcannons/munition_properties/projectiles/he_shell.json:1-21`。

### 行为代码

- 实体通用命中伤害使用 `AbstractCannonProjectile#getEntityDamage`，默认返回 `indirectArtilleryFire(...)`：`AbstractCannonProjectile.java:445-447`；`indirectArtilleryFire` 构造 `CannonDamageSource`：`AbstractCannonProjectile.java:660-662`。
- Big cannon 方块穿透/反弹/停止在 `AbstractBigCannonProjectile#calculateBlockPenetration`：`AbstractBigCannonProjectile.java:155-244`。
- HE/AP shell 的爆炸行为在各自 `detonate` 中创建 `ShellExplosion`：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/munitions/big_cannon/he_shell/HEShellProjectile.java:29-36`、`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/munitions/big_cannon/ap_shell/APShellProjectile.java:29-36`。
- 对照 5.11.6 依赖 JAR 的 `javap -p -c -l`，`munitions/ShellExplosion.java:77–86` 将原生 SHELL 类型、爆心、双威力、方块列表与逐玩家击退写入 `ClientboundCBCExplodePacket`。该包未传音效 ID 或源实体。客户端 `network/CBCClientHandlers.java:108–121` 按类型重建爆炸、调用 `finalizeExplosion(true)` 并叠加击退。`ShellExplosion.java:56–64` 同时生成爆风与烟云，爆风负责将波前音交给声音管理器。新弹在既有发送位置包装该包，因此同一位置同时爆炸的多枚弹也能各自选择声音。
- CBC 5.11.6 的 `mixin/ExplosionMixin.java:53–56` 将原版起爆音重定向至 `remix/CustomExplosion.java:22` 的空实现。`munitions/ShellExplosion.java:56–64` 在客户端粒子路径把 `CBCSoundEvents.SHELL_EXPLOSION` 交给爆风波，因此 HE 可有独立的 CBC 波前音。模组的 `FuzeAudioMixin` 在服务端引信调用 detonate(Position) 时发送自定义世界音；炮弹、伤害和粒子仍由 CBC 处理（依赖 JAR 的 javap 行号表）。 `munitions/fuzes/ImpactFuzeItem.java:36,72` 通过 `onCommonImpact` 读取服务端的 `impactFuzeDetonationChance`。120 mm 音频测试暂将其设为 1，结束时恢复。
- Shrapnel shell 先创建 `ShrapnelExplosion`，再 `CBCProjectileBurst.spawnConeBurst`：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/munitions/big_cannon/shrapnel/ShrapnelShellProjectile.java:30-40`。
- Smoke shell 创建 `SmokeExplosion` 和 `SmokeEmitterEntity`：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/munitions/big_cannon/smoke_shell/SmokeShellProjectile.java:29-39`。
- Fluid shell 创建 `FluidExplosion`，并按流体量生成 fluid blob burst：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/munitions/big_cannon/fluid_shell/FluidShellProjectile.java:45-66`。

### 兼容附属炮弹的事实入口

- CBC 本体识别炮弹的核心模型是“炮弹方块/物品 -> `ProjectileBlock` -> 关联 `EntityType` -> munition properties handler”。因此，对 CBC 附属炮弹最稳定的输入形态是 `ItemStack`，且其 `Item` 应是某个 `ProjectileBlock` 的 `BlockItem`。
- 如果附属只注册实体而没有继承/使用 `ProjectileBlock`，本次调研未找到 CBC 提供从任意 `EntityType` 反查炮弹物品和引信/组件的通用 API。

## 3. 视觉效果与倒计时可行性

### CBC 现有视觉

- 未找到 CBC 现成“信号弹、落点光柱、目标指示器、倒计时提示、空袭提示”实体或 API。检索关键词包括 `beacon`、`beam`、`flare`、`signal`、`marker`、`countdown`、`TextDisplay`、`Display`。
- CBC 有 projectile trail 和 flyby 声音：`AbstractBigCannonProjectile#tick` 在飞行时生成 trail smoke，并播放飞过声音：`AbstractBigCannonProjectile.java:61-99`。
- CBC 有曳光渲染：`BigCannonProjectileRenderer#render` 根据 `entity.hasTracer()` 渲染发光 billboard，并可 full-bright：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/munitions/big_cannon/BigCannonProjectileRenderer.java:32-85`。
- CBC 有 GUI overlay 注册入口，但当前只注册 entity goggles 和 gas mask：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/CBCClientCommon.java:140-147`；NeoForge 侧挂到 `RegisterGuiLayersEvent`：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/CBCClientNeoForge.java:146-149`。

### 原版信标光柱

- 原版 `BeaconRenderer#render` 从 `BeaconBlockEntity#getBeamSections()` 读取信标光柱分段，然后调用 `renderBeaconBeam`：NeoForm sources zip `net/minecraft/client/renderer/blockentity/BeaconRenderer.java:26-44`。
- `BeaconRenderer.renderBeaconBeam(...)` 是 public static，参数包括 `PoseStack`、`MultiBufferSource`、beam texture、partialTick、gameTime、yOffset、height、color、beamRadius、glowRadius：`BeaconRenderer.java:52-64`。
- 光柱实际几何在 `renderBeaconBeam` 内生成，并使用 `RenderType.beaconBeam`：`BeaconRenderer.java:65-131`。
- 结论：原版没有“服务端在任意世界点创建信标光柱”的现成世界对象；但客户端自定义实体/方块渲染器可以在 marker 坐标系下调用或复制 `BeaconRenderer.renderBeaconBeam` 的渲染逻辑。

### 世界文字、图标和倒计时

- 原版 `EntityRenderer#render` 会触发 NeoForge `RenderNameTagEvent`，并按 `shouldShowName` 调用 `renderNameTag`：NeoForm sources zip `net/minecraft/client/renderer/entity/EntityRenderer.java:89-102`。
- `EntityRenderer#renderNameTag` 使用实体的 `EntityAttachment.NAME_TAG`、相机朝向、font draw 绘制世界名牌：`EntityRenderer.java:188-214`。一个自定义 marker entity 可以利用实体自定义名牌显示倒计时，但样式和图标能力有限。
- 原版 `Display.TextDisplay` 有同步字段 `DATA_TEXT_ID`、line width、背景、透明度、flag 等：NeoForm sources zip `net/minecraft/world/entity/Display.java:796-839`。其 `setText` 等方法是 private：`Display.java:849-887`；NBT 读取会解析 `"text"` 并调用 private setter：`Display.java:927-935`。因此 Java 代码直接动态设置 TextDisplay 文本不如自定义实体渲染直接。
- `Display.ItemDisplay` 有 `ItemStack` 同步字段和 NBT 读写，可作为图标显示参考：`Display.java:648-741`；同样缺少直接公开 setter。

## 4. 物品、投掷物与输入交互

### CBC 物品交互参考

- `TimedFuzeItem#use` 在服务端玩家右键时初始化 `CBCDataComponents.FUZE_TIMER`，并打开 `CBCMenuTypes.SET_TIMED_FUZE`：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/munitions/fuzes/TimedFuzeItem.java:48-61`。
- `ProximityFuzeItem#use` 初始化 `CBCDataComponents.DETONATION_DISTANCE`，并打开 proximity fuze 菜单：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/munitions/fuzes/ProximityFuzeItem.java:128-140`。
- `ItemStackServerData` 把 `ItemStack` 上的 `DataComponentType<Integer>` 暴露为 `ContainerData`，用于菜单同步/修改：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/base/ItemStackServerData.java:7-30`。
- `ServerboundSetContainerValuePacket` 把客户端菜单值写回 `SimpleValueContainer`：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/network/ServerboundSetContainerValuePacket.java:12-21`。
- CBC 数据组件注册直接使用 `BuiltInRegistries.DATA_COMPONENT_TYPE`，并设置 `persistent` 与 `networkSynchronized`。与本模组相关的参考有 `TRACER`、`FUZE`、`PROJECTILE`、`FUZE_TIMER`、`DETONATION_DISTANCE`、`ARMED`、`ACTIVATED`：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/index/CBCDataComponents.java:47-99`。

### 原版长按使用

- 原版 `Item#use` 默认在可食用时调用 `player.startUsingItem(usedHand)`；`onUseTick`、`finishUsingItem`、`getUseDuration`、`releaseUsing` 是持续使用/松开相关入口：NeoForm sources zip `net/minecraft/world/item/Item.java:123-127`、`:162-185`、`:317-329`。
- `ItemUtils.startUsingInstantly` 是标准的开始使用工具方法：NeoForm sources zip `net/minecraft/world/item/ItemUtils.java:9-13`。
- `BowItem#releaseUsing` 展示了长按后松开计算蓄力并发射 projectile 的模式：NeoForm sources zip `net/minecraft/world/item/BowItem.java:25-64`，`getUseDuration` 和 `getUseAnimation` 在 `BowItem.java:79-90`。
- `SpyglassItem#use` 展示了右键开始持续使用，`releaseUsing` 展示了松开停止：NeoForm sources zip `net/minecraft/world/item/SpyglassItem.java:35-57`。

### 原版投掷物

- 原版投掷物基类 `ThrowableItemProjectile` 继承 `ThrowableProjectile`，用同步 `ItemStack` 表示外观/物品：NeoForm sources zip `net/minecraft/world/entity/projectile/ThrowableItemProjectile.java:13-44`，NBT 存取在 `ThrowableItemProjectile.java:46-63`。
- `SnowballItem#use` 创建 `Snowball`、`setItem(itemstack)`、`shootFromRotation(...)`、`level.addFreshEntity(...)`，然后消耗物品：NeoForm sources zip `net/minecraft/world/item/SnowballItem.java:23-46`。
- `EnderpearlItem#use` 同样创建 `ThrownEnderpearl`、设置冷却、发射并加入世界：NeoForm sources zip `net/minecraft/world/item/EnderpearlItem.java:20-44`。
- `Snowball#onHit` 命中后在服务端广播事件并 discard：NeoForm sources zip `net/minecraft/world/entity/projectile/Snowball.java:70-77`。
- `ThrownEnderpearl#onHit` 命中后处理粒子、传送和 discard：NeoForm sources zip `net/minecraft/world/entity/projectile/ThrownEnderpearl.java:49-113`。
- CBC 未找到自定义雪球/末影珍珠式 throwable，可直接参考原版路径实现战略配备信标投掷。

### 客户端输入

- CBC 注册两个 key mapping：`PITCH_MODE` 和 `FIRE_CONTROLLED_CANNON`：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/CBCClientCommon.java:80-83`，NeoForge 客户端注册在 `.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/CBCClientNeoForge.java:82-87`。
- CBC 客户端 tick 读取 `mc.player.input.left/right/up/down` 并发网络包：`CBCClientCommon.java:149-164`；鼠标点击和滚轮事件也走 NeoForge input event：`CBCClientCommon.java:172-195`、`CBCClientNeoForge.java:90-98`。
- 未找到 CBC 已实现 WASD 指令序列输入。后续可参考 CBC 的 client tick/input event + server packet 模式，但指令序列、前缀规则和 UI overlay 需要本模组实现。

## 5. 兼容性与注册系统

- CBC 主初始化在 `CreateBigCannons.init()` 中依次注册 blocks/items/block entities/entity types/menu/fluids/recipes/network：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/CreateBigCannons.java:48-67`。
- NeoForge 入口 `CreateBigCannonsNeoForge` 同时使用 Registrate 和 NeoForge `DeferredRegister`。粒子、配方 serializer/type 走 `DeferredRegister`：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/CreateBigCannonsNeoForge.java:44-60`；自定义 registry 和 DataComponents 初始化在 `RegisterEvent`：`CreateBigCannonsNeoForge.java:104-116`。
- NeoForge 事件绑定集中在 `CBCCommonNeoForgeEvents.register`，包括 tick、datapack sync、reload listener、item use on block 等：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/CBCCommonNeoForgeEvents.java:35-44`、`:70-80`。
- terrain damage 扩展点是 `ProjectileDamageEvent`，可取消：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/events/ProjectileDamageEvent.java:8-23`；CBC 命中方块时通过 `ProjectileDamageHooks.canDamageTerrain` 发送该事件：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/munitions/ProjectileDamageHooks.java:13-19`。
- 看起来较稳定的附属交互入口：Minecraft/NeoForge 注册表、`ItemStack`、`ProjectileBlock`/`FuzedProjectileBlock`、CBC 的 munition properties handler 注册路径和 datapack JSON。
- 风险较高的内部实现：`MountedBigCannonContraption#fireShot` 的整段炮管扫描、故障、squib、后坐和 contraption 细节；它适合作为行为参考，不适合直接依赖整段流程来做空中打击。

## 6. 未找到或待验证项

- 未找到 CBC 任意位置发射炮弹的公开高级 API。已找到的事实路径是炮管内部手动 `setPos`、`setChargePower`、`shoot`、`addFreshEntity`。
- 未找到 CBC 战备式 WASD 指令输入、前缀规则或呼叫面板。
- 未找到 CBC 信号弹/落点光柱/世界倒计时提示。原版可参考 beacon beam 和 entity name tag，实际 marker 表现需后续设计。
- 待验证：手动发射 CBC 炮弹时是否需要显式设置 owner 才能满足权限、战绩、伤害归因或防误伤需求。CBC 炮管路径没有设置 owner，只设置短时间 untouchable。
- 待验证：Display entity 在 Java 模组代码中动态更新文本/图标是否值得使用。源码显示关键 setter 是 private，可能不如自定义 marker entity renderer 直接。
- 待验证：附属炮弹如果不是 `ProjectileBlock` 模型，只注册 `AbstractBigCannonProjectile` 实体，本模组是否要额外支持。CBC 当前未提供从实体类型反查可发射 `ItemStack` 的通用路径。

## 7. 代码索引

- 炮弹总基类：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/munitions/AbstractCannonProjectile.java`
- Big cannon 炮弹基类：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/munitions/big_cannon/AbstractBigCannonProjectile.java`
- 带引信 big cannon 炮弹：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/munitions/big_cannon/FuzedBigCannonProjectile.java`
- 炮弹方块/物品入口：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/munitions/big_cannon/ProjectileBlock.java`、`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/munitions/big_cannon/ProjectileBlockItem.java`
- CBC 炮管开火参考：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/cannon_control/contraption/MountedBigCannonContraption.java`
- 实体注册：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/index/CBCEntityTypes.java`
- 炮弹方块注册：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/index/CBCBlocks.java`
- 数据组件：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/index/CBCDataComponents.java`
- 弹药属性 reload/sync：`.external/CreateBigCannons/src/main/java/rbasamoyai/createbigcannons/munitions/config/MunitionPropertiesHandler.java`
- 原版信标光柱：NeoForm sources zip `net/minecraft/client/renderer/blockentity/BeaconRenderer.java`
- 原版世界名牌：NeoForm sources zip `net/minecraft/client/renderer/entity/EntityRenderer.java`
- 原版投掷物：NeoForm sources zip `net/minecraft/world/entity/projectile/ThrowableItemProjectile.java`、`Snowball.java`、`ThrownEnderpearl.java`
- 原版物品使用：NeoForm sources zip `net/minecraft/world/item/Item.java`、`ItemUtils.java`、`BowItem.java`、`SpyglassItem.java`、`SnowballItem.java`、`EnderpearlItem.java`

## 战备主爆的地形接管（CBC 5.11.6，NeoForge 21.1.225）

本地依赖 JAR 的 `javap -c -l` 行号表显示，`CreateBigCannons.java:85–104` 先发 Start，再设置单次地形权限，随后调用原版 explode、finalizeExplosion 并广播 CBC 包。CBC 的 `mixin/ExplosionMixin.java:36–38` 在获取射线阻力前调用可破坏地形实例的 `editBlock`；`munitions/ShellExplosion.java:68–73` 在配置允许时直接转换并写入方块。仅清 Detonate 列表无法阻止该早期写入。打过补丁的 `net/minecraft/world/level/Explosion.java:263–272` 在收集方块与实体后发布 Detonate。旧版战备适配层曾在原版 explode 入口关闭已标记实例的 CBC 射线改块权限，并在 Detonate 接管两个列表。

### 常规弹坑的 CBC 命中转化（5.11.6+mc.1.21.1）

以下路径相对于 `rbasamoyai/createbigcannons/`。签名和源码行号来自本地发布 JAR 的 `javap -c -l`。

- `munitions/ShellExplosion.java:68–73` 的 `public void editBlock(Level, BlockPos, BlockState, FluidState, float)` 检查 `noEffects`、服务端配置与本次爆炸的 `changedBlocks`。通过检查后调用转化函数、写入结果并登记坐标。
- `config/CBCConfigs.java:39` 的 `public static CBCCfgServer server()` 返回服务端配置。`config/CBCCfgMunitions.java:17` 注册默认开启的 `ConfigBase.ConfigBool projectilesChangeSurroundings`。CBC 的读取路径为 `CBCConfigs.server().munitions.projectilesChangeSurroundings.get()`。
- `block_hit_effects/BlockImpactTransformationHandler.java:57,60–61` 的 `public static BlockState transformBlock(BlockState)` 查询方块与标签规则，找不到规则时返回原状态。`block_hit_effects/BlockTransformation.java:47–59` 按概率及权重取结果。常规弹坑只复用这个状态函数，实际写入走 `BlastBlocks.replace`。
- JAR 中 `data/*/block_impact_transforms/**/*.json` 共 84 个规则文件。`data/minecraft/block_impact_transforms/stone.json` 以 50% 概率生成圆石，`stone_bricks.json` 以 80% 概率按 4∶2∶1 生成裂纹石砖、石头或圆石。测试资源添加磨制玄武岩→沙砾→黏土的确定性规则链，验证一次起爆只执行第一步，并验证沙砾回落。

## 专用炮弹接入（5.11.6+mc.1.21.1 发布 JAR）

以下路径相对于 `rbasamoyai/createbigcannons/`，源码行号取自 `javap -c -l -p` 的行号表。

- `cannon_control/contraption/MountedBigCannonContraption.java:368,422` 使用方块的结构列表工厂。 `munitions/big_cannon/FuzedProjectileBlock.java:54–67,100–105` 在结构快照、手装物品和实体间迁移引信与曳光。`ProjectileBlock.java:124,138–142` 依据炮轴判定装填并记录朝向。
- CBC 5.11.6 JAR 的 `javap -c -l` 显示 `munitions/big_cannon/ProjectileBlock.java:93` 的公开 `getShape` 按 FACING 选框，可在子类重写。第 124 行的 `canBeLoaded` 只比较朝向轴与炮轴。原版有碰撞的方块在 `BlockBehaviour#getCollisionShape` 中使用该状态的选框。
- NeoForge 21.1.225 的 `client/model/geometry/BlockGeometryBakingContext.java:99–103` 优先取当前模型的根变换，未声明时递归取父模型。`client/model/CompositeModel.java:72–82` 将外层根变换合入模型状态，再烘焙各子模型。因此三格弹的复合物品在外层覆盖为单位变换。
- `munitions/big_cannon/FuzedProjectileBlock.java:238` 的 ticker 比较 CBC 自有方块实体类型。专用类型需使用自身的类型检查并调用同一个 tick 函数。`FuzedBigCannonProjectile.java:32–60,82–83` 处理计时、飞行路径、碰撞与移除。
- `munitions/big_cannon/he_shell/HEShellProjectile.java:31–40,46–68` 使用通用炮弹属性，渲染状态朝北，起爆回调不负责丢弃实体。`index/CBCEntityTypes.java:165–172,214–218` 绑定属性处理器及精确运动标签，配置 0.8 方格碰撞体、逐 tick 更新和 16 区块追踪。
- JAR 中 `assets/createbigcannons/blockstates/he_shell.json` 的模型原型朝上，朝北旋转 X 轴 90°。物品模型使用 `createbigcannons:fuze_state` 区分头部和底部引信。`CBCClientCommon.java:122–127` 的通用属性读取实际引信组件和方块属性。CBC 的 HE 弹出现在 `createbigcannons:big_cannon_projectiles` 物品标签、`ritchiesprojectilelib:precise_motion` 实体标签及两种原版采掘工具标签中。
- `munitions/big_cannon/BigCannonProjectileRenderer.java:34–55` 读取朝向向量，在独立姿态中将模型平移 `(-0.5,-0.5,-0.5)` 并按曳光状态选用光照。第 56–85 行在恢复姿态后绘制面向相机的曳光。`FuzedBlockEntityRenderer.java:25–34` 与 `FuzedBlockVisual.java:24–49` 分别负责普通渲染与实例化引信。后者通过 `fuzeProvider(Direction)` 选择局部模型，底引信取放置方向的反向。

## 齐射飞行与方块命中（5.11.6+mc.1.21.1 发布 JAR）

路径相对于 `rbasamoyai/createbigcannons/`，行号来自本地 JAR 的 `javap -p -c -l`。

- `munitions/big_cannon/ProjectileBlock.java:107–115` 提供实体工厂。 `munitions/AbstractCannonProjectile.java:189–190,219–345,457–460` 分别合成飞行力、处理碰撞后向追踪者发送命中包、定义实体同步数据。
- `munitions/big_cannon/AbstractBigCannonProjectile.java:63–101,156–243` 和 `munitions/autocannon/AbstractAutocannonProjectile.java:68–142,166–226` 分别在 tick 中发射烟迹，在方块穿透判定中读取 `projectilesCanBounce`。
- `network/ClientboundPlayBlockHitEffectPacket.java:22–37` 记录方块、实体类型、方向与位置。`network/CBCClientHandlers.java:137–162` 读取材质与弹种的命中配置，缺少材质配置时调用 `block_hit_effects/BackupBlockHitEffects.java:23–31`。`block_hit_effects/BlockHitEffect.java:31–38` 按弹种调整粒子并播放材质音效。铁块使用 `assets/createbigcannons/block_hit_effects/block/tags/spark_effect_on_impact.json`。 `CBCClientCommon.java:95–100` 注册粒子工厂。
- `munitions/big_cannon/AbstractBigCannonProjectile.java:159–164,198–211` 在引信判定前触发方块回调。STOP 分支对速度加受力后取反，服务端遍历装甲提供器的 `containedBlockStates(..., true)`，每个状态入队一个非偏转、强制显示的命中包。
- NeoForge 21.1.225 的 `net/minecraft/server/level/ChunkMap.java:1326–1344` 按实体当前位置的水平距离及区块订阅更新追踪者。`net/neoforged/neoforge/network/PacketDistributor.java:113–118` 可向已收到指定区块的所有玩家发一次包。CBC 的 `multiloader/NetworkPlatform.sendToClientTracking` 在 NeoForge 上使用 `CBCNeoForgePacket` 封装。
- `crafting/munition_assembly/TracerApplicationRecipe.java:24–44` 直接匹配 `CBCItems.TRACER_TIP`。该版本的 `CBCTags.CBCItemTags` 未定义曳光物品标签。

### 每发弹道属性（同版本发布 JAR）

- `munitions/AbstractCannonProjectile.java:80–83,419–435,502–553` 构造时从具体弹种的抽象 getter 取得初始耐久质量，实体命中时按初始质量计算损耗比例，NBT 的 `ProjectileMass` 保存当前剩余质量。
- `munitions/big_cannon/AbstractBigCannonProjectile.java:156–243` 与 `munitions/autocannon/AbstractAutocannonProjectile.java:166–226` 各自在方块命中时调用弹种 getter。大炮弹可连续穿透。机炮弹以动量对方块累计伤害，在非跳弹命中后移除。两类均按初始耐久质量计算损耗比例，显式零质量需处理分母、方块伤害与跳弹。

## CBC 5.11.6 首面碰撞与撞击引信

使用本机 Gradle 缓存的 `createbigcannons-5.11.6+mc.1.21.1.jar`，以 `javap -p -c -l` 核对以下方法及其 LineNumberTable。

- `munitions/AbstractCannonProjectile.java:218–345` 的 `clipAndDamage` 调用虚方法 `calculateBlockPenetration`（字节码偏移 618），由返回值选择继续穿透、停止或跳弹，随后处理移除。
- `munitions/big_cannon/AbstractBigCannonProjectile.java:156–195,241–243` 根据动量、装甲及地形许可选择结果。穿透值参与硬度差，零值仍允许穿过软方块。质量损失以初始耐久质量为分母。原有 `CannonProjectileMixin` 只将显式覆盖的零质量标为禁穿，`ProjectileFlightMixin` 在此路径禁止方块伤害、跳弹并保护分母。
- `munitions/fuzes/ImpactFuzeItem.java:34–36` 跳过底引信、碎裂和跳弹。其 `onCommonImpact` 在碰撞时扣除引信耐久，剩余耐久为正时抽取引爆概率，降到零时返回 false。此版本服务端默认耐久为 3、概率为 0.67。
- `munitions/big_cannon/FuzedBigCannonProjectile.java:54–60` 的 `onImpact` 确认引信后以碰撞点起爆。`canDetonate` 检查服务端、区块、实体与已装引信。专用弹对有效零穿透或零质量直接返回 STOP，借用这一检查仅对 CBC 标准撞击引信保证首面触发。正穿透、正质量进入 CBC 原方法。

## 原生流体弹药水组件（Create 6.0.10-280、CBC 5.11.6）

以下行号来自 Gradle 缓存中 NeoForge 1.21.1 发布 JAR 的 `javap -p -c -l` 行号表。

- Create 的 `content/fluids/potion/PotionFluid.java:30–46,58–66` 提供源和流动变体。其 `of` 使用 `AllFluids.POTION.get().getSource()`，写入 `DataComponents.POTION_CONTENTS` 和 `AllDataComponents.POTION_FLUID_BOTTLE_TYPE`。`PotionFluidHandler.java:66–83,102–104` 还对普通清水瓶做原版水转换，并在装瓶时使用缺省瓶型 `REGULAR`。
- CBC 的 `munitions/big_cannon/fluid_shell/AbstractFluidShellBlockEntity.java:43–44` 从流体弹实体当前的弹药属性读取容量。JAR 内 `data/createbigcannons/munition_properties/projectiles/fluid_shell.json` 配置容量 2,000 mB、每滴 500 mB、每格效果半径 125 mB、散布 1。
- 同包 `EndFluidStack.java:40–52` 将补丁存为 `FluidData`，在注册表上下文中编解码。`FluidShellBlock.java:83–88` 读取物品的 `FLUID_CONTENT`，`FluidShellProjectile.java:35–37,49–66` 保存流体并在起爆时将带组件的副本交给 `FluidBlobBurst`。
- `DefaultFluidCompat.java:53–55,73–79,92–94,172–183` 注册药水流体的原生回调。液滴命中生物时复制各药水效果，命中方块时在命中面的相邻格生成 CBC 的 `GasCloudEntity`，等待 10 tick、持续 300 tick。两条路径均读取药水内容，均未按瓶型分支。

## 轨道弹直接命中（CBC 5.11.6）

本地发布 JAR 的行号表与字节码显示，`AbstractCannonProjectile.java:270–293` 在当前射线段与实体包围盒相交后，先遍历 `ProjectileContext.hitEntities()` 并调用 `onHitEntity(Entity, ProjectileContext)`，再处理该段的方块接触。`AbstractCannonProjectile.java:419–435` 的默认实体回调按剩余质量决定原生命中效果。专用轨道弹覆写该回调，使用被命中实体的实时包围盒中心并返回消耗标记。同一段可枚举多个实体，故打击回调按弹体去重。方块首面路径也共用此去重。

## R11 预计抵达时间（CBC 5.11.6 发布 JAR）

以本机对应版本的 `javap -p -c -l` 核对 `munitions/AbstractCannonProjectile.java:149–152` 的自由飞行更新。位置步长为当前速度加半步合力，速度增加一整步合力。`getForces`（189–190 行）调度实际弹种的重力与阻力。609–624 行的维度倍率、流体与线性／二次阻力使用实体当前速度和位置。兼容层通过注册物品工厂创建不入世界的弹体，设置位置、速度和装药，在已加载区块内调用虚方法估时。

近炸引信的默认探测距离为 1 格。`munitions/fuzes/ProximityFuzeItem.java:65` 从引信栈读取 `DETONATION_DISTANCE`，缺省取 1，并将显式值限制为至少 1。

## R10 接触与延迟引信声音（CBC 5.11.6 发布 JAR）

依据本机发布 JAR 的 `javap -c -p -l` 核对。源路径均相对于 CBC 的 `src/main/java/rbasamoyai/createbigcannons/munitions/`。

- `fuzes/DelayedImpactFuzeItem.java:72–75,95–103,116–121,152` 在可接受的接触上按耐久与配置几率设置 ACTIVATED，成功后逐 tick 递减 FUZE_TIMER。默认 500 kg 保留撞击引信；延迟触发沿用 CBC 自身的激活判断。
- `AbstractCannonProjectile.java:284,294` 的 `clipAndDamage` 在字节码偏移 537、618 分别分派实体和方块接触。在虚方法分派前记录接触可覆盖子类自定义碰撞。
- `big_cannon/FuzedBigCannonProjectile.java:36,46,57,90` 的 `tick/onClip/onImpact/detonate()` 在字节码偏移 66、44、39、5 调用带 Position 的虚方法。`autocannon/flak/FlakAutocannonProjectile.java:37,45,53,64` 的 `tick/expireProjectile/onImpact/onClip` 分别在偏移 22、37、28、33 调用 `detonate(Position)`。原生音效接在该分派处，战备弹主爆走自己的客户端效果包。

### 战术接触火花（R16）

核对 5.11.6+mc.1.21.1 发行 JAR 的字节码与源码行号表。以下路径均位于 `effects/particles/impacts/`。原生 `SparkParticleData.java:31` 接受三个 RGB 浮点数，第 41 行返回粒子工厂。`SparkBurstParticle.java:48–60` 使用带强制显示标志的 `ClientLevel.addParticle` 传递每枚火花的位置和速度。`SparkParticle.java:32–41,123–127` 由工厂创建粒子、设置速度、颜色和寿命。R16 的客户端兼容桥只提供颜色与初速度，物理及绘制由 CBC 执行。

### 扫射机炮弹头（CBC 5.11.6，1.21.1）

- `munitions/autocannon/flak/FlakAutocannonProjectile.java:35–68` 通过 tick、寿命、实体或方块接触以及路径回调触发引信。路径起爆点取自 `ProjectileContext.getDetonationPositionForClip()`。扫射弹将上述回调接入自身的实体范围伤害。
- `munitions/autocannon/AbstractAutocannonProjectile.java:166–226` 的默认穿透处理包含累计方块损伤。扫射弹独立处理 STOP，以 `CBCMunitionPropertiesHandlers.INERT_AUTOCANNON_PROJECTILE` 读取机炮弹道、直接伤害与弹药筒属性。
- `munitions/AbstractCannonProjectile.java:419–436` 在直接伤害之后，以目标实体构造 `EntityHitResult` 并调用 `onImpact`。扫射弹在该回调里用飞行线与目标碰撞盒的交点定位爆心。
