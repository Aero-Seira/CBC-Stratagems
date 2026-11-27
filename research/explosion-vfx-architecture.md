# 战备爆点的客户端演出架构

目标环境为 Minecraft 1.21.1、NeoForge 21.1.225、Create Big Cannons（CBC）5.11.6+mc.1.21.1。本文是实现提案。前两节记录本地二进制与仓库事实，其余参数是游戏内美术起调值，单位为格、客户端游戏 tick（正常速度 20 tick/s）和角度。没有进行游戏画面、帧耗或光影包实测。

## 1. 一枚 HE 弹实际触发什么

| 环节 | javap 调用点与含义 |
|---|---|
| 引信主爆 | `HEShellProjectile.detonate(Position): void` 的字节码偏移 13 将炮弹自身压入直接来源参数，19–36 从引爆位置读 XYZ，41、48 分别读方块和实体威力，70 构造 `ShellExplosion`，79 调用 CBC 爆炸入口。空中引爆同样应使用这里的位置。 |
| 服务端判定 | `CreateBigCannons.handleCustomExplosion(Level,T): void` 的 T 同时继承 Explosion 并实现 CustomExplosion。偏移 2–8 调用平台 Start 钩子，被取消即返回；随后设置地形权限，32 调用 `Explosion.explode(): void`，按权限清方块列表，48 调用 `finalizeExplosion(boolean)`。ShellExplosion 与基类 CustomExplosion.Impl 均继承 explode。CBC 自带 ExplosionMixin 调整方块及实体半径处理，不能用画面尺寸推导伤害区。 |
| NeoForge 观测点 | 已打补丁的 Explosion.explode 偏移 581 调用 `EventHooks.onExplosionDetonate(Level, Explosion, List<Entity>, double): void`，后者在游戏事件总线上发布 Detonate。此时已收集候选实体，结算仍在进行。事件继承 `getLevel(): Level`、`getExplosion(): Explosion`；`getAffectedEntities(): List<Entity>` 与 `getAffectedBlocks(): List<BlockPos>` 对本方案只读。Explosion 提供 `getDirectSourceEntity(): Entity`（可为空）、`center(): Vec3`、`radius(): float`。HE 传给父构造的 radius 来自方块威力，CBC 另存实体威力。 |
| 原有网络 | CBC 遍历同维玩家，`ShellExplosion.sendExplosionToClient(ServerPlayer): void` 仅在距离平方小于 263000 时发送。ClientboundCBCExplodePacket 携带双精度 XYZ、两项威力、方块列表、三轴击退和爆炸类型。客户端 `CBCClientHandlers.addExplosionFromServer(ClientboundCBCExplodePacket): void` 按类型重建爆炸并执行 finalizeExplosion；客户端重建构造传入空来源。此包承担游戏同步职责，不能截断。 |
| 原有粒子 | `CustomExplosion.Impl.finalizeExplosion(boolean): void` 先调用父类版本并传 false，再按入参调用 spawnParticles。`ShellExplosion.spawnParticles(): void` 对 SHELL_NO_EFFECTS 提前返回；普通 SHELL 创建 ShellBlastWaveEffectParticleData 和 ShellExplosionCloudParticleData。客户端用爆点上一格为空且下一格非空判断 plume。ShellExplosionCloudParticle 是 NoRenderParticle，维护轨迹并派生烟团；ShellExplosionSmokeParticle 继承 BaseAshSmokeParticle，具有风、摩擦和独立运动。画面已有扩散和烟迹。 |
| 原有声震 | BlastWaveEffectParticle **也是 NoRenderParticle**。它读取 blastEffectDelaySpeed，波抵达后调 RPL 客户端震动并播放定位声音，可启用空气吸收；ShellBlastProvider 读取 shellShakePowerMultiplier 和 shellShakePowerLimit。它能表现波抵达，未承担绘制可见世界空间圆环的职责。 |
| 独立烟幕 | SmokeShellProjectile.detonate 在构造 SmokeExplosion 时传 null，然后另建 SmokeEmitterEntity 并设持续时间和尺寸。该实体有烟幕合并逻辑并产生 SmokeShellSmokeParticle。烟幕有自己的生命周期；普通 HE 的烟团无需这个服务端实体。 |

