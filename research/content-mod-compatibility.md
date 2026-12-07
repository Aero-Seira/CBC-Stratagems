# C 组 · 领地保护与内容模组兼容性

测试基线为 Minecraft 1.21.1、NeoForge 21.1.225、CBC 5.11.6、Create 6.0.10 与 Java 21。测试服、下载元数据、发布包、字节码、探针源码与控制台日志均位于 `/tmp/cbc-compat-cache/group-c/`。

## 测试版本

| 模组 | 版本 | 来源 |
|---|---|---|
| FTB Chunks | 2101.1.24 | [FTB Maven](https://maven.ftb.dev/releases/dev/ftb/mods/ftb-chunks-neoforge/2101.1.24/ftb-chunks-neoforge-2101.1.24.jar) |
| FTB Library | 2101.1.40 | [FTB Maven](https://maven.ftb.dev/releases/dev/ftb/mods/ftb-library-neoforge/2101.1.40/ftb-library-neoforge-2101.1.40.jar) |
| FTB Teams | 2101.1.12 | [FTB Maven](https://maven.ftb.dev/releases/dev/ftb/mods/ftb-teams-neoforge/2101.1.12/ftb-teams-neoforge-2101.1.12.jar) |
| Architectury API | 13.0.12+neoforge | [Modrinth · release](https://modrinth.com/version/xGfBrBzj) |
| Applied Energistics 2 | 19.2.20 | [Modrinth · release](https://modrinth.com/version/7Ac6mXbf) |
| GuideME | 21.1.22 | [Modrinth · release](https://modrinth.com/version/QeYKsstN) |
| Biomes O’ Plenty | 21.1.0.14 | [Modrinth · beta](https://modrinth.com/version/BtZKRp69) |
| TerraBlender | 4.1.0.8 | [Modrinth · beta](https://modrinth.com/version/6e8GCrLb) |
| GlitchCore | 2.1.0.2 | [Modrinth · beta](https://modrinth.com/version/S2TfWrZR) |
| Shoulder Surfing Reloaded | 1.21.1-5.3.1+neoforge | [Modrinth · release](https://modrinth.com/version/ESA9aXtk) |
| JEI | 19.21.2.313 | [Modrinth · beta](https://modrinth.com/version/zRGLFYRx) |
| CBC Enchanced Shells | 1.5.1 | [Modrinth · release](https://modrinth.com/version/2gH1rhIf) |

Modrinth JAR 均比对了发布页 SHA-512。JEI 19.64.0.455 的清单要求 NeoForge ≥21.1.238，在本项目的 21.1.225 上被加载器拒绝，后续验证使用表中的 19.21.2.313。FTB 的三个 JAR 从官方 Maven 获取，逐个比对了 Maven SHA-1。FTB Chunks 服务端加载三个必需前置。AE2 同时加载 GuideME。[JEI 19.64.0.455](https://modrinth.com/version/iv3KiVkE)

## 领地防爆

FTB Chunks 2101.1.24 通过 Architectury 注册爆炸 `DETONATE` 监听。服务端的 `FTBChunks.explosionDetonate` 复制候选位置、清空原列表，再按维度和区块调用 `ClaimedChunkImpl.allowExplosions()`，把允许破坏的位置写回。该路径还读取全局保护开关和无来源爆炸设置。本轮保留默认配置，并在每次创建领地后断言 `allowExplosions() == false`。方块破坏事件 `BreakEvent` 面向玩家挖掘，不能代替这条爆炸路径。字节码见缓存中的 `ftb.bytecode`。

修复前，在**未认领**测试地形连续触发四档打击，直到所有延时任务结束，标准事件计数为 Start 0、Detonate 0。源码中的普通写入和区段批写均缺少领地过滤。这项基线验证没有对旧版已认领区块执行破坏。修复后，相同的事件探针记录 Start 4、Detonate 88。两次运行的随机世界坐标不同，区块探测总数不作为固定断言。

调度入口现在先发布 `ExplosionEvent.Start`。取消时立即结束，实体伤害、着火、爆坑、特效包及延时任务均跳过。真正准备编辑区块时，将一个代表点交给 `EventHooks.onExplosionDetonate`，按当前爆炸实例缓存允许或拒绝的结果。普通清除和替换在生成掉落或写世界前检查，区段批写在入队前检查。边界形状通知按接收位置检查。热闪点火、EMP、树冠和弱区表土复用这些入口。爆炸的直接来源和中心沿用原上下文。

该缓存适用于以整个区块为单位的方块保护。一块内按高度、单方块或具体方块类型选择性过滤的监听器需要更细的探测粒度。延时波沿用首次访问该区块的判定。Start 的取消覆盖实体；本次 Detonate 代表点探测只提交方块。

### 真实认领区块矩阵

每行各用两个独立的 GameTest 服务端进程。半径倍率 0.5，爆心分别在边界两侧相邻格，直接来源为服务端实体。两侧放置相同的 11 个样本。每次均等到破坏任务队列清空后才断言。日志文件在 `server/`，文件名中的 `false` 表示领地外起爆。

| 预设 | 领地外起爆 | 领地内起爆 | 外爆 / 内爆的附近掉落栈 |
|---|---|---|---|
| 380mm | 内侧保留、外侧清空 | 内侧保留 | 1 / 0 |
| 500kg | 内侧保留、外侧清空 | 内侧保留 | 2 / 0 |
| 裂变 | 内侧保留、外侧清空 | 内侧保留 | 0 / 0 |
| 聚变 | 内侧保留、外侧清空 | 内侧保留 | 0 / 0 |

## 机器、线缆与自然地形

- AE2 样本包括装有 1k 存储元件的 ME 驱动器、控制器、合成单元、能源元件，以及通过 AE2 API 放置的 Fluix 玻璃线缆。五类实时方块实体均使 `RockColumns.simple` 返回 false。领地外起爆后外侧位置为空气且方块实体查询为空。测试覆盖多方块组件，未组装完整的合成 CPU。
- 独立服务端进程重读四次外爆留下的区块，检查认领侧驱动器与槽位中的 1k 存储元件，并逐处确认领地外已清除的驱动器没有重新出现。日志为 `server/RELOADfalse.log`。
- BOP 边界样本包括冷杉原木、冷杉树叶、白砂岩、橙沙及起源草方块。BOP 在 `c:sandstone/blocks` 中登记白砂岩，但原地质分类没有读取该标签。现将标签内无方块实体的模组砂岩纳入岩层和热变质判断。快速整段清空保留原有资格检查。日志中同时断言白砂岩属于自然地质。
- `CanopySweep` 按方块标签或植被类型选择树冠，`IgnitionTerrain` 保留原始区段与实时匹配检查，`StratagemEnvironment` 通过高度图、空气与碰撞形状判断地形。模组命名空间触发的刷新或保守回退不等于免疫破坏。

另建跨边界的 80 格长地形，五个连续区块归同一禁爆领地。两侧铺 BOP 白砂岩及白沙，间隔布置冷杉树冠、木板和红石灯。0.25 倍半径下，500kg、裂变、聚变分别执行一次。每次检查认领侧 2,000 个位置的方块类型，包含地面上方的空气，全部保持原样。外侧白沙分别有 34、127、155 格发生变化，白砂岩为 29、105、125 格，冷杉树冠为 15、45、55 格。三份日志为 `server/*LAND.log`。这些计数涵盖移除和材质转换。

## 客户端与 CBC 附属

Shoulder Surfing 的相机 Mixin 写入第三人称渲染偏移和旋转，GameRenderer Mixin 处理拾取射线及可配置的基础 FOV。战备 WASD 捕获读取按键边沿和移动输入事件，全屏闪光走 HUD，冲击衰减及激波几何读取渲染事件中的相机位置和旋转。启动真实 NeoForge 客户端变换链，在 GLFW 初始化前加载 Camera、GameRenderer、KeyboardInput、战备输入、ImpactFeedback、ImpactGeometry 以及 JEI ItemStackHelper。日志为 `client-addon/console.log`，反汇编在 `shoulder.bytecode` 和 `jei.bytecode`。

JEI 的物品帮助类把 UID 处理交给 StackHelper。使用真实注册物、默认子类型解释器集合与 JEI 配置，在隔离 GameTest 中检查七种物品的 UID 各异、成分有效、可见性标签及标签枚举，许可证携带绑定的战备组件。四种炮弹各有三个物品标签，终端一个，装置和许可证均为零。本模组没有为这些物品注册独立 JEI 配方类别。证据在 `server/CHECKSfalse.log`。完整客户端配方管理器与 GUI 仍需桌面验证。

CBC Enchanced Shells 1.5.1 的发布清单声明 CBC ≥5.11.4。运行时目录包含 `cbc_enhanced_shells:he_shell_mk1`，以该 ID 替换内置调试战备中的弹种后，定义解码和服务端校验通过，发射器返回 SUCCESS。服务端加载两项弹道 Mixin，客户端探针额外加载命中特效处理器与备用命中特效目标，共覆盖四项 CBC Mixin。覆盖的附属样本为 HE Mk.I。

## 构建与性能证据

工作区执行 `./gradlew test compileJava compileTestJava jar --no-daemon --offline`，50 项 JUnit 全部通过。新增 GameTest 分别验证四档 Start 取消后的实体、方块与队列，以及普通写入和批写共享同一份区块许可。定向执行两项新增回归、整段重照明、浅埋裂变和外圈上层平台，5/5 通过。光照夹具现在构造真实 Explosion。兼容包外 CBC 导入数为零，生产构建未引入 C 组依赖。

完整套件按批次覆盖了全部 107 项。首次未筛选构建发现旧光照夹具传入空 Explosion，另有浅埋覆土及外圈平台断言失败。光照夹具修正后，这三项定向通过。第二次未筛选运行前 93 项通过，运行器停在下一批开始处，控制台持续输出相同进度，随后结束该进程。从干净世界对剩余 14 项执行 `clean build`，14/14 通过。两段日志分别为 `full-build-final.log`、`clean-build-remaining.log`。没有取得同一次未筛选运行的成功退出记录。最终的砂岩回归同时核对硬底分类、强热玻璃化及弱区剥蚀停止位置；安装 BOP 时自动选择白砂岩。

在同装 FTB、AE2、BOP 和附属弹药的独立测试服，以改动前后的生产类各运行一次仓库基准。石质裂变的整 tick p95 从 28.048 ms 到 28.024 ms，最大值从 28.130 ms 到 28.026 ms。常规打击 40 tick 的 p95 从 11.173 ms 到 10.904 ms，500kg 所在 tick 从 52.086 ms 到 37.030 ms。两次常规峰值均超过仓库的 35 ms 门槛。本组记录了加载模组、地形及机器条件下的采样；两次启动的随机世界、半径和 JVM 预热状态会影响峰值。日志为 `server/BASEfalse.log`、`server/FINALfalse.log`。

同一模组组合另用四次 500kg 打击预热，待任务队列清空后运行原 `barrageLatency` 的全部断言。改动前后整 tick 峰值分别为 13.772 / 16.666 ms，p95 为 3.450 / 5.771 ms，两者都在 35 ms 内，工作均在第 18 tick 结束。该结果说明预热后的这批样本通过门槛；单组采样无法确定几毫秒差异的来源。日志为 `server/WARMBASEfalse.log`、`server/WARMFINALfalse.log`。

## 桌面复核

1. 左右切换肩射镜头并贴墙收缩相机，按住装置输入方向序列，松开后验证移动恢复。对照屏幕准星、实际拾取点和激波中心。
2. 切换肩射 FOV 覆盖并在同一位置观察 FOV 脉冲和全屏闪光。在设置界面与 JEI 搜索框获得焦点时检查 WASD 行为。
3. 在 JEI 搜索四种炮弹、装置、已绑定许可证及终端，打开配方与用途页，查看引信、曳光变体及物品提示。
