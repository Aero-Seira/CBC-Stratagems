# 渲染与性能模组兼容性排查

2026-12-01，提交 `379079c44728`。测试环境为 Minecraft 1.21.1、NeoForge 21.1.225、Java 21.0.10、Create 6.0.10、Flywheel 1.0.6、Create Big Cannons 5.11.6 和 Ritchie's Projectile Library 2.1.2。各组合使用独立游戏目录。

## 组合与结果

| 组合 | 检查结果 |
| --- | --- |
| 项目前置，无额外优化模组 | 服务端 4/4 项通过 |
| Lithium 0.15.3，默认配置 | 同组 4/4 项通过 |
| C2ME NeoForge 0.3.0+alpha.0.91，默认配置 | 同组 4/4 项通过。此版本的可选 `natives_math` 模块需要更高的 Java 类文件版本，C2ME 在 Java 21 下自动关闭了它 |
| C2ME + Lithium，默认配置 | 同组 4/4 项通过。另用两个独立 JVM 验证了整段开挖后的存盘与重读 |
| Sodium 0.6.13 | 客户端实际加载了变换后的 `LevelRenderer`、爆炸特效类与引信渲染类，云层注入匹配成功 |
| Sodium 0.6.13 + Iris 1.8.12 | 相同三个类加载成功。导出的字节码确认本项目的云层包装位于 Iris 的云层阶段内 |
| Sodium + Iris + C2ME + Lithium | 四模组同装时，相同三个客户端类加载成功 |

客户端在 macOS 窗口初始化阶段超时。仅装项目前置的对照客户端也停在这里，渲染线程栈顶为 `GLFW.glfwInit`。光影组已配置 Complementary Reimagined r5.5.1，但本轮没有取得游戏帧，尚待验证光影开启、关闭时的实际画面。服务端测试覆盖功能正确性，没有测量生产服的 tick 耗时。

## 客户端：Iris 开启光影时的云层与折射

同时满足爆炸特效活跃、云开启、粒子独立缓冲为空这三个条件时，本项目会把主深度复制到私有云层缓冲，绑定它，调用原云层绘制，再把结果合回主缓冲。Sodium 单装时，0.6.13 在 `renderClouds` 方法内部替换云层绘制，保留了本项目包装的外层调用点。装入 Iris 后，这个调用位于 `beginClouds` 与 `endClouds` 之间。[ImpactCloudLayerMixin.java](../src/main/java/com/aeroseira/cbcstratagems/mixin/ImpactCloudLayerMixin.java) · [ImpactGeometry.java](../src/main/java/com/aeroseira/cbcstratagems/client/vfx/ImpactGeometry.java)