**最值得补的是远景轮廓。** 在检查的 HE 路径中，没有独立的膨胀发光球壳、可读的水平传播前沿，也没有使细茎、卷边云帽、地面尘带分时分离的编排。500kg 应把预算放在一次轮廓变化上；380mm 应保留各发之间清晰的明暗间隔。Warium 和《绝地潜兵 2》只用于描述这些观感。新增时间曲线、网格、贴图、录音或合成音均独立制作并以 MIT 发布，随资产记录作者和生成来源；不提取参考游戏资源、着色器、采样或反编译实现。

## 2. 服务端如何只认领真正的战备主爆

1. **发射时快照。** 现有 CbcProjectileLauncher 已在 compat/cbc 内构造带引信等组件的炮弹并提交实体。建议将已解析的每发演出策略随 marker 的火力计划冻结，在提交实体前用 `getPersistentData(): CompoundTag` 存本模组命名空间下的版本、preset、量化 intensity 和是否已消费。标记随炮弹跨保存周期；发射失败无需清理全局表。省略字段的旧配置继续可读，旧炮弹缺标记直接跳过。
2. **归属与主爆分别判定。** 仅处理 Detonate 的 ServerLevel。取直接来源及其标记，再由 compat/cbc 判断爆炸类别。纯 CBC HE 路径仅接受已核实的 ShellExplosion 主爆。AbstractBigCannonProjectile 的碰撞路径也会以自身为来源构造 ImpactExplosion（偏移 867、893、904）；遇到它应直接返回，保留主爆资格。勿以施放者、距信标最近、半径阈值或“第一个爆炸”代替。通过两道检查才消费标记并发包。独立炮弹独立消费，同一 tick 同坐标两发仍可分别成立。
3. **附属避让。** 发射兼容继续按物品注册表发现。演出策略单独配置为完整、仅余响、交给弹药；未知附属默认交给弹药，自带大型演出的条目显式关闭覆盖。即使同时安装附属，纯 CBC 战备仍可启用。未知爆炸类型、空来源、子弹片或无标准事件均跳过；需要增强时逐条核实附属的主爆证据再加适配。烟幕、榴霰与流体弹都有实证：ShrapnelShellProjectile 和 FluidShellProjectile 的 detonate(Position) 均在偏移 18 压入 null，随后才构造间接伤害来源。因此采用这两种弹药的空爆或凝固汽油战备默认只显示原生效果；要展示表内预设，可用有直接来源的 HE 配置空中引爆或多点地爆，后者仅模拟火带外观。SHELL_NO_EFFECTS 属客户端包类型，服务端 noEffects 为私有字段，因此只对已经核实的正常主爆路径显式开启，不从该包反推归属。
4. **单向轻包。** 拟新增 ClientboundStratagemImpactFxPacket(pos, intensity, preset)，三个 double、一个无符号强度字节、一个有稳定映射的预设字节，净载荷 26 B。服务端检查有限坐标并将美术强度钳为 [0,1]；接收端拒绝非法值、未知预设。用 `PacketDistributor.sendToPlayersNear(ServerLevel, ServerPlayer, double, double, double, double, CustomPacketPayload, CustomPacketPayload...): void`，排除玩家参数传 null，四个 double 依次为 XYZ、半径。按表中最远听距广播，无逐粒子流量。沿用 ModPackets 的客户端向注册和线程交接；实现时从现行协议 6 递增，与规划中的其他改包一起定版。
5. **客户端所有权。** 拟建 StrikeImpactVfx，接包时在客户端主线程绑定当前世界实例，记录爆点、初始 tick、preset、强度。由位置量化值与 preset 派生美术随机种子，仅控制布点；不据此去重。更新只在客户端游戏 tick 推进，渲染帧只插值，暂停时冻结。换世界、断线时清空活动实例和待播队列。专服注册公共类型及编解码，客户端监听器与渲染类限物理客户端加载。

## 3. 世界几何与合成

使用客户端游戏总线 RenderLevelStageEvent 的 **Stage.AFTER_PARTICLES**。LevelRenderer 的两条图形分支分别在字节码偏移 2653、2830 派发；前一条位于粒子渲染之后、PARTICLES_TARGET 清理之前。选择同一阶段并显式匹配粒子输出目标，能让 Fabulous 的后续透明合成收到几何。不要在多个 Stage 重画同一实例。