**冲突发生在绘制目标。** Iris 1.8.12 的 `MixinCloudRenderer.iris$changeProgram` 在光影管线活跃时为 Sodium 选择 `CLOUDS_SODIUM` 程序。Iris 的 `ExtendedShader` 和 `FallbackShader` 启用时会绑定光影包自己的帧缓冲。此时本项目的私有缓冲可能只保留绘制前复制的深度，后续的云遮挡判断和深度回写就可能与屏幕上的云不一致。另一路激波折射从当前读缓冲复制颜色和深度，却采用原版主目标的尺寸。光影包使用独立渲染目标时，这一假设也需要验证。[ImpactSceneCopy.java](../src/main/java/com/aeroseira/cbcstratagems/client/vfx/ImpactSceneCopy.java) · [Iris 对自定义着色器的兼容性说明](https://github.com/IrisShaders/Iris/blob/1.21.1/docs/development/compatibility/core-shaders.md)

Fabulous 还有一条独立路径。当粒子目标存在时，`ImpactGeometry.render` 在 `AFTER_LEVEL` 临时把主颜色纹理挂到粒子目标的第一个颜色附件，收尾时重新挂上原版粒子颜色纹理。替换目标或调整附件的渲染器也需要单独复核这条路径。

**优先复核场景。** 对同一视角运行 `/cbcstratagems debug impactfx fusion ~ ~ ~80`，在 Sodium 单装、Iris 关闭光影、Iris 开启光影三组中，对比前景云与染色玻璃对烟柱、弧光和激波的遮挡。再关闭云重试，以区分云层合成和激波采样。无光影时分别检查 Fancy 和 Fabulous。若实现兼容分支，应按光影包实际启用状态选择绘制路径，对开启光影的路径优先移除私有云层深度回写。

信标走原版 `BeaconRenderer`，放置炮弹的引信分别有 Flywheel 实例绘制和普通方块实体绘制路径，需单独观察。Iris 1.8.12 的发布 JAR 明确声明依赖 Sodium，且与 Embeddium 互斥。[StratagemMarkerRenderer.java](../src/main/java/com/aeroseira/cbcstratagems/client/StratagemMarkerRenderer.java) · [StrikeShellFuzeRenderer.java](../src/main/java/com/aeroseira/cbcstratagems/compat/cbc/StrikeShellFuzeRenderer.java)

## 服务端：Lithium 区段监听

普通批写逐格调用 `LevelChunkSection.setBlockState`。当待清除格覆盖区段内所有非空气方块且满足内部岩层条件时，`RockColumns.resetToAir` 会直接读入空调色板，并调用 `recalcBlockCounts`。Lithium 能在重算时重建计数，但方块变化监听器挂在逐格写入方法上。客户端同步、光照更新与 Lithium 的监听通知有不同的入口。[RockColumns.java](../src/main/java/com/aeroseira/cbcstratagems/destruction/RockColumns.java) · [Lithium 区段监听源码](https://github.com/CaffeineMC/lithium/blob/1.21.1/common/src/main/java/net/caffeinemc/mods/lithium/mixin/util/block_tracking/LevelChunkSectionMixin.java)

**复现条件关系到结论。** 0.15.3 的 NeoForge 发布包默认设置为 `mixin.util.block_tracking=false`。在隔离世界打开此选项后，探针发现石头的跟踪标志仍为零，普通写入对照也收不到通知。为单独验证本项目的写入差异，探针用 Lithium 自己的初始化方法给石头、安山岩、空气建立标志，再注册真实的 `SectionedBlockChangeTracker`。普通改块使跟踪器失效。重新订阅并跨 tick 后，经生产批写器清空 16×16×16 个方块，区段已经全空，同一跟踪器却仍报告未变化。此结果证明已工作的监听器会被整段捷径绕过。默认配置下的实体碰撞或窒息异常未获复现。

如需支持启用区段监听的整合包，可只让整段清空回到现有逐格区段写入，并补测监听通知及整 tick 耗时。取消全部批写会扩大性能影响。

## 服务端：C2ME 的区块加载和存盘

**地形破坏和弹道验证有不同的读块行为。** 破坏管理器在服务端 tick 推进，优先用 `getChunkNow` 取得已就绪区块。工作线程用冻结的调色板、数值和形状快照生成计划。四项回归覆盖常规爆炸与核爆的未加载边界、抗性核坑整段清空，以及高度图和光照。另在 C2ME + Lithium 下先保存整段石头，经生产批写器清空 4,096 格并关闭服务端，再启动新 JVM，从同一存档读回全空气区段、相邻绿宝石标记和正确的柱顶高度。[BlastBlocks.java](../src/main/java/com/aeroseira/cbcstratagems/destruction/BlastBlocks.java) · [CraterPlanner.java](../src/main/java/com/aeroseira/cbcstratagems/destruction/CraterPlanner.java)

**弹道遮挡采样会同步取块。** 在最东侧已加载区块的东边界内 1.5 格设定目标，调用 `resolveFirePath`，固定方位 90°、水平偏移 24 格。同装 C2ME + Lithium 时，东侧相邻区块的 `getChunkNow` 从空变为可用，变化发生在方法返回前。采样逐点调用 `level.getBlockState`，自动选向还会检查多条候选射线。冷区块上的 tick 延迟取决于加载与生成负载，本轮没有量化。若产品要求打击不得主动载入地形，应为缺块候选定义跳过或延期的行为；直接当作空气会允许穿过未知遮挡。[StratagemEnvironment.java](../src/main/java/com/aeroseira/cbcstratagems/stratagem/StratagemEnvironment.java) · [StratagemMarkerEntity.java](../src/main/java/com/aeroseira/cbcstratagems/entity/StratagemMarkerEntity.java)

### 复跑现有四项回归

按待测组合把对应的 NeoForge 发布 JAR 放入隔离检出的 `build/gameTestServer/mods/`，使用全新测试世界和默认配置执行：

```sh
./gradlew runGameTestServer -PcbcGameTestFilter=unloadedBoundary,unloadedChunksStayAbsent,resistantCraterAndExposedFinish,plasmaUpdatesHeightmapsAndLight
```

每组应在启动日志中核对实际模组清单，结尾为 `All 4 required tests passed`。跨进程读档、固定弹道和区段监听使用本次排查的临时探针，未加入发布 JAR。

测试版本：[Sodium](https://modrinth.com/mod/sodium/version/Pb3OXVqC) · [Iris](https://modrinth.com/mod/iris/version/t3ruzodq) · [C2ME NeoForge](https://modrinth.com/mod/c2me-neoforge/version/9iPiN34N) · [Lithium](https://modrinth.com/mod/lithium/version/RXHf27Wv)。

## 阶段 1–2 · B 组服务端优化模组排查与修复（2026-12-01）

在前述初查基础上，补充拉取并验证了 **ScalableLux** `0.1.0.1+neoforge.1cb1e91`（[j10HNoNf](https://modrinth.com/mod/scalablelux/version/j10HNoNf)）、**FerriteCore** `7.0.3-neoforge`（[x7kQWVju](https://modrinth.com/mod/ferrite-core/version/x7kQWVju)）、**ModernFix** `5.28.0+mc1.21.1`（[bxqTIGhS](https://modrinth.com/mod/modernfix/version/bxqTIGhS)）及 **ServerCore** `1.5.19+1.21.1`（[6N9hXiRa](https://modrinth.com/mod/servercore/version/6N9hXiRa)），并落地了三项服务端兼容修复：

1. **ScalableLux 天光源表空指针（P0，已修复）**：ScalableLux 的 `ChunkAccessMixin.nullSources` 会将 `LevelChunk#skyLightSources` 置为 `null`，原 `RockColumns.commit` 与 `updateColumn` 解引用该表导致地形批写中途 NPE（修复前 ScalableLux 单装与五模组同装均为 2/6）。现当 `skyLightSources == null` 时跳过天光源表并关闭 `directSky` 捷径，逐格调用 `lights.checkBlock(pos)`，保留全部原版高度图与区段状态通知。
2. **Lithium 可选区段监听（P1，已修复）**：`RockColumns` 新增惰性反射助手 `LithiumListener`，仅在区段实例实际实现 `net.caffeinemc.mods.lithium.common.block.BlockListeningSection`（即开启 `mixin.util.block_tracking=true`）时跳过 `resetToAir`，走既有加锁逐格写入；未装或默认配置仍走 `resetToAir` 零额外开销。
3. **C2ME 未加载边界防同步加载（P1，已修复）**：`StratagemEnvironment` 新增 `loadedBetween` 区块边界遍历与只读 `LoadedBlocks`（`BlockGetter`）包装，采样与碰撞箱查询均仅使用 `getChunkNow`；自动选向跳过未加载候选，固定方向或全候选跨未加载区块时在 `StratagemMarkerEntity` 拒发并提示 `message.cbc_stratagems.strike.unloaded_area`，实际开火阶段亦做二次校验。

**修复后实测结果**：
- **FerriteCore**（59,813/59,813 状态均保持精确 `BlockState.class`）、**ModernFix**（数据包运行期重载正常）、**ServerCore**（活动地面寻路刷新正常）单装均 6/6 通过。
- **ScalableLux 单装**、**Lithium 默认配置**、**C2ME 单装**、**五模组同装（Lithium + C2ME + ScalableLux + FerriteCore + ModernFix）** 均通过 8/8 定向回归（含新增 `clearedSectionRelights` 与未加载边界回归）；开启 `mixin.util.block_tracking=true` 的 Lithium 监听探针通过 1/1。
- 石层裂变耗时基准：纯前置 P95 / max 为 `28.018 / 28.026 ms`，五模组同装为 `28.045 / 28.046 ms`。

## 阶段 3 · A 组发布包复验与修复（2026-12-01）

Minecraft 1.21.1、NeoForge 21.1.225、Flywheel 1.0.6、Java 21。按 Modrinth 的游戏版本和加载器筛选，Sodium、Iris 使用指定版本，其余使用查询时最新稳定发布版。六个 JAR 均核对了 Modrinth SHA-512，原件和隔离运行目录在 `/tmp/cbc-compat-cache/group-a/`。

| 模组 | 发布版本 | Modrinth |
|---|---|---|
| Sodium | mc1.21.1-0.6.13-neoforge | [Pb3OXVqC](https://modrinth.com/mod/sodium/version/Pb3OXVqC) |
| Iris | 1.8.12+1.21.1-neoforge | [t3ruzodq](https://modrinth.com/mod/iris/version/t3ruzodq) |
| Colorwheel | 1.3.2+mc1.21.1（NeoForge） | [lV874ox8](https://modrinth.com/mod/colorwheel/version/lV874ox8) |
| ImmediatelyFast | 1.6.15+1.21.1-neoforge | [EJzmEPZV](https://modrinth.com/mod/immediatelyfast/version/EJzmEPZV) |
| Entity Culling | 1.12.2（NeoForge，mc1.21.1） | [8uamSG2K](https://modrinth.com/mod/entityculling/version/8uamSG2K) |
| Distant Horizons | 3.3.3-1.21.1（Fabric / NeoForge 共用包） | [9w34y8ai](https://modrinth.com/mod/distanthorizons/version/9w34y8ai) |

### 已修复的路径

**Iris 的云与场景采样。** 对发布类执行 `javap -p -c`，`net.irisshaders.iris.api.v0.IrisApi.getInstance(): IrisApi` 提供两个无参布尔方法 `isShaderPackInUse()` 和 `isRenderingShadowPass()`。后者读取 `ShadowRenderingState`。Sodium 云调用仍经过本项目的外层包装。Iris 在 LevelRenderer 云调用周围设置 `WorldRenderingPhase.CLOUDS`，`MixinCloudRenderer` 选择 `CLOUDS_SODIUM`，`ExtendedShader` 和 `FallbackShader` 均有绑定管线 FBO 的路径。原私有云目标可能没有收到实际云像素，随后回写该目标的深度会覆盖主深度。Iris 自身的 ShadowRenderer 单独绘制地形、实体和方块实体，核查中未见它递归调用整个 renderLevel 或原版 renderClouds，亦未复现阴影重复绘制。

新增客户端 `IrisCompat`，首次使用时解析可选 API，之后逐 pass 查询。阴影直接跳过自定义绘制，云回调仍调用原方法一次。光影开启时在 AFTER_WEATHER 绘制一次，绕过私有云 FBO、深度回写和 Fabulous 的粒子颜色附件替换，并恢复进入时的深度写掩码。三个核心着色器复用已有分支：`impact_cloud` 关闭世界深度接触淡化，`impact_optical` 与其他特效关闭私有前景采样，`impact_shockwave` 以 HasScene=0 保留波沿，关闭折射。光影关闭时仍按原 Fancy 或 Fabulous 阶段绘制。未增加可选模组依赖。[IrisCompat](../src/main/java/com/aeroseira/cbcstratagems/client/vfx/IrisCompat.java) · [ImpactGeometry](../src/main/java/com/aeroseira/cbcstratagems/client/vfx/ImpactGeometry.java)

**帧缓冲读取。** 原实现从当前 READ_FRAMEBUFFER 复制，却以主目标尺寸分配和读取，并用绘制目标的采样数判断读取是否安全。现在按当前分支传入已知读源（Fancy 主目标或 Fabulous 粒子目标），在复制深度和颜色前分别核对读写绑定、尺寸、完整性及采样缓冲数。只有匹配的单采样目标才执行复制，纹理绑定仍在 finally 中恢复。Fabulous 收尾时重新绑定粒子 FBO 再恢复其颜色纹理。[ImpactSceneCopy](../src/main/java/com/aeroseira/cbcstratagems/client/vfx/ImpactSceneCopy.java)

**光柱上端的视锥误剔除。** 工作区原有实现已重写 getBoundingBoxForCulling，但竖直方向上下各扩 128 格，镜头只见上半段时裁剪盒可能完全在视锥外。现与 BeaconRenderer 共用高度常量，向上扩 256 格，水平保留一格余量，碰撞盒和原距离门槛保持原值。Entity Culling 的 EntityCullingModBase 将 NMSCullingHelper.getCullingBox 写入 Cullable 缓存，对此实体实际调用 getBoundingBoxForCulling。CullTask 检查动态白名单和盒的三轴尺寸，任一轴超过默认 hitboxLimit=50 就清除遮挡标记。默认配置下旧盒的总高也已超过 50，因此已证实的缺陷在视锥裁剪；墙后露出的上端无需再加类型白名单。方块实体走调度器、shouldRenderOffScreen 与渲染盒，引信的盒已按朝向扩出一格。[标记实体](../src/main/java/com/aeroseira/cbcstratagems/entity/StratagemMarkerEntity.java) · [光柱绘制](../src/main/java/com/aeroseira/cbcstratagems/client/StratagemMarkerRenderer.java)

### 其余逐模组检查

- **Sodium、Colorwheel 与引信。** Sodium 的 CloudRenderer 和本项目外层云包装可同时变换。Colorwheel 发布清单要求 Iris ≥1.8.0，接受 Flywheel [1.0.0, 2.0.0)，含实例化和 indirect 后端。StrikeShellFuzeRenderer 的普通绘制检查 hasFuze 和 supportsVisualization；有可视化后端时交给 FuzedBlockVisual 的 ORIENTED 实例，否则走 CachedBuffers.partial 的 cutout 绘制。两条代码路径均保留。探针加载了 Visual、Colorwheel 后端、Iris 云和阴影相关类，尚需进游戏观察实际后端选择与模型方向。[引信渲染器](../src/main/java/com/aeroseira/cbcstratagems/compat/cbc/StrikeShellFuzeRenderer.java)
- **ImmediatelyFast。** NeoForge MixinGuiLayerManager 在开启 HUD batching 时调用 GuiGraphics.flush，兼容 MixinFramebuffer 和 MixinRenderSystem 在 HUD 批处理活动时可调用 tryForceDrawHudBuffers。输入与标记 HUD 从 RenderGuiEvent.Post 走 GuiGraphics。发布包无直接针对 BeaconRenderer 的类引用。世界特效的 MultiBufferSource.immediate 会转入被替换的 immediateWithBuffers，默认返回 BatchableBufferSource，其 endBatch(RenderType) 和 endBatch() 保留显式提交。本项目在场景复制前提交粒子与光晕。在这些入口未发现需要专设 ImmediatelyFast 分支的冲突；HUD 顺序、混合结果与 GL 错误仍需图形帧检验。
- **DH 服务端同步。** NeoforgeServerProxy 监听 ChunkEvent.Load。MixinChunkMap 在保存返回处进入 onChunkSave，检查保存成功、区块已清除脏标记、光照就绪等条件，再调用 ServerApi.serverChunkSaveEvent → SharedApi.applyChunkUpdate。RockColumns 的逐格写及 resetToAir 都会 setUnsaved(true)，并对变化格调用 ServerChunkCache.blockChanged。前者通向保存后的 LOD 更新，后者负责原版追踪客户端的区段同步。DH 的 NeoForge MixinClientPacketListener 只处理登录和清理，发布包未引用 ClientboundSectionBlocksUpdatePacket。客户端代理另监听左右键交互。仅客户端安装 DH、远端服务器无 DH 的即时刷新尚未实测。[RockColumns](../src/main/java/com/aeroseira/cbcstratagems/destruction/RockColumns.java)
- **DH 客户端阶段。** MixinLevelRenderer 在 solid 层调用 renderLods，在 translucent 层调用 renderDeferredLodsForShaders。DH 有独立的 GlDhDepthTexture，其 AFTER_LEVEL 监听读取当前绘制 FBO 并记录 finalLevelFrameBufferId。本项目的 AFTER_PARTICLES 准备云事件，AFTER_WEATHER 或 Fabulous 的 AFTER_LEVEL 执行绘制。所查阶段无直接注入冲突。远景山脊的像素级遮挡仍需实机确认。

### 验证记录

| 检查 | 结果 |
|---|---|
| 构建 | 隔离副本执行 clean build（四项定向 GameTest）；最终源码执行 `./gradlew test compileJava compileTestJava jar --no-daemon` |
| JUnit | 50/50 通过，包括光影实时切换、阴影优先、API 缺失及不兼容、只见光柱顶部、读写 FBO 不同与多采样边界 |
| 客户端变换 | 分别启动 Sodium、Sodium+Iris、Sodium+Iris+Colorwheel、ImmediatelyFast、Entity Culling、DH、六模组同装。七组各加载 14 个公共目标，包括题列六个类、两个 HUD、引信 Visual、渲染调度器和缓冲类；同装另加载八个模组目标。使用正式 ModLauncher 和 Mixin，在客户端 Main 入口执行 Class.forName(name, false, loader) 后退出。目标类变换均成功；类静态初始化、着色器编译和出帧另需桌面环境 |
| 定向 GameTest | 无 DH 的未加载边界、核坑整段清空、高度图与光照等 4/4 通过。DH 3.3.3 的 AbstractModInitializer_neoforge 在启动时把 GameTestServer 强转为 DedicatedServer，测试世界初始化失败 |
| DH 普通专用服 | 绑定回环地址，在隔离平坦世界建 32×16×32 石台、保存，执行 `cbcstratagems debug blast fission 8 15 8`。命令探针确认 (8,15,8) 从石头变为空气。再次保存后，主世界 SQLite 的 FullData(DetailLevel=0,PosX=0,PosZ=0) 的 DataChecksum 从 1149152571 变为 −1151602091，Data 的 SHA-256 前缀从 ada94a83e71a63bd 变为 1c723983bc2afd5d。父级 1 至 6 的数据也更新。此结果覆盖开坑后的服务端 LOD 持久化，客户端接收和显示留待桌面复核 |
| 隔离检查 | src 下 compat/cbc/ 外的 CBC 导入为零。发布模组、探针、隔离世界和 SQLite 快照均置于仓库外，未修改构建依赖 |

### 实机图形复核清单

1. 固定视点与云高，用 `/cbcstratagems debug impactfx fusion ~ ~ ~80` 对照仅前置、Sodium、Iris 关闭光影三组。Fancy 和 Fabulous 各测一次，切换云、调整窗口、按 F3+T，检查前景云、染色玻璃、烟柱、弧光、折射和边缘闪光。
2. 同位置开启光影并启用阴影，再热切回关闭。开启时应看见烟、光晕和无折射波沿，观察前景遮挡、影图中多余的爆炸轮廓、重复绘制或黑屏；关闭后应恢复折射。在 Colorwheel 有效后端和 Flywheel 回退模式分别观察不同朝向的有引信、无引信炮弹。
3. 打开 Entity Culling，将标记基部留在画面外，只看 128 格以上的光柱，再移到墙后观察露出墙顶的部分。移动镜头越过视锥边缘，检查光柱是否突然整根消失。记录偏离默认的 hitboxLimit。
4. 打开 ImmediatelyFast 的 HUD batching，同时显示方向输入、目标倒计时和爆炸闪光；连续触发两次特效，确认文字层序、光柱、粒子和下一帧透明物体的混合与遮挡。
5. 在隔离存档先让 DH 缓存完整地形，再触发地形破坏命令 `/cbcstratagems debug blast fission ~ ~ ~`。保存后退到原版视距外，观察核坑，返回近景再退远并重连。分别检查两端都装 DH、仅客户端安装 DH 两种情况。最后在远景山脊前后对照云团与波沿遮挡。