- 用事件的 getCamera、getFrustum、getPoseStack 和投影上下文；以双精度先做“爆点减相机”，再转局部浮点顶点，只平移一次。用涵盖整个云帽与环的包围盒判视锥。`getPartialTick(): DeltaTracker`，由 `getGameTimeDeltaPartialTick(boolean): float` 取游戏插值，避免把 getRenderTick 当小数。
- 缓存自有 RenderType。已核实工厂 `RenderType.create(String, VertexFormat, VertexFormat.Mode, int, boolean, boolean, RenderType.CompositeState)`，返回 CompositeRenderType。建议位置颜色顶点、四边形、POSITION_COLOR_SHADER、LEQUAL_DEPTH_TEST、COLOR_WRITE、PARTICLES_TARGET。颜色可写，深度只测不写。火核和闪光用 ADDITIVE_TRANSPARENCY，直接缩放顶点 **RGB** 使加色能淡出；外壳和尘环用 TRANSLUCENT_TRANSPARENCY 按 alpha 混合。壳只画外向面，环双面。按层用专有批次在本回调结束前提交，避免冲刷其他模组缓冲。半透明面按相机距离从远到近；与先前提交的烟粒子无法全局排序，因此加色高亮限于短促内核。
- **球壳**用 24 经段 × 12 纬带的单位球（极点退化面跳过）；半径随归一时间 u 按 R·[1−(1−u)³] 展开，赤道略宽。用连续低频角向扰动改变半径最多 6%，两极收敛。亮度从黄白退到橙红，后半段交给烟。**强闪**在爆心画朝相机的多段径向渐隐光盘，1 tick 起峰、2 tick 归零；保留地形遮挡，用屏占比限制近距离亮度。相机进入球内时淡去壳与闪。**水平环**以同心内外两圈四边形画薄带，48 段，半径 Q·(1−exp(−3u))/(1−exp(−3))，宽度从 0.08Q 收至 0.025Q，外缘白、内缘透明。贴地时抬高 0.15 格；沿环稀疏采样已加载地面高度，落差过大则断开该段。空爆环固定在爆点高度，地下不把环抬到地表。
- **降级顺序。** 正常、Fabulous 都先用上述粒子目标；遇到第三方透明排序、重复曝光、目标丢失时，允许手动切“仅粒子”，由原创软边 sprite 代替火核、离散基浪代替环。最低档仅保留少量烟帽与 CBC 自身效果。无需读回深度、屏幕抓取、泛光或识别某个光影模组。分别提供减闪、禁震；透明材质后的排序、穿墙漏光、相机贴地和水下都须实机验收。

## 4. 粒子层与可复现的蘑菇云

公共侧注册四种本模组粒子类型；物理客户端在模组总线 RegisterParticleProvidersEvent 中用已验签的 `<T extends ParticleOptions> void registerSpriteSet(ParticleType<T>, ParticleEngine.SpriteParticleRegistration<T>)` 绑定 provider。各用 assets/cbc_stratagems/particles/ 下同名 JSON 列出原创图集帧。以 TextureSheetParticle 派生火团、烟、尘、火星，软边用 PARTICLE_SHEET_TRANSLUCENT。火团和火星前段自发光，烟尘采世界光；先扩大画片再降低 alpha，烟中心保留灰阶以免一片死黑。调整粒子包围盒匹配画片以免画面边缘跳隐。四种 provider 共用一份本地发射计划，无需服务端发送粒子选项。

以 500kg 为例，t 为爆点后游戏 tick，H 为终态帽高，R 为火球末半径。对任一时间段令 u=clamp((t−起点)/(终点−起点),0,1)，S(u)=u²(3−2u)。每个采样点只分配一次方位、相位和寿命，帧间延续，避免每帧重抽随机数引起闪烁。

| t | 构形与运动 |
|---|---|
| 0–3 | 爆心闪光先出现；球壳从 0.1R 膨起。用等面积球面取样（方位均匀，垂直方向余弦均匀）投放少数发光火团，寿命 7–15 tick。火星沿独立径向速度抛出，向下加速度和阻尼只作用在客户端。 |
| 3–14 | 球壳达到 R 后消退。水平环先走，地面基浪落在环后 1–3 格；按等角扇区抖动，每个扇区最多一个尘团。无近地表则跳过基浪，保留空中环。 |
| 8–36 | 茎沿 h/H∈[0,1] 分层，层顶 H·S(u)，半径 R·(0.16+0.18h/H)，方位随高度缓慢旋转。分批投放烟团，自下向上转灰、变大；柱根留空隙让背景可见。 |
| 18–64 | 云帽中心抬升至 H，帽缘主半径 a 从 0.4R 张至 1.45R，管半径 b≈0.32R。设方位 θ、截面相位 φ，则水平半径 a+b·cosφ，竖向偏移 0.75b·sinφ。φ 随年龄推进半圈形成外翻；内侧补少量较暗团，避免看成空心甜甜圈。 |
| 48–100 | 停止新生，顶部缓慢横漂、帽缘展平，茎比帽先淡。风向由实例种子固定，小尺度扰动连续。380mm 缩短茎、帽时段；空爆只用球面层；凝固汽油改沿连续多个真实落点铺低矮烟团。 |

## 5. 距离反馈与四类战备起调表

相机使用游戏总线 ViewportEvent.ComputeCameraAngles。已核实三轴 getYaw/getPitch/getRoll 返回 float，对应 setter 均接收 float。读取事件已有角再加偏移，禁止逐帧修改玩家朝向。设 d 为相机到爆点距离、D 为震动截止距离，包络 A=强度×max(0,1−d/D)²×exp(−抵达后年龄/4)。以连续不同相位正弦驱动俯仰、偏航、横滚，各轴总增量限幅（建议 0.8°、0.5°、0.25°），超限取平滑饱和。同时抵达的弹幕按最大包络混合。CBC 普通 HE 已有震动，自研附加震动默认 0，用户选择增强才启用；减晕开关只控制本模组层。

低频层用原创单声道短尾音，本地收到包立即显示画面，按接收时听者距离排队，延迟 ceil(d/16) tick，例如 96 格为 6 tick、256 格为 16 tick。该值是游戏节奏参数。播放时使用爆点定位的 `ClientLevel.playLocalSound(double,double,double,SoundEvent,SoundSource,float,float,boolean): void`，最后传 false 避免再次延迟；自有声音用 `SoundEvent.createFixedRangeEvent(ResourceLocation,float)` 配置覆盖表内听距的固定范围，资源内做低频包络，远处交给引擎位置衰减。普通 HE 保留 CBC 起音，增强层仅混低频尾音；弹幕 6 tick 内近邻余响只取最响一条，最多同时两声。延迟从收包起算，网络延时会整体后移；三字段包不承诺跨客户端逐帧同步。

| 战备 | 强度；火球 R / 环 Q / 帽高 H（格） | 持续 tick；每发新增粒子上限（火/烟/尘/星） | 近景全量 / 最远画距 / 听距（格） | 辅助反馈 |
|---|---|---|---|---|
| 500kg | 1.0；9 / 30 / 26 | 100；16/42/24/14 | 64 / 224 / 256 | 单发完整云帽，余响音量 0.45，增强震感 D=64 |
| 380mm | 0.62；4 / 15 / 10 | 38；6/13/8/5 | 48 / 160 / 224 | 每发短脉冲，余响 0.22，D=40；优先保留下一发的亮暗分界 |
| 空爆 | 0.48；3 / 10 / 0 | 22；6/6/0/12 | 48 / 144 / 192 | 星点从实际空中爆点放射，余响 0.15，D=24；子弹片不再开主爆 |
| 凝固汽油 | 0.36；2 / 0 / 4 | 65；12/14/2/4 | 40 / 112 / 144 | 贴近表面才留橙色余焰，余响 0.08，D=0；无确认主爆则交给弹药 |

这里的凝固汽油是战备的**视觉预设**；多点走向由火力计划中实际爆点自然形成。额外实体击退建议四档均为 **0**：CBC 包已同步玩家击退，另推一次会改变落点和弹幕平衡。若只需轻微受压感，用上面的相机包络。演出层不创建爆炸、放置火方块、叠加持续伤害或加载区块。

预算按实际屏占比与距离共同裁剪。过近且大幅覆盖视口时优先减少重叠烟片；近景线以外到最远画距的中点减半粒子、环降至 24 段，再往外只保留 8 个轮廓采样和一次短闪。远景粒子若受普通世界粒子生成距离限制，可在执行自身距离、粒子设置与视锥预算后由本地引擎接收实例（已核实 ParticleEngine.add(Particle): void）。超过画距仍可排队播放余响。建议全局最多 8 个完整实例、256 个新增存活粒子、每 tick 新生 32 个；最小粒子设置降为四分之一。预算以本模组新增量计，CBC 成本另计。过载先舍火星和尘，再舍旧茎柱，保留最近主爆轮廓；声音不因出视锥而被切断。

## 6. 实施验收与本地复核

先做服务端计数与仅画环的最小客户端，再接四层和声音。专服双客户端测试普通炮台 HE、战备 HE、穿透后引爆、烟幕、取消 Start、关闭地形破坏和附属自带特效；分别记录 Detonate 次数、直接来源、爆炸类、认领次数、每玩家自有包数。预期仅合格主爆每个范围内玩家收到一个自有包；同坐标两发收到两个，穿透碰撞不消费标记，取消 Start 零包。比较启用前后弹坑、实体结算和击退。用 32/96/256 格听点记录到达 tick；用不同帧率、暂停、重载、跨维确认无重复出生和残音。对 18 发 380mm 齐射记录峰值粒子数、透明过绘及帧耗 P95，分别在普通、Fabulous、目标光影包和仅粒子档截图对照。上述均为待执行验收。

复核材料：仓库的 AGENT.md、design.md、第一个 Warium 调研、CbcProjectileLauncher.java、ModPackets.java。本次以本地 Gradle 缓存中的 CBC 二进制、NeoForge universal 与带补丁的映射游戏 jar 为准；最后一个文件已用 cmp 对照本项目 build/moddev/artifacts/neoforge-21.1.225.jar，字节相同。以下命令可在仓库根目录复现关键签名与调用偏移（嵌套类名须加引号）。

```sh
C=$(find ~/.gradle/caches -name 'createbigcannons-5.11.6+mc.1.21.1.jar' | head -1)
N=$(find ~/.gradle/caches -name 'neoforge-21.1.225-universal.jar' | head -1)
M=$(find ~/.gradle/caches -name 'compiledWithNeoForge_14748777b92096e6018fad99fde826f9fc38e223_output.jar' | head -1)
cmp "$M" build/moddev/artifacts/neoforge-21.1.225.jar
P=rbasamoyai.createbigcannons
javap -p -c -classpath "$C" "$P.CreateBigCannons" "$P.munitions.ShellExplosion" \
  "$P.munitions.big_cannon.he_shell.HEShellProjectile" "$P.munitions.big_cannon.AbstractBigCannonProjectile" \
  "$P.munitions.big_cannon.smoke_shell.SmokeShellProjectile" "$P.munitions.big_cannon.smoke_shell.SmokeEmitterEntity" \
  "$P.munitions.big_cannon.shrapnel.ShrapnelShellProjectile" "$P.munitions.big_cannon.fluid_shell.FluidShellProjectile" \
  "$P.remix.CustomExplosion"'$Impl' "$P.network.CBCClientHandlers" "$P.network.ClientboundCBCExplodePacket" \
  "$P.effects.particles.explosions.ShellExplosionCloudParticle" "$P.effects.particles.smoke.ShellExplosionSmokeParticle" \
  "$P.effects.particles.explosions.BlastWaveEffectParticle" "$P.effects.particles.explosions.BlastWaveEffectParticle"'$ShellBlastProvider'
javap -p -c -classpath "$N:$M" net.minecraft.world.level.Explosion net.neoforged.neoforge.event.EventHooks \
  net.minecraft.client.renderer.LevelRenderer net.minecraft.client.renderer.RenderType net.minecraft.client.renderer.RenderStateShard
E=net.neoforged.neoforge.client.event
javap -classpath "$N:$M" "$E.RenderLevelStageEvent" "$E.RenderLevelStageEvent"'$Stage' \
  "$E.RegisterParticleProvidersEvent" "$E.ViewportEvent"'$ComputeCameraAngles' \
  'net.neoforged.neoforge.event.level.ExplosionEvent$Detonate' net.neoforged.neoforge.network.PacketDistributor
```
