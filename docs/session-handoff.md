# CBC-Stratagems 会话交接记录

> 本文件仅记录**当前工作区动态状态与下一次会话的即时切入点**。
> - 架构与技术规范：[`design.md`](../design.md)
> - 代码地图、v0.2.0 开发计划与验收清单：[`docs/implementation-plan.md`](implementation-plan.md)
> - 开发红线与协作规则：[`AGENT.md`](../AGENT.md)

---

## 抵达提示与远距弹体（2026-12-07，协议 29）

入场双击在 00:00 起播。00:01 使用上一声的 1.12 倍音高；已观察到的标记收到事件 64 后当 tick 离开客户端时仍只播一次双击，保留尾音。冷却三声与就绪的事件音量分别为 0.22、0.55。具体秒数与入场音量见 `design.md` §4.4。

三条抵达录音均使用中心 1700 Hz、带宽 2 个八度、增益 +4.5 dB 的钟形均衡，再按编解码后的采样峰值调整增益。每条均为 104018 个采样（2.358685 秒）、单声道 44.1 kHz Vorbis。下表按整段浮点 PCM 的 FFT 能量计算 900–3200 Hz 频带 RMS，增量相对于旧音档，未计入事件音量。

| 变体 | 解码峰值（dBFS） | 900–3200 Hz RMS 增量（dB） | 低于 200 Hz 的能量占比 |
| --- | ---: | ---: | ---: |
| `stratagem_inbound_1` | −1.598 | +3.25 | 75.6% |
| `stratagem_inbound_1_2` | −1.573 | +3.25 | 77.9% |
| `stratagem_inbound_1_3` | −1.533 | +1.23 | 70.3% |

默认视距倍率下，CBC 炮弹距离剔除半径为 640 格，飞行信标为 256 格；九种自有炮弹与信标的服务端跟踪范围分别为 64、16 区块。炮弹渲染包围盒涵盖模型余量与前后一 tick 的位移。

独立 `runClient` 测试世界启用重建的覆盖包。向客户端标记提供不同剩余刻数，声音引擎在测试第 25、45、65、85 tick 分别播放三声倒数与抵达音；冷却三声和就绪音同 tick 播放。第二个标记第 120 tick 以 20 tick 起步，第 140 tick 收到事件 64 并移除，只观察到一次抵达音。实际音源的音高与事件音量均与 §4.4 一致。客户端还在 1.0 视距倍率下对自有重弹、120mm、扫射弹和 CBC 原生流体弹、HE 弹验证了 550/700 格分界及双向运动包围盒。

两棵资源树、发行 JAR 和覆盖 ZIP 的 55 事件清单与全部 128 个 Ogg 已逐字节核对。Java 21 的未筛选 `./gradlew --offline clean test build runGameTestServer` 通过 123/123 项 JUnit 和 149/149 项 GameTest，Python 通过 9/9。先前两次弹幕耗时用例分别测得 35.494、37.156 ms，最终全量运行的最慢一 tick 为 22.543 ms（阈值 35 ms）。客户端与服务端日志均无本次混入的应用或映射警告。133 条 CBC 直接导入均位于兼容包，`git diff --check` 通过。

- JAR SHA-256 `ab60c0854c06d516cc9e4b930f44c68b65f0759358882645f99b36de38a80c3f`
- 覆盖 ZIP SHA-256 `436116bf9b2bc684c4d603727df2b96bfbd2be89734d87eee4eb9bb177379d02`

客户端手验：在同一地点分别呼叫轨道炮与带飞鹰引擎音的空袭，对照 HUD 末四秒与抵达标签试听，再等冷却自然结束。将实体距离设为 100%，用旁观视角跟随 512 格高的弹道，在画面边缘观察无曳光弹、扫射弹，并观察另一名玩家投掷的满蓄力信标。

## 正式战备与创造模式（2026-12-07，协议 29）

发行数据包含 12 个战备，11 个采用 HD2 时序，撕裂者沿用 HD1。轨道精准、120mm、地狱火与撕裂者采用新 ID，飞鹰的单次冷却按基础补给时间与使用次数换算。来源存档按只读方式导出，编辑器测试草稿未收录。名称、刻数和注册 ID 见[设计文档 §1.1](../design.md#11-统一时间线模型fire_planvolleys)。升级世界会继续按原 ID 读取已有许可证、解锁记录与禁用列表。

`gameplay.creativeNoCooldown` 和 `gameplay.creativeAllUnlocked` 均默认开启。服务端在模式切换时按目标模式发包，配置重载时按各在线玩家的实际能力发包。生存截止时间照常流逝，创造期间主动使用许可证或执行解锁命令仍可取得持久解锁。定义同步携带活动与禁用条目，HUD 与已打开的终端随目录更新。

Java 21 的 JUnit 通过 121/121，指定带 libvorbis 的 FFmpeg 后 Python 测试通过 9/9。主机重新打开 JAR，核对 12 个资源的原始火力计划、图标路径、指令、刻数和双语名称。服务端定义校验错误与指令前缀冲突均为 0。131 条 CBC 直接导入全部位于兼容包内。NeoForge 21.1.225 的 FakePlayer 自带空操作连接，GameTest 在其连接上捕获模式切换和配置重载的真实出站包。

未筛选的 clean build 通过 147/148 个 GameTest，唯一超出耗时阈值的用例为 `barrageLatency`，测得 43.867 ms（上限 35 ms），单项复测为 35.225 ms。随后在新测试世界执行定向 clean build，完整的六组发行回归、协议检查和该性能用例共 41/41 通过，最慢弹幕 tick 为 31.225 ms。最后在相同发行构建上独立执行未筛选的 `./gradlew --offline runGameTestServer`，148/148 全部通过，弹幕最慢 tick 为 31.149 ms。发行 JAR 的 SHA-256 为 `6fcd4f47783592be138137ccd034d57c2095d5b03136d1c4f596fe28fa31aa99`。

客户端手验使用独立测试世界。让生存玩家取得一个许可证并触发冷却，切换创造确认 HUD 与终端显示全部活动战备就绪，再切回生存核对剩余秒数。让另一名玩家在终端启用或导入自定义战备，观察已打开的终端与呼叫列表。分别切换两个服务端配置并重载，核对中英文提示和冷却音。

## 军绿 120mm 高爆弹（2026-12-07，协议 28）

`cbc_stratagems:he_shell_120mm` 可从创造栏或战备编辑器选择。军绿色覆盖弹身和顶部，侧面钢圈与底部铜带沿用 CBC 配色。默认引信座位于弹头，数据包可切换至弹底。从 CBC 火炮发射时自动使用 120mm 爆炸音，战备可用 `explosion_sound` 覆盖。内置调试弹幕仍引用 CBC 原生 HE。

在两个独立的 `runClient` 进程中分别启用 Flywheel 实例化和普通方块实体渲染器。每张全景从左到右为直立裸弹、直立带头部引信、水平带引信，每组原生 HE 在左、军绿色在右。物品实际烘焙模型的头部引信伸至 Y = 17/16，将临时测试属性改为底部引信时伸至 Y = −1/16。实际客户端声音引擎在三次起爆中依次收到一次 `impact_120mm`、一次指定的 `impact_railcannon` 和一次原生 `shell_explosion`。[Flywheel 并排实景](../run/verification/he-shell-120mm/placed-pairs.png) · [普通渲染器并排实景](../run/verification/he-shell-120mm/placed-pairs-ber.png) · [头部引信与手持特写](../run/verification/he-shell-120mm/head-fuze-in-hand.png) · [客户端声音与模型测量](../run/verification/he-shell-120mm/client-events.txt)

Java 21 的最后一次全量 `./gradlew --offline clean test build` 通过 117/117 项 JUnit 和 146/147 项 GameTest。唯一失败项 `variedMountainLatency` 测得最慢整 tick 39.345 ms，随后与本弹、原生 HE 和地表切削用例一起复测，7/7 通过，山地最慢 tick 为 28.046 ms。此前全量运行曾触发的 `barrageLatency` 和 `sustainedShoulderAndFragileBand` 在最后一次全量运行均通过。指定 FFmpeg 的 Python 测试通过 9/9。两棵资源树、发行 JAR 和覆盖 ZIP 的 55 个事件清单与 128 个 Ogg 均逐字节相同。131 条 CBC 直接导入全部位于 `compat/cbc/`。发行 JAR 的 SHA-256 为 `e9817a611a608d930f75b2abd12c96d4f862f3254527f76cdbd62d4b622ace69`。

## 纯 HD2 火力音效（2026-12-07，协议 27）

120 mm、380 mm、500 kg 各有三条纯 HD2 主爆录音。集束子爆使用六条三层变体，轨道空爆主爆使用三条六层变体。四条空爆来袭录音都取自第一步的随机组，裁去开头 800 ms，以 5 ms 淡入。解码后 20 ms RMS 峰在触发后 1.45–1.51 秒，内置战备和省略偏移的自定义配置都提前 32 tick 播放。逐文件的 WEM 选轨见[发行包映射表](../resourcepacks/cbc_stratagems_hd2_audio_override/README.md)。

编辑器的「接近音效」与「爆炸音效」列出双语字幕，仍可按完整 ID 搜索。重制前的 11 条录音按原字节保存在 `impact_heavy_synth`、`impact_super_heavy_silo`、`impact_airburst_legacy`、`impact_cluster_bomblet_legacy` 四个独立事件中。默认运行 `tools/generate_impact_audio.py` 会重建 `impact_heavy_synth.ogg`。其余 95 个旧音档已与 HEAD 核对。

原生 HE 的引信在服务端发送一次 `impact_120mm`，曲线为 HEAVY（512 格）。CBC 5.11.6 跳过原版 generic.explode，其客户端爆风粒子仍可发出 CBC 自有的炮弹声。[CBC 依赖源码定位](../research/cbc-source-map.md)

55 个事件共引用 128 个单声道 44.1 kHz Vorbis 音档。两棵资源树、发行 JAR 和 ZIP 的音档与声音清单逐字节相同。FFmpeg 和 Minecraft JOrbis 对全部 128 个音档测得的最高采样峰值为 −1.501225 dBFS。22 条新录音的最高峰值为 −1.665149 dBFS，其中子爆最高为 −5.015305 dBFS。新录音的浮点解码均值绝对值最大为 0.00000146 FS，末 5 ms 峰值最大为 0.00000396 FS，两者以 16 位 PCM 精度计均为零。历史录音保留原有直流残差及收尾。

| 事件 | 变体数 | 时长（秒） | LUFS-I | 两种解码器的最高峰（dBFS） |
| --- | ---: | ---: | ---: | ---: |
| `impact_120mm` | 3 | 3.50 | -19.17 至 -19.09 | -1.835583 |
| `impact_heavy` | 3 | 3.87 | -17.31 至 -17.11 | -1.665149 |
| `impact_super_heavy` | 3 | 9.37 | -16.07 至 -16.02 | -1.758362 |
| `impact_cluster_bomblet` | 6 | 1.28 | -23.48 至 -21.71 | -5.015305 |
| `impact_airburst` | 3 | 5.99 至 6.03 | -22.17 至 -21.11 | -2.037556 |
| `orbital_airburst_incoming` | 4 | 3.07 至 3.21 | -16.72 至 -15.56 | -1.855314 |
| `impact_heavy_synth` | 1 | 3.60 | -18.25 | -1.557293 |
| `impact_super_heavy_silo` | 1 | 7.72 | -15.73 | -1.525211 |
| `impact_airburst_legacy` | 3 | 4.52 至 5.74 | -20.54 至 -19.02 | -1.541852 |
| `impact_cluster_bomblet_legacy` | 6 | 6.86 | -22.01 至 -18.56 | -1.501225 |

Java 21 的 `./gradlew --offline clean test build` 最终通过全部 115 项 JUnit 和 144 项 GameTest。指定 FFmpeg 的 Python 测试通过 9/9。空爆弹开火在第 42 tick，最晚传播抵达在第 44 tick，来袭在第 48 tick。兼容包外的 CBC 直接导入为 0。早先两次全量测试分别遇到地表断言、山地耗时与原生碰炸引信随机哑火；最终测试在引信夹具中临时固定起爆率，使用原有地形和耗时断言。

- `cbc_stratagems-0.1.0+mc.1.21.1.jar` SHA-256 `776f6ba2b172cd4db9087ae3ac65f3bd199300d51703b3b3fdaf28c7798e00d5`
- `cbc_stratagems-hd2-audio-override-pack.zip` SHA-256 `1ea265c068114f0b7e5387e9031283d56ad93ed4d3c51527485daee76fd64b2a`

客户端手验：在中英文编辑器中搜索 `_legacy` 或本地化字幕，试听并保存自定义战备；在同一位置比较 120 mm 原生 HE 与空爆来袭、主爆的时序和方向。

## 核爆回落土块、炮击母带和信标落地（2026-12-07，协议 27）

裂变和聚变从原有轨迹池中分别取回落土块和持续爬升两份，按黄金角方位交错排列。第 0–13 tick 均无活跃轨迹。土块从第 14–29 tick 起飞，在下降段触地。未加载区使用起爆时的接地高度作为回落终点。高空爆炸的分配数为零。

| 实机截图 | 活跃上升 / 分配 | 活跃回落 / 分配 |
| --- | ---: | ---: |
| [裂变第 2 tick](../run/verification/vfx-nuclear-landing/fission-tick-2.png) | 0 / 7 | 0 / 7 |
| [裂变第 140 tick](../run/verification/vfx-nuclear-landing/fission-tick-140.png) | 7 / 7 | 7 / 7 |
| [裂变第 210 tick](../run/verification/vfx-nuclear-landing/fission-tick-210.png) | 7 / 7 | 6 / 7 |
| [聚变第 2 tick](../run/verification/vfx-nuclear-landing/fusion-tick-2.png) | 0 / 8 | 0 / 7 |
| [聚变第 180 tick](../run/verification/vfx-nuclear-landing/fusion-tick-180.png) | 8 / 8 | 7 / 7 |

`runClient` 使用平地存档，起爆点地面 Y 为 −60。裂变和聚变种子分别为 1205 和 2055。PNG 来自客户端帧缓冲，同帧统计存放在[采样表](../run/verification/vfx-nuclear-landing/measurements.csv)。复核时可在平地运行 `/cbcstratagems debug impactfx fission ~ ~ ~180`，也可将预设改为 `fusion`。

500 kg 的 Solo Silo 三轨增益为 1.00、1.45、1.10。旧母带以 0.92 倍速、210 Hz 四阶低通、75 ms 淡入和 −9 dB 相对峰值混入。总线基础驱动为 2.30，起音增加 60%，以 0.38 秒时间常数衰减。复现命令为 `python3 tools/generate_impact_audio.py --solo-silo-sources /tmp/vfx-audio-polish --output-dir <新目录>`。默认生成路径只重建并柔化 380 mm；120 mm 使用 CBC 的 `he_shell`。两种导出均使用指定的 FFmpeg。

| 母带 | 秒 | 综合 LUFS | RMS 0–0.5 s | RMS 0.5–2 s | RMS 2–5 s | 全段 RMS | 解码采样峰值 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 500 kg 原 | 6.200 | −21.13 | −12.45 | −18.21 | −33.42 | −20.72 | −1.548095 |
| 500 kg 新 | 7.717 | −16.00 | −7.38 | −11.32 | −23.78 | −15.55 | −1.525213 |
| 380 mm 原 | 3.600 | −20.30 | −9.50 | −20.46 | −36.94 | −17.11 | −1.942948 |
| 380 mm 新 | 3.600 | −20.62 | −9.20 | −20.01 | −36.44 | −16.79 | −1.557293 |

RMS 和峰值的单位均为 dBFS。380 mm 的末段窗口取到录音结束。下表使用与原 412 Hz 质心相同的起音测法，取前 16,384 个采样加 Hann 窗，按 20 Hz–12 kHz 总能量计算百分比。

| 母带 | 质心 Hz | 20–60 Hz | 60–150 Hz | 150–400 Hz | 400–1200 Hz | 1.2–4 kHz | 4–12 kHz |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 500 kg 原 | 922.4 | 2.50 | 14.02 | 32.25 | 27.30 | 20.20 | 3.73 |
| 500 kg 新 | 593.5 | 19.97 | 25.99 | 24.19 | 15.64 | 11.99 | 2.22 |
| 380 mm 原 | 412.3 | 24.76 | 37.07 | 19.59 | 10.32 | 7.07 | 1.19 |
| 380 mm 新 | 240.8 | 26.43 | 40.83 | 20.46 | 9.20 | 2.93 | 0.15 |

信标落地由呼叫者收到一次 `beacon_land`。通过环境校验后照常显示打击开始文字。`strike_start` 继续注册。紫水晶与钟的投射物命中回调已隔离，信标仍产生落地振动并可触发标靶。双玩家 GameTest 覆盖紫水晶反弹、落地、27/28 tick 和旁观者静音。

Java 21 最终离线 `./gradlew --offline clean test build` 通过 JUnit 114/114、完整 GameTest 142/142。最终构建在独立世界再次通过信标、地形、核爆和音频定向 GameTest 18/18。指定 FFmpeg 的 Python 测试通过 8/8。第一次完整运行在 132 项通过后停在夹具启动阶段，第二次仅原有的随机陨坑掉落断言失败（239 格、48 堆），最终完整复测全部通过。音效已做解码测量，耳机听感仍待人工确认。

两份资源树、JAR 和 ZIP 中的事件清单和全部 106 个单声道 44.1 kHz Vorbis 文件逐字节相同，共 49 个事件。109 条 CBC 直接导入全部在 `compat/cbc/` 内。临时实机探针已删除，发行 JAR 不含采集代码。

| 发行文件 | SHA-256 |
| --- | --- |
| [模组 JAR](../build/libs/cbc_stratagems-0.1.0+mc.1.21.1.jar) | `c26a76e56296088ee0812464404f3b88f05ce8273b365aece13d0885786ce755` |
| [HD2 音效覆盖 ZIP](../build/libs/cbc_stratagems-hd2-audio-override-pack.zip) | `5d96d49425a1e78dd8ebfde5e247d5200f676603da2ea76cb82c3a18e5bbcc30` |

## 战备音频与 Solo Silo（2026-12-07，上一版记录）

500 kg 使用 Solo Silo 三个第一变体，crack/body/tail 增益依次为 1.00、0.89、0.71。导出 273,420 个单声道采样（6.20 秒），解码峰值 −1.548095 dBFS。用同一原始分轨重建的独立副本与发行母带逐采样相同。380 mm 从 HEAD 恢复，时长 3.60 秒，解码峰值 −1.942948 dBFS；原始生成器也可复现相同字节。120 mm 沿用 CBC 的高爆弹。裂变和聚变保留上次重制的 SHA-256，分别为 `30911e04bcfd1bcd5316299126555069ca9ffc888aba6c5315f97b5758225f09` 和 `64dfd4e16d39db22d8a768d5e5ce64aa2dbcbdcefdcee9a86e3d5f3c42d11a52`。

默认运行 `tools/generate_impact_audio.py` 只生成 380 mm。用 `--solo-silo-sources /tmp/solo-silo-staging --output-dir <新目录>` 可独立复核 Solo Silo 混音。`--hellbomb-sources` 同样要求独立输出目录。输入编码器由 `FFMPEG` 指定，外部母带导出采用排他创建。

服务端的四个 UI 提示只发给呼叫者。入场倒计时按标记归属过滤，冷却与就绪沿用本机玩家状态，均走 MASTER。轨道炮锁定仍跟随目标。世界音的朝向来自绝对坐标，音量按相机距离逐 tick 更新。下表是单声源、音量滑块满量程时的曲线增益，四舍五入到四位小数。集束开舱共用 AIRBURST，裂变和聚变共用 NUCLEAR，多重爆炸另有峰值预算。

| 曲线 | 0 | 30 | 80 | 100 | 160 | 200 | 240 | 260 | 300 | 350 | R（增益 0） |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| FIRE | 0.7200 | 0.6476 | 0.5419 | 0.5070 | 0.4224 | 0.3789 | 0.3428 | 0.3270 | 0.2992 | 0.2700 | 640 |
| INCOMING | 0.5800 | 0.4637 | 0.3198 | 0.2811 | 0.2021 | 0.1684 | 0.1435 | 0.1334 | 0.1166 | 0.0636 | 384 |
| IMPACT | 0.6800 | 0.5437 | 0.3749 | 0.3295 | 0.2370 | 0.1975 | 0.1683 | 0.1564 | 0.0514 | 0.0000 | 320 |
| HEAVY | 0.8800 | 0.7478 | 0.5492 | 0.4899 | 0.3617 | 0.3041 | 0.2605 | 0.2425 | 0.2124 | 0.1829 | 512 |
| SUPER_HEAVY | 0.9400 | 0.8167 | 0.6309 | 0.5731 | 0.4423 | 0.3804 | 0.3321 | 0.3117 | 0.2771 | 0.2423 | 512 |
| NUCLEAR | 1.0000 | 0.8901 | 0.7239 | 0.6698 | 0.5416 | 0.4776 | 0.4257 | 0.4034 | 0.3645 | 0.3245 | 640 |
| FUSION_PLASMA | 0.5000 | 0.4320 | 0.3309 | 0.2998 | 0.2300 | 0.1973 | 0.1719 | 0.1612 | 0.1430 | 0.1249 | 448 |
| RAIL | 0.9200 | 0.7900 | 0.5999 | 0.5419 | 0.4133 | 0.3535 | 0.3072 | 0.2879 | 0.2551 | 0.2224 | 448 |
| AIRBURST | 0.8500 | 0.7164 | 0.5198 | 0.4620 | 0.3385 | 0.2836 | 0.2423 | 0.2253 | 0.1970 | 0.1073 | 384 |
| BOMBLET | 0.7200 | 0.5745 | 0.3865 | 0.3363 | 0.2358 | 0.1939 | 0.1634 | 0.1511 | 0.0492 | 0.0000 | 320 |
| STRAFE | 0.6200 | 0.4874 | 0.3217 | 0.2786 | 0.1935 | 0.1584 | 0.1330 | 0.0880 | 0.0000 | 0.0000 | 288 |

从部署起算首发，表中“最晚到达”按客户端最大两 tick 传播延迟。来袭提示的传播延迟为零。短倒计时留不出六 tick 时向后移动来袭提示，显式正开火偏移照常执行。

| GameTest 战备 | 开火发声 | 开火最晚到达 | 来袭到达 |
| --- | ---: | ---: | ---: |
| 轨道 380 mm | 56 | 58 | 62 |
| 轨道空爆 | 42 | 44 | 48 |
| 轨道炮 | 26 | 28 | 32 |
| 自定义，高 220 格、横距 180 格 | 46 | 48 | 52 |

客户端听感复核可让两名玩家站在同一信标旁，由一人呼叫，再分别于 30、160、300 格转动视角。开启和关闭方块音量可区分定位声音与 MASTER 提示。定向 GameTest 检查包接收者、发射点与提示时序。

Java 21 离线执行 `./gradlew --offline clean test build` 成功。JUnit 111/111，全量 GameTest 142/142，独立定向 GameTest 17/17。指定 FFmpeg 运行 Python 音频测试 7/7。定向用例覆盖双玩家 UI、开火与来袭因果顺序、实际发射点、接触与六 tick 引信、原生爆炸、Hellbomb、轨道炮锁定和存档恢复。全量复测中将核爆地形夹具置于共享测试世界已有地形之上，并为轨道炮锁定用例加载首 tick 所需的 42 格航路。

独立打开两份发行归档并与原始资源目录、展开包比较，49 个事件清单及 106 个单声道 44.1 kHz Vorbis 音档逐字节一致。109 条 CBC 直接导入均在 `compat/cbc/` 内。真实客户端耳机听感尚未人工复核。

| 发行文件 | SHA-256 |
| --- | --- |
| `cbc_stratagems-0.1.0+mc.1.21.1.jar` | `594ce0e0b32c704bf9018d5e8d884d29f79f852be4fdbdff78c447a634baf821` |
| `cbc_stratagems-hd2-audio-override-pack.zip` | `916837b4c3ae6c03c1faa5afad78f5a92fea8aa6c8c97e51cb250058d232b770` |

## 爆炸音效重制（2026-12-07，上一版记录）

裂变参考为重制前已发布的 15.863 秒 Hellbomb 混音，其余三项取自修改前的源码音档。旧合成裂变、聚变的降速低通层仅用作铺底。裂变综合响度提升 2.38 LU，聚变比新裂变高 1.32 LU。380 mm 与 500 kg 起爆前沿的峰均比分别为 4.94 和 4.67 dB，全长 150 Hz 以下能量占比分别为 70.33% 和 77.61%。采用 8192 点 Hann 窗、75% 重叠，30–200 Hz 最强频点与频点均值之比分别为 3.67 和 3.98。

响度使用指定 FFmpeg 的 BS.1770 综合测量，RMS 单位为 dBFS。380 mm 的 2–5 秒窗口取到文件末尾。解码后 4 倍过采样真峰值依次为裂变 −1.549086、聚变 −1.559879、380 mm −1.515222、500 kg −1.567599 dBTP。

| 母带 | 版本 | 时长 s | 采样峰值 dBFS | LUFS-I | RMS 0–0.5 s | RMS 0.5–2 s | RMS 2–5 s |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| `impact_fission` | 前 | 15.862653 | -1.559249 | -20.56 | -7.68 | -15.26 | -23.62 |
| `impact_fission` | 后 | 15.862653 | -1.569580 | -18.18 | -6.53 | -11.92 | -18.79 |
| `impact_fusion` | 前 | 20.000000 | -3.124391 | -14.64 | -7.79 | -10.11 | -14.37 |
| `impact_fusion` | 后 | 19.900000 | -1.566960 | -16.86 | -6.23 | -9.03 | -13.14 |
| `impact_heavy` | 前 | 3.600000 | -1.942948 | -20.30 | -9.50 | -20.46 | -36.94 |
| `impact_heavy` | 后 | 4.000000 | -1.515222 | -18.46 | -7.22 | -15.01 | -26.53 |
| `impact_super_heavy` | 前 | 7.100000 | -2.440268 | -17.49 | -9.22 | -14.79 | -26.10 |
| `impact_super_heavy` | 后 | 7.700000 | -1.580737 | -17.98 | -6.53 | -12.61 | -21.44 |

起爆、主体从 0.00、0.50 秒起各取 16,384 个 44.1 kHz 样本（约 0.372 秒），使用 Hann 窗。边界索引取整下舍，重心按 20 Hz–12 kHz 带内功率加权。六个频带列均为该带内总功率的百分比，每格为重制前 → 后。

| 母带 | 窗口 | 重心 Hz | 20–60 Hz | 60–150 Hz | 150–400 Hz | 400–1200 Hz | 1.2–4 kHz | 4–12 kHz |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| `impact_fission` | 起爆 | 228.6 → 237.0 | 60.85 → 58.25 | 19.43 → 21.67 | 8.78 → 9.06 | 6.25 → 6.12 | 4.05 → 4.24 | 0.64 → 0.68 |
| `impact_fission` | 主体 | 153.7 → 131.2 | 41.55 → 48.54 | 35.94 → 32.46 | 14.77 → 12.77 | 6.65 → 5.43 | 1.00 → 0.75 | 0.08 → 0.05 |
| `impact_fusion` | 起爆 | 1130.4 → 176.9 | 19.06 → 65.65 | 29.01 → 19.36 | 8.69 → 6.62 | 3.39 → 4.05 | 36.43 → 4.04 | 3.42 → 0.28 |
| `impact_fusion` | 主体 | 1159.1 → 116.6 | 19.43 → 54.26 | 24.76 → 26.59 | 8.41 → 15.34 | 5.12 → 3.37 | 39.06 → 0.42 | 3.21 → 0.01 |
| `impact_heavy` | 起爆 | 412.3 → 243.3 | 24.76 → 50.34 | 37.07 → 20.18 | 19.59 → 12.98 | 10.32 → 12.14 | 7.07 → 4.23 | 1.19 → 0.12 |
| `impact_heavy` | 主体 | 227.0 → 155.1 | 29.43 → 40.33 | 44.95 → 34.40 | 15.09 → 16.70 | 7.67 → 8.04 | 2.36 → 0.53 | 0.51 → 0.00 |
| `impact_super_heavy` | 起爆 | 796.0 → 231.3 | 30.15 → 51.83 | 18.79 → 20.35 | 17.22 → 13.09 | 12.01 → 10.48 | 19.08 → 4.11 | 2.75 → 0.13 |
| `impact_super_heavy` | 主体 | 443.4 → 136.6 | 46.05 → 38.99 | 25.10 → 38.64 | 11.07 → 14.85 | 6.59 → 7.07 | 9.75 → 0.44 | 1.44 → 0.00 |

`tools/generate_impact_audio.py` 默认渲染两枚常规弹并同步源码及展开包。复现四个母带需要 NumPy、带 libvorbis 的 FFmpeg、五组原始分轨和两份旧核爆母带。指定 `--output-dir` 可将所有输出写入独立目录。已用下列配方重复渲染并逐样本复核。游戏内试听可在同一位置、同一主音量下通过 `/playsound cbc_stratagems:impact_heavy master @s` 播放，再依次替换为 `impact_super_heavy`、`impact_fission` 和 `impact_fusion`。

```sh
FFMPEG=/Users/aeroseira/.hermes/tools/ffmpeg-9.0.1-darwin-arm64/ffmpeg \
  python3 tools/generate_impact_audio.py --hellbomb-sources /tmp/hellbomb-audio-design
```

源码、展开资源包、发行 JAR 和覆盖 ZIP 中的 `sounds.json` 与全部 106 个 Ogg 已逐字节核对。49 个事件均可解析，106 个音档全部解码为单声道 44.1 kHz Vorbis，仅四个指定音档的 SHA-256 有变。全部采样峰值均 ≤ −1.50 dBFS。其余 102 个音档中有六个沿用较低电平，分别是 `beacon_throw`、`impact_fusion_plasma`、`orbital_ems_impact`、`orbital_incoming_3`、`strike_start`、`ui_open_2`。120 mm 弹幕沿用 CBC 的 `he_shell`，配置没有 `explosion_sound`，清单没有 `impact_120mm` 或 `impact_medium`。

Java 21 离线执行两次 `./gradlew --offline clean test build`。JUnit 92/92、音效包 Python 单测 5/5 通过。全量 GameTest 两轮分别为 139/140、138/140。两轮的 `barrageLatency` 在 500 kg 首次起爆 tick 分别测得 44.137、42.446 ms，门槛 35 ms。第二轮的 `sustainedShoulderAndFragileBand` 另一次出现地表削切数为 0；定向复测时它与两项声音用例均通过，`barrageLatency` 为 53.067 ms。109 条 CBC 直接导入全部在 `compat/cbc/`。

| 发行文件 | SHA-256 |
| --- | --- |
| `cbc_stratagems-0.1.0+mc.1.21.1.jar` | `31381d65fdb9cfd8eca58a8aafee44576e95b49398470d2a13fbd1d6f62f708c` |
| `cbc_stratagems-hd2-audio-override-pack.zip` | `e7f29441babbc4f6035e49b7adcf43c7296836cc38b7b131524b0ea877b1110f` |

## 地狱火音效与核爆二级抛射（2026-12-06）

`fission_shell` 配延迟碰炸引信时，首次触地默认播放一次 `hellbomb_impact`。它沿用 CBC 的引信计时，显式接触音优先。内置 `experimental_hellbomb` 保持触地即爆，主爆音在冲击波抵达时播放。两份 Fixed Hellbomb 录音使用指定 FFmpeg 和资源包工具的 `convert()` 转换。

| 事件 | 解码时长 | 峰值（dBFS） | 范围（格） |
| --- | ---: | ---: | ---: |
| `hellbomb_impact` | 10.046667 s | −1.550998 | 128 |
| `impact_fission` | 15.862653 s | −1.559249 | 384 |

地面裂变在第 16–56 tick 发射 5–7 条二级轨迹，聚变在第 18–70 tick 发射 6–9 条。轨迹从当时的火球核心起飞，沿原有弧线持续上升。实机同一机位使用 Fancy、全部粒子和 9% 屏幕效果，以下数字为拍摄帧的活跃数 / 分配数。

| 预设（种子） | 起爆后第 2 tick | 二级抛射开始后 | 第 140 tick |
| --- | --- | --- | --- |
| 裂变（1205） | [0 / 7](../run/verification/vfx-nuclear-lofted/fission-tick-2.png) | [第 48 tick，6 / 7](../run/verification/vfx-nuclear-lofted/fission-tick-48.png) | [7 / 7](../run/verification/vfx-nuclear-lofted/fission-tick-140.png) |
| 聚变（2055） | [0 / 8](../run/verification/vfx-nuclear-lofted/fusion-tick-2.png) | [第 56 tick，6 / 8](../run/verification/vfx-nuclear-lofted/fusion-tick-56.png) | [8 / 8](../run/verification/vfx-nuclear-lofted/fusion-tick-140.png) |

第 48 / 56 tick 的完整场景中，明亮火球遮住了大部分尾迹。另一次同种子实机拍摄仅绘制二级抛射粒子，分别有 94 / 103 个尾迹粒子存活。第 140 tick 完整场景中可见突出云冠的尾迹。截图均为 2560 × 1600 的客户端帧缓冲原图。复核可在平地用 `/cbcstratagems debug impactfx fission ~ ~ ~180` 或 `fusion` 预览。[裂变尾迹](../run/verification/vfx-nuclear-lofted/fission-tick-48-trails-only.png) · [聚变尾迹](../run/verification/vfx-nuclear-lofted/fusion-tick-56-trails-only.png) · [逐帧数据](../run/verification/vfx-nuclear-lofted/measurements.csv)

源码、展开资源包、发行 JAR 与覆盖 ZIP 的 49 个事件清单及 106 个 Ogg 均逐字节一致，所有音档均通过单声道 44.1 kHz Vorbis 头校验。109 条 CBC 直接导入均在 `compat/cbc/`。临时探针源码已移除，发行 JAR 已核查。

Java 21 离线定向 `clean test build` 通过 92/92 项 JUnit、7/7 项 GameTest，指定 FFmpeg 的 Python 测试通过 5/5。全量构建最后一次通过 139/140 项 GameTest。唯一失败项 `barrageLatency` 的 500kg 首次起爆 tick 为 35.988 ms，门槛为 35 ms，另两次全量构建该项分别测得 32.906 和 25.879 ms。此前一次全量运行也出现过陨坑掉落数断言失败，最后一次全量和定向运行均通过。裂变及聚变伤害峰值夹具改用高处石台，并给测量实体足够生命值以承受热闪和冲击波，两阶段的伤害期望值保持原值。

| 发行文件 | SHA-256 |
| --- | --- |
| `build/libs/cbc_stratagems-0.1.0+mc.1.21.1.jar` | `059854d65b51314c68b48d94a1b1f70b7eb38de187746a9c7b18c98edbe8d696` |
| `build/libs/cbc_stratagems-hd2-audio-override-pack.zip` | `cb92594bc59b6fc10718867dc14a1f42980199fc88d9ecc736e5332ab8bb66e0` |

## 500kg 即时火云与核爆起爆帧（2026-12-06）

500kg 起爆时同时生成火柱、云冠和贴地尘裙。相距 99.94 格的实机拍摄使用种子 19，本次云高参数为 60.78 格。第 0 tick 最高烟火粒子中心已达 38.04 格（62.6%），第 2 tick 达 43.31 格（71.3%）。第 16 tick 云冠已展开，第 40 tick 可见暗灰烟缘与残余底火。

| 实机帧 | 最高粒子中心（距爆点，格，排除火星） | 存活粒子 | 明火 | 底照烟 | 普通烟 |
| --- | ---: | ---: | ---: | ---: | ---: |
| [第 0 tick](../run/verification/vfx-500kg-nuclear/500kg-tick-0.png) | 38.04 | 180 | 95 | 36 | 11 |
| [第 2 tick](../run/verification/vfx-500kg-nuclear/500kg-tick-2.png) | 43.31 | 343 | 193 | 59 | 18 |
| [第 6 tick](../run/verification/vfx-500kg-nuclear/500kg-tick-6.png) | 51.94 | 721 | 405 | 131 | 39 |
| [第 16 tick](../run/verification/vfx-500kg-nuclear/500kg-tick-16.png) | 62.37 | 1,311 | 730 | 272 | 97 |
| [第 40 tick](../run/verification/vfx-500kg-nuclear/500kg-tick-40.png) | 64.59 | 1,474 | 388 | 399 | 389 |

裂变和聚变的四张截图均实测 0 条抛散轨迹、0 个火星粒子。九张图均为 2560 × 1600 的独立单人世界客户端帧缓冲截图，画质 Fancy、粒子「全部」。500kg 的屏幕效果为 100%。核爆的机位距爆点 162.04 格，屏幕效果为 27%，可看清第 2 tick 的穹顶和聚变电弧。第 10 tick 已过电弧发光期。复核可在平地执行 `/cbcstratagems debug impactfx 500kg ~ ~ ~100`，用 `fission` 或 `fusion` 在前方 160 格重复，并等到蘑菇云成熟后观察云冠火雨。[裂变 2](../run/verification/vfx-500kg-nuclear/fission-tick-2.png) · [裂变 10](../run/verification/vfx-500kg-nuclear/fission-tick-10.png) · [聚变 2](../run/verification/vfx-500kg-nuclear/fusion-tick-2.png) · [聚变 10](../run/verification/vfx-500kg-nuclear/fusion-tick-10.png) · [逐帧数据](../run/verification/vfx-500kg-nuclear/measurements.csv)

Java 21 离线 `clean test build` 通过 90/90 项 JUnit 和 13/13 项定向 GameTest。JUnit 覆盖常规与核爆各 4,096 个轨迹种子、12 个 500kg 火云种子、三档画质下的同 tick 爆发配额，并验证两档核爆仅在云龄超过 24% 后产生云冠火雨。GameTest 覆盖地表烟雾、实弹与预览包、核爆时钟。Python 音频测试 4/4 通过。109 条 CBC 直接导入全部位于 `compat/cbc/`。源码、展开覆盖包、发行 JAR 与覆盖 ZIP 的 48 个事件清单及 105 个 Ogg 逐字节一致。临时探针已删除，发行 JAR 已检查。

发行文件 `build/libs/cbc_stratagems-0.1.0+mc.1.21.1.jar`，SHA-256 为 `e44c3d45fd51463a2a3b2f5ce046a92ddc55d38f6b2caf609df8798b3bb578a8`。

## 轨道炮倒计时结束时的信标闪烁（2026-12-06）

内置轨道炮在首发抵达前 4 tick 开火。此前开火同时清空了锁定音和追踪激光的状态，导致仍存活的标记短暂显示垂直光柱。现在每次发射只结束该发的锁定音。后续还有自动瞄准弹或所有弹均已发射时，追踪激光持续显示。剩余发射全部为普通瞄准时，标记在最后一发自动瞄准弹的开火 tick 切换光柱。飞行中读档可恢复激光、原点和仍存活的目标。目标死亡时，激光近端回到信标位置。

独立 `runClient` 世界实弹验证覆盖标记在客户端存活的连续 51 个 tick 和 148 个渲染帧，`tracking == false` 均为 0。最初 6 帧在等待发射点同步，之后 142 帧均实际绘制斜向激光，垂直光柱绘制次数为 0。开火截图的 `arrival_ticks` 为 17，`lock_shot` 和 `lock_started` 均为 −1。命中时标记已移除，画面中的光迹来自弹体命中特效。可在有露天空地和敌对生物的世界复测，对准轨道炮激光观察 HUD 从 `00:00` 到命中。临时探针已移除。

[逐 tick 和逐帧记录](../run/verification/railcannon-lock-end/client.csv) · [倒计时 00:00](../run/verification/railcannon-lock-end/00-00.png) · [开火](../run/verification/railcannon-lock-end/firing.png) · [命中](../run/verification/railcannon-lock-end/impact.png) · [命中特效](../run/verification/railcannon-lock-end/impact-effect.png)

定向 `clean test build` 通过 84/84 项 JUnit 和 7/7 项 GameTest，覆盖逐 tick 光束状态、多发锁定音、混合齐射、目标死亡及末段任一飞行 tick 的新旧存档恢复。使用带 libvorbis 的 FFmpeg 7.1 运行 Python 音频测试，4/4 通过。109 条 CBC 直接导入全部位于 `compat/cbc/`。源码、展开资源包、发行 JAR 和覆盖 ZIP 的 48 个音效事件清单与 105 个 Ogg 逐字节一致。

发行文件 `build/libs/cbc_stratagems-0.1.0+mc.1.21.1.jar`，SHA-256 为 `ea0210aac0d3df150ceed22859aeee3ce16b1c284f924ff70378f68cdbf226b3`。

## 扫射只清除暴露的脆弱方块（2026-12-06）

服务端配置 `tactical.strafe.breakBlocks` 默认开启。5 格球内的玻璃、树叶和短草可连续击穿，泥土标签、流体、硬度或爆炸抗性达到 0.5 的方块均受保护。碰撞形状挡住射线时，掩体后的脆弱方块保留。保护插件可从 `ExplosionEvent.Detonate` 的候选列表中移除方块。关闭该配置保留实体伤害，关闭 `destruction.enabled` 则只播放命中特效和声音。

在独立 `runClient` 存档中，每隔 4 tick 发射一枚实弹，共记录 6 次爆炸。服务端逐格比对确认暴露的玻璃 12/12、橡树树叶 12/12、短草 6/6 被清除。试验台上的石头、橡木木板、草方块、沙子、泥土各 15/15 块保留原状态。三张截图均为 2880 × 1800 的同机位原始游戏画面，临时探针已移除。[扫射前](../run/verification/strafe-fragile-break/before.png) · [齐射命中](../run/verification/strafe-fragile-break/volley.png) · [扫射后](../run/verification/strafe-fragile-break/after.png)

定向 `clean test build` 通过 84/84 项 JUnit 和 37/37 项 GameTest，Python 音频测试通过 4/4。未筛选的 GameTest 运行在 127 项通过、1 项失败、9 项等待开始时停止。失败项 `barrageLatency` 的 500 kg 首 tick 为 37.933 ms，超过 35 ms 门槛。在新测试世界补跑了该项及全部 9 个等待项，40 tick 最大耗时为 32.45 ms。109 条 CBC 导入均在 `compat/cbc/` 内。源码、展开资源包、发行 JAR 和覆盖 ZIP 中的音频清单（48 个事件）与 105 个 Ogg 逐字节一致。

发行文件 `build/libs/cbc_stratagems-0.1.0+mc.1.21.1.jar`，SHA-256 为 `3094c7fa1571b67e8a198991e71df13ffd9092bc6528522705539c250e384ee8`。

## 飞鹰机枪扫射弹头初版验收（历史记录，2026-12-06）

内置飞鹰机枪扫射使用 30 发无引信曳光扫射弹，沿前方 32 格路径每半 tick 发射一发。编辑器及战备 JSON 可选择 `cbc_stratagems:strafe_autocannon_round`。CBC 弹药筒支持引信和曳光帽。服务端配置 `tactical.strafe` 默认半径 5 格，中心伤害 18 点，边缘 6 点。初版 GameTest 验证了当时的空方块列表、保护插件筛除实体、连续两发伤害、实体入射点、玻璃背板、命中特效选择和引信行为。客户端与服务端协议版本为 26。

下列旧截图记录了引入脆弱方块清除前的行为。在独立的 `runClient` 单人世界实弹发射。24 发压力测试沿路径分 6 tick 发射，每 tick 4 发。每次拍摄后均比对试验区 378 个方块状态，覆盖玻璃、草方块、短草和橡树树叶，差异均为 0。截图为 2880 × 1800。粒子数来自 CBC 原生 `SparkParticle`，速度线数按主线计，副线另计。记录包含一次爆炸生成的几何与多帧重复绘制的计数。临时客户端探针已移除。

| 场景 | 服务端爆炸事件 | 生成火花 / 主线 | 截图帧火花 / 主线 / 副线 | 播放 / 限流 |
| --- | ---: | ---: | ---: | ---: |
| [玻璃与草地单发](../run/verification/strafe-autocannon-round/single.png) | 1 | 11 / 3 | 11 / 3 / 1 | 1 / 0 |
| [连续 24 发](../run/verification/strafe-autocannon-round/volley.png) | 24 | 348 / 71 | 246 / 27 / 1 | 12 / 12 |
| [关闭破坏后的单发](../run/verification/strafe-autocannon-round/preview.png) | 0 | 21 / 3 | 21 / 3 / 0 | 1 / 0 |

齐射每 tick 最多触发 2 个弹头爆音。[逐场景计数及截图帧时间](../run/verification/strafe-autocannon-round/measurements.txt)

扫射音效从对应序号的集束子爆母带直接经 FFmpeg 处理，最终淡出为 0.24 秒。以下长度来自 Ogg 时长，峰值按解码后的单声道波形测量。

| 变体 | 子爆（秒） | 扫射（秒） | 扫射峰值（dBFS） |
| --- | ---: | ---: | ---: |
| 1 | 6.861020 | 3.020 | −1.537148 |
| 2 | 6.856032 | 2.910 | −1.599804 |
| 3 | 6.861020 | 3.120 | −1.578509 |
| 4 | 6.861020 | 3.050 | −1.541819 |
| 5 | 6.861020 | 2.960 | −1.540574 |
| 6 | 6.856032 | 3.080 | −1.519680 |

JUnit 83/83、Python 音频测试 4/4、定向 clean build 的 GameTest 18/18 通过。最后两次全量 clean build 均为 134/135，唯一失败项 `barrageLatency` 在 500kg 炸弹首 tick 分别测得 35.214 ms、36.465 ms，门槛为 35 ms。相同门槛在最终定向重跑测得 25.722 ms。全量运行曾发现旧测试场留下的石顶遮挡照明坑和并发核爆玻璃环，将这两个测试场定位在既有地形上方后，两项均在完整套件通过。109 条 CBC 直接导入全部位于 `compat/cbc/`。音频清单中的 48 个事件及 105 个 Ogg 在源码、展开资源包、发行 JAR、资源包 ZIP 中逐字节一致。

| 发行文件 | SHA-256 |
| --- | --- |
| `cbc_stratagems-0.1.0+mc.1.21.1.jar` | `90b8df9eee1e258d7dba8d3e7dea20ee5b4864c3c4ed339f9330eebb67e8be2d` |
| `cbc_stratagems-hd2-audio-override-pack.zip` | `bbb950cbc78229fa3aa29142d12d6968cc61e228ef02936f15a529a0edc8dd66` |

## 空爆速度线单段采样（2026-12-06）

每根空爆速度线从爆心附近到确认命中点的完整轨迹上，随机保留一段全长 8%–42% 的白线。同次爆炸按各段可见部分的三维长度线性分配半宽，范围为 0.014–0.052 格。优先接触点仍决定接地火花档位和短星芒。JUnit 在三档粒子设置下分别覆盖 160 个激活时刻，优先与普通接触的线段中点均覆盖轨迹的五个五等分区间。

独立存档通过 `runClient` 调用服务端空爆预览。下表的计数采自截图同帧，每提交完一个速度线四边形就为对应射线计数一次。三次均为第 0 tick。可手动在侧面运行 `/cbcstratagems debug impactfx airburst ~ ~26 ~44` 复核。

| 首帧截图 | 种子 | 射线数 | 每线绘制段数 | 可见长度（格） | 中点占全程 |
| --- | ---: | ---: | ---: | ---: | ---: |
| [第 1 次](../run/verification/airburst-single-segment/airburst-1-tick-0.png) | -3100305 | 4 | 1 | 6.16–11.51 | 34.43%–68.47% |
| [第 2 次](../run/verification/airburst-single-segment/airburst-2-tick-0.png) | 1244658442 | 10 | 1 | 3.96–10.37 | 16.03%–79.37% |
| [第 3 次](../run/verification/airburst-single-segment/airburst-3-tick-0.png) | 426428756 | 10 | 1 | 3.50–15.73 | 35.91%–91.28% |

24 根线的起点、终点、段长比例、三维长度与半宽见[同帧逐线记录](../run/verification/airburst-single-segment/segments.csv)。JUnit 82/82、Python 音包测试 3/3、定向 clean build 的战术与方块命中 GameTest 9/9 通过。95 条 CBC 直接导入均位于 `compat/cbc/`。源码、展开音包、JAR 和音包 ZIP 中的 47 个声音事件与 99 个 Ogg 逐字节一致。发行 JAR 的 SHA-256 为 `e095205bc9688e9591d388427db6143d4ba9a01945fae16c89fc18e4f38e6d84`。

## CBC 原生方块命中火花（2026-12-06）

对照 `379079c` 和 R20 发行包，实测定位两处丢失。500kg、裂变、聚变采用零穿透后，专用弹的首面停止分支跳过了方块回调和命中包。另在两区块视距下，观察者距落点约 13 格，高速 AP 实心弹和机炮弹各排入一个命中包，按弹体追踪者分发时客户端均收到零个。常规十区块视距下，高度 64 和 256 的机炮弹在旧版都能显示火花。

`StrikeShellProjectile` 在引信处理前恢复 CBC 的方块回调和逐材质 STOP 命中包。该分支选择 `none` 时跳过材质粒子和材质音。轨道炮仅在显式选择 `sparks` 时叠加 CBC 命中。`CannonProjectileMixin` 按固体碰撞点所在区块发包，默认使用 CBC 原包，自选粒子继续使用现有协议。

| runClient 单发实测 | CBC 火花出生数 | 截图帧绘制数 | 整次实测绘制数 |
| --- | ---: | ---: | ---: |
| 原生 AP 实心弹，默认，铁块 | 30 | 30 | 1,601 |
| 500kg，延时撞击引信，火花，草方块 | 30 | 30 | 1,660 |
| AP 机炮弹，威力 64，火花，草方块 | 6 | 6 | 412 |

本地导出的飞鹰扫射（30 发 AP、15 发高射弹）通过实际标记调度触发，修复前后均收到 45 组 CBC 火花、生成 270 枚。三种内置战术弹完整齐射的特效包含 4 次空爆、3 次集束分散、66 次子爆及 1 次轨道命中，额外 CBC 命中包为 0。两区块视距的单发复测中，AP 实心弹和机炮弹分别收到一个命中包并绘制 30、6 枚原生火花。截图、各材质收发计数及音频回放记录见工作区[实机验证](../run/verification/cbc-impact-sparks/verification.md)。

JUnit 82/82、Python 音包 3/3、定向 GameTest 9/9，三个核爆对照用例在新世界独立运行也均通过。`dedicatedShellFirstFace` 的新增断言检查三种零穿透弹在三种粒子模式下的方块回调、包数、位置、方向和标记，以及两种 CBC 弹体从不可见发射区块飞抵玩家观察区块时实际送达的包。95 条 CBC 直接导入全部位于 `compat/cbc/`。47 个声音事件和 99 个 Ogg 在源码、展开音包、模组 JAR、音包 ZIP 中逐字节一致。

最终全量 clean build 的 GameTest 为 131/132。唯一失败项 `sustainedShoulderAndFragileBand` 在裂变林带断言记录了 `surface cut 0 and stripped crown`，单独新世界重跑也失败。该用例直接构造核破坏任务。其生产字节码和测试源码均沿用修复前版本。本轮较早的核爆并发与齐射耗时波动在最终全量中通过，最终齐射最慢 tick 为 24.221 ms。

发行 JAR SHA-256 为 `3f6cd65f86342da230698d3e5b2ea41b451f4756fc42e46674897d75155fa021`。音包 ZIP SHA-256 为 `d2f601bcc2710851c770fffd7f63154a751766b0558a5d163c880b9d76fce245`。

## R20 开火音效范围（2026-12-06）

信标即时播放和退场后交给维度队列的 `fire_sound` 均以 24F 播放。CBC 四种开火声和资源包自定义的可变范围开火声从该发的高空发射点广播 384 格。Minecraft 1.21.1 客户端将近场声源增益限制在 1.0F。轨道开火、轨道炮开火、飞鹰掠过及引擎的服务端固定半径与资源衰减距离均为 512 格，飞鹰扫射为 384 格。

离线 `test assemble` 通过 81/81 项 JUnit，音包构建器通过 3/3 项 Python 测试（`FFMPEG` 指向带 libvorbis 的版本）。独立世界的定向 `clean build` 通过 16/16 项音频、信标与齐射 GameTest，覆盖即时开火声的音量、广播半径与发射点，以及标记移除后延迟开火声的坐标、音量与半径。

发行 JAR 的 707 个条目与独立构建逐字节一致。与 R19 对比，仅 `StratagemMarkerEntity$SoundCue.class`、`ModSoundEvents.class` 与 `sounds.json` 三项不同。全部 VFX 字节码一致。源码资源、展开音包、JAR 与 ZIP 中的 47 事件清单和 99 个 Ogg 四方逐字节一致，录音和清单中的音量字段与 R19 一致。82 条 CBC 直接导入均位于 `compat/cbc/`。

| R20 产物 | SHA-256 |
| --- | --- |
| 模组 JAR | `44ae99d5145f034950b713904c9d1ca4981ad006d6e2051bd34bbccd3142fb0a` |
| 音包 ZIP | `d2f601bcc2710851c770fffd7f63154a751766b0558a5d163c880b9d76fce245` |

手工听感复核可固定高空发射点，在同一高度分别于距声源 380 格和 388 格处触发 CBC 开火声，再到近处复听。用轨道开火声在 508 格和 516 格处重复，可核对固定广播边界。

## R19 来袭音效与空爆稀疏断线（2026-12-06）

信标即时来袭音与退场后排队播放的来袭音均使用音量 6。两个路径的自定义可变范围事件均实测广播半径 96 格。三个来袭倒计时音及打击开始音的固定半径和资源衰减距离均为 96 格。空爆每条投射线有 5–9 个候选区间，无放回抽取 1–3 段。两端 16 格与 56 格预览共记录 33 条射线，单条实际覆盖率为 7.0%–36.1%，第 4 tick 可见空中烟环及地面倾斜火花。

离线 JUnit 81/81，零跳过、失败或错误。Python 音包测试 3/3。两组独立战术与音频 GameTest 共 11/11。首次完整 clean build 的 GameTest 为 131/132，并发核爆预算在第 2、9 tick 观察到两处首次变化，单独重跑为 1/1。第二次完整 clean build 的 GameTest 为 131/132。本次仅 `variedMountainLatency` 超过 35 ms 门槛，最慢 tick 为 55.635 ms，与 50.397 ms 的 JVM 垃圾回收暂停同时结束。该项首次全量为 28.006 ms，独立重跑为 28.099 ms（通过）。

| 完整帧中位数 / p95（ms） | 空爆 | 集束 | 轨道炮 | 裂变 |
|---|---:|---:|---:|---:|
| Vanilla | 2.185 / 3.137 | 2.321 / 3.336 | 1.939 / 2.808 | 3.362 / 4.138 |
| Iris、Sodium、Complementary（三次合并） | 3.630 / 4.768 | 4.196 / 5.666 | 3.563 / 4.478 | 4.703 / 5.569 |

Vanilla 三项均达标。光影端第 2、3 次均达标，第 1 次集束 p95 为 6.227 ms，同次裂变为 5.280 ms。三次合并的集束 p95 高于裂变 0.097 ms。四次共观测 45,828 帧，OpenGL 错误为零。与 R18 发行包的字节码指令比对显示，战术渲染路径中仅空爆片段采样发生变化。

发行 JAR SHA-256 为 `27d9594e80accfbfe220016a3718468ee42be5f60fa2d3cc81b1b80c6f8bdd6c`，其 707 个条目与独立 clean 构建逐字节一致。音包 ZIP SHA-256 为 `65d4556f4bcefde318a7e9cad401b222be661c4c495dd23f24160b6a0d4934c6`。源码、展开包、JAR、ZIP 中的 47 事件清单与 99 个 Ogg 逐字节一致，全部 Ogg 与 R18 相同。全仓 82 条 CBC 直接导入均在兼容包内。本轮 scratch 下 `vfx_r19_check/verification.md` 和 `benchmark.md` 附两端各 7 张 20 TPS 原图、逐帧数据与测试记录。

## R18 按落点定向的 CBC 火花（2026-12-06）

空爆保留 R17 的 4–10 条极细断续投射线和 R16 的空中水平烟环。地面恢复 R16 的直达命中小闪光、每五个索引一团淡雾及首次接地震动。集束保留原有 2–5 条带光晕的子爆速度线与第 1–5 tick 引爆窗口。空爆每处接触独立抽取奶白色、数量、速度及 4°–60° 的主轴。子爆倾角为 6°–58°，轨道炮为 4°–22°。每束内速度为该束初速的 0.74–1.24 倍。原生 CBC 火花在全粒子档每 tick 最多出生 768 枚。子爆的 5–42 枚按立方曲线抽样，在多枚载弹同时开舱时保留少数密集喷束。

离线 JUnit 81/81 通过，零跳过、错误或失败。独立战术 GameTest 为 3/3，全量离线 clean build 首次 131/132，并发核爆预算测试在第 2、6 tick 首次出现变化，超过允许的 3 tick 间隔。该项独立重跑 1/1，第二次全量 clean build 为 131/132，同一项在第 2、12 tick 首次出现变化。发行 JAR SHA-256 为 `f393ba6fa37191a77b2ec080c9376de1c7f2ed84fbff8bf5d4948e491b3db7be`，与独立 clean 构建的 707 个条目逐字节一致。音包 SHA-256 为 `d9c3f9c3a7049ee1e2de31910dc34e23d3831c93e0f24ed5c3c96ed05b2ece44`，源码、展开包、发行 JAR 与 ZIP 的 47 个声音事件和 99 个 Ogg 文件内容一致。全仓 82 条 CBC 直接导入均位于兼容包。

| 完整帧中位数 / p95（ms） | 空爆 | 集束 | 轨道炮 | 裂变 |
|---|---:|---:|---:|---:|
| Vanilla | 2.373 / 3.054 | 2.471 / 3.275 | 2.201 / 2.876 | 3.982 / 5.064 |
| Iris、Sodium、Complementary（三次合并） | 4.284 / 5.255 | 4.597 / 5.537 | 3.969 / 4.773 | 5.053 / 5.622 |

两端共观测 50,028 帧，OpenGL 错误为零。两端各有 7 张 20 TPS 原始截图，逐帧 CSV、各次着色器基准、火花方向与速度测量见本轮 scratch 下 `vfx_r18_check/benchmark.md` 和 `verification.md`。初版均匀抽取子爆数量，着色器三次合并的集束中位数 / p95 为 5.048 / 5.958 ms，裂变为 5.046 / 5.733 ms。上表使用调整数量分布后重新构建的发行 JAR。

手工复核可在平地从侧面运行 `/cbcstratagems debug impactfx airburst ~ ~16 ~35` 和 `/cbcstratagems debug impactfx airburst ~ ~56 ~70`，先观察细线，再于第 4 tick 对照各落点的倾斜方向、高度、密度与空中烟环。`/cbcstratagems debug impactfx cluster ~ ~8 ~35` 可对照子爆粗线和火花，`/cbcstratagems debug impactfx railcannon ~ ~ ~35` 可观察轨道炮向上的紧束火花。

## R17 空爆接地爆炸与四色 CBC 火花（2026-12-06）

空爆沿 4–10 条断续白线向确认接触投射，每条 3–7 段，白芯半宽 0.014–0.052 格。主爆点在抵达 tick 同时产生 2–4 条带光晕的上扬粗线、原版爆炸粒子、浅色爆烟与局部镜头冲击。16 格预览当 tick 接地，56 格预览在第 0–1 tick 接地。集束沿用第 1–5 tick 引爆窗口与原有速度线。三类特效均使用 CBC 原生火花，逐枚选择冷白、奶油、金黄或琥珀色及四种轨迹。全粒子档每 tick 上限为 960 枚。

离线 JUnit 80/80 通过，零失败、错误或跳过。独立战术 GameTest 3/3、全量离线 clean build 的 GameTest 132/132 全部通过。发行 JAR SHA-256 为 `e8cbf7a79fe810edf63922b9bd21d5d54c6f5639726cbe0e1fdace0b2f793172`，其 708 个条目与独立 clean 构建逐字节一致。音包 SHA-256 为 `d9c3f9c3a7049ee1e2de31910dc34e23d3831c93e0f24ed5c3c96ed05b2ece44`，源码、展开包、发行 JAR 与 ZIP 的 47 个事件及 99 个 Ogg 一致。82 条 CBC 直接导入均在兼容包中。

| 完整帧中位数 / p95（ms） | 空爆 | 集束 | 轨道炮 | 裂变 |
|---|---:|---:|---:|---:|
| Vanilla | 2.723 / 3.845 | 3.103 / 3.865 | 2.292 / 3.094 | 4.103 / 4.888 |
| Iris、Sodium、Complementary | 4.119 / 5.021 | 4.764 / 5.713 | 3.976 / 4.808 | 5.112 / 5.759 |

两端基准共观察 26,798 帧，GL 错误为零。三种战术效果在本次采样中的中位数和 p95 均低于裂变；着色器下集束的 p95 与裂变相差 0.046 ms。

两端的 14 张原始截图、逐帧 CSV、CBC 粒子测量与 GL 日志位于本轮 scratch 的 `vfx_r17_check/`，详见其中的 `verification.md` 和 `benchmark.md`。最终截图以 20 TPS 在世界时间同步后触发高空预览，两种高度从起爆到第 4 tick 截图均实过四个客户端 tick。四次空爆实测 13–17 处主爆点，56 格覆盖半径均为 36.21 格；最高原生火花上升 19.39 格。手工复核可从侧面依次运行 `/cbcstratagems debug impactfx airburst ~ ~16 ~35` 与 `/cbcstratagems debug impactfx airburst ~ ~56 ~70`，在首帧观察空中断线及接地粗线，随后观察烟环与分层火花。

## R16 直线速度线、空爆烟环与 CBC 火花（2026-12-06）

空爆从有偏移的爆口发出 4–10 条直线，子爆每枚 2–5 条。第一帧即显示全长，白芯和光晕随实际线长递增，中后段保持宽度，末段收成尖端。较粗主线带 1–2 条平行细线。空爆中心增加原版爆炸粒子、火核和浅色快显水平烟环。三类战术接触通过 `compat/cbc/CbcImpactSparks` 创建原生火花，单点数量、喷溅高度和锥宽各自随机，全粒子档每 tick 最多出生 768 枚。

发行 JAR SHA-256 为 `f44d0f55e1ba6ae6671e30636674bdc85f276e30c94b3fed8e8370c30de310b0`，独立 clean 构建的 706 个条目逐字节一致。离线 JUnit 78/78 通过，零跳过。音包 SHA-256 为 `d9c3f9c3a7049ee1e2de31910dc34e23d3831c93e0f24ed5c3c96ed05b2ece44`，与 R15 相同。源码、展开包、JAR 和 ZIP 的 47 个声音事件及 99 个 Ogg 文件内容一致。82 条 CBC 直接导入全部位于兼容包。

| 完整帧中位数 / p95（ms） | 空爆 | 集束 | 轨道炮 | 裂变 |
|---|---:|---:|---:|---:|
| Vanilla | 1.921 / 2.717 | 2.159 / 3.115 | 1.776 / 2.546 | 3.445 / 4.518 |
| Iris、Sodium、Complementary | 3.470 / 4.466 | 3.868 / 4.893 | 3.438 / 4.380 | 4.637 / 5.751 |

两端从发行 JAR 回放，共观察 35,609 帧，OpenGL 错误计数为零。16 格空爆首帧分别记录 614、554 次 CBC 原生火花绘制；56 格空爆的接触均在第 0–1 tick 到达，覆盖水平半径 36.21 格。两端各抽查 22 枚子爆，每枚均有 2–5 条主线，喷发后第 4 tick 的最高可见火花在不同子爆间相差约 6–7 格。

两次全量离线 clean build 分别通过 130/132 和 131/132 项 GameTest。首次失败为 `concurrentNuclearBudget`（首次变化在第 2、9 tick）和 `sustainedShoulderAndFragileBand`（表层切削计数为 0），两项在第二次全量运行及各自的独立世界中均通过。第二次全量仅 `barrageLatency` 超过 35 ms 阈值，最慢整 tick 为 41.728 ms；单独重跑仍为 41.444 ms。包含核爆预算的四项定向运行通过 3/4，核爆预算观察到单 tick 1558 次变化。独立战术套件的空爆、集束和轨道炮三项全部通过。

手工复核可在平地依次运行 `/cbcstratagems debug impactfx airburst ~ ~16 ~35`、`/cbcstratagems debug impactfx airburst ~ ~56 ~70`、`/cbcstratagems debug impactfx cluster ~ ~8 ~35` 和 `/cbcstratagems debug impactfx railcannon ~ ~ ~35`。观察空爆首帧及第 4 tick 的烟环和接地火花。14 张原始截图、逐帧 CSV、原生火花计数与 GL 日志见本次 scratch 下的 `vfx_r16_check/`。

## R15 直线残影与接触火花（2026-12-06）

空爆从已确认接触中抽取 4–10 条直线残影，优先为实体保留一条完整射线。每次闪光内实际长度越长，白芯和光晕越宽。低空接触当 tick 喷出火花；较高接触以 90 格/tick 计算视觉抵达。集束开舱发出 3–5 条短线，每枚子爆发出 2–5 条。火花使用乳白色、半透明、交叉的等宽像素条，每 tick 速度乘 0.80，触及命中平面即消失。集束仍在第 1–5 tick 引爆。

手工复核可在开阔平地依次运行 `/cbcstratagems debug impactfx airburst ~ ~16 ~35`、`/cbcstratagems debug impactfx airburst ~ ~56 ~70`、`/cbcstratagems debug impactfx cluster ~ ~8 ~35` 与 `/cbcstratagems debug impactfx railcannon ~ ~ ~35`。从侧面观察首帧的完整白芯，再观察接地后约 3 tick 的紧凑火花。

离线 JUnit 77/77 通过，零跳过。独立世界全量 clean build 通过 132/132 项 GameTest；定向重跑空爆、集束、轨道炮与并发核爆四项全部通过。发行 JAR 的 SHA-256 为 `397a6d3adfc0f74aa05978fd5673ec0c23532e4bca77e42279d45458c2a84e3c`，与独立构建的 704 个条目逐项相同。音包 ZIP 的 SHA-256 为 `d9c3f9c3a7049ee1e2de31910dc34e23d3831c93e0f24ed5c3c96ed05b2ece44`，与 R14 一致；47 个声音事件和 99 个 Ogg 文件逐字节匹配。81 条 CBC 直接导入全部位于兼容包。

Vanilla 与 Iris/Sodium/Complementary 在 16 格空爆均于第 0 tick 产生全部 52 处火花。当次分别显示 10、5 条直束。56 格空爆均显示 7 条直束，在 36.21 格水平半径内，Vanilla 的第 0、1 tick 分别触发 20、32 处火花，光影端分别为 22、30 处。两端各检查 22 枚子弹药，均发出 2–5 条直束。每组实测残影的芯宽和光晕宽度均随实际长度严格递增。

| 完整帧中位数 / p95（ms） | 空爆 | 集束 | 轨道炮 | 裂变 |
|---|---:|---:|---:|---:|
| Vanilla | 1.898 / 2.901 | 2.061 / 2.970 | 1.829 / 2.773 | 3.575 / 4.500 |
| Iris、Sodium、Complementary | 3.313 / 4.490 | 3.693 / 4.639 | 3.353 / 4.291 | 4.478 / 5.374 |

两套客户端共观察 35,092 帧，OpenGL 错误计数为零。14 张 1720 × 1040 原始截图、逐帧 CSV、两份回放日志和测试摘要位于本次 scratch 的 `vfx_r15_check/`。

## R14 空爆接地残影与碰撞火花（2026-12-06）

空爆采用 28 格/tick 的视觉飞行速度。向下的白热爆闪与长折线共享爆心，折线在到达时连接服务端确认的地形或实体端点。客户端与服务端须一同升级至协议 25，以传递实际受伤实体的接触掩码。集束开舱与子爆使用较短折线，子弹药保持打乱的 1–5 tick 引爆窗口。空爆命中、子爆与轨道炮共用随速度缩短、随寿命冷却并可反弹的火花。

离线 `test assemble` 通过 76/76 项 JUnit，零跳过。全量 `clean build` 通过 131/132 项 GameTest。唯一失败的 `concurrentNuclearBudget` 在第 2 和 7 tick 观察到两处首次变化，超过 3 tick 阈值。独立世界中重跑该项及空爆、集束和轨道炮，4/4 通过。空爆实弹覆盖实体、保护目标、160 格边界及 162 格超界；集束实测各子爆的时间与顺序。

发行 JAR SHA-256 为 `76995260f341cf6c2ad6af369f8802f8c354166af9d4ee52be9f6c66102df41c`。独立 clean 构建的 705 个 JAR 条目逐项相同。源码、展开包、JAR 与 ZIP 的 47 个声音事件及 99 个 Ogg 文件内容一致。整份音包 ZIP 的 SHA-256 与 R12b、R13 相同。全仓 81 条 CBC 直接导入均位于兼容包内。

两套客户端均直接加载发行 JAR。56 格空爆在 36.21 格水平半径内触发 52 处接触火花。Vanilla 在第 2、3 tick 各触发 28、24 处，光影端分别为 24、28 处。共观察 33,701 帧，OpenGL 错误为零。两端的三种战术效果在完整帧中位数和 p95 上均低于同端裂变基线。14 张截图、逐帧 CSV 和测试摘要位于本次 scratch 的 `vfx_r14_check/`。

| 完整帧中位数（ms） | 空爆 | 集束 | 轨道炮 | 裂变 |
| --- | ---: | ---: | ---: | ---: |
| Vanilla | 1.917 | 2.204 | 1.842 | 3.518 |
| Iris、Sodium、Complementary | 3.553 | 3.653 | 3.515 | 4.654 |

手工复核可在开阔平地从侧面观察，依次运行 `/cbcstratagems debug impactfx airburst ~ ~16 ~35`、`/cbcstratagems debug impactfx airburst ~ ~56 ~70`、`/cbcstratagems debug impactfx cluster ~ ~8 ~35` 和 `/cbcstratagems debug impactfx railcannon ~ ~ ~35`。上方空爆的第 2–3 tick 应能看到折线末端和地面喷出的火花，单枚集束弹的峰值过后约四 tick 可看到散开的金色火花。

## R13 闪光残影、高空空爆与集束并发（2026-12-06）

空爆起爆时出现 10–14 道成簇的白热残影。服务端向下检查已加载地形，默认地面半径从低空的 18 格扩展到最多 54 格。实弹的 52 个采样可含最多 12 个实际受伤实体的中心。远处的地面和目标各按三维距离触发星芒与低重力火花。集束子弹药在第 1–5 tick 内独立随机引爆，爆心残影、火核与直射火花同步出现。

两套客户端均已拍摄原始帧。56 格高空实测得到 52 个接触点，最远水平距离为 36.2 格，地面反馈在第 10–14 tick 抵达。每套截图另有同机位的高空起爆帧，可与接地帧对照。手工复核可站在开阔平地，依次执行 `/cbcstratagems debug impactfx airburst ~ ~56 ~70`、`/cbcstratagems debug impactfx cluster ~ ~8 ~35` 和 `/cbcstratagems debug impactfx railcannon ~ ~ ~35`。

| 渲染器，整帧中位数（ms） | 集束 | 空爆 | 轨道炮 | 裂变 |
| --- | ---: | ---: | ---: | ---: |
| Vanilla | 2.168 | 1.879 | 1.817 | 3.359 |
| Iris、Sodium、Complementary | 3.813 | 3.437 | 3.507 | 4.658 |

两个客户端共观察 34,173 帧，OpenGL 错误计数均为零。光影端驱动输出一次缓冲区复制诊断。截图、原始逐帧计时与构建核验均位于本次 scratch 的 `vfx_r13_check/`。离线发行构建通过 75 项 JUnit，个人音包构建器通过 3 项测试。47 个声音事件及 99 个 Ogg 文件逐字节匹配，ZIP 的 SHA-256 与 R12b 相同。

两次最终全量离线 clean build 均通过 131/132 项 GameTest。唯一失败项 `concurrentNuclearBudget` 的两处玻璃环首次变化分别出现在第 2、6 tick 和第 2、9 tick，阈值为相差最多 3 tick。该用例与空爆、集束、轨道炮、核爆粒子及高度图在独立世界的六项 clean build 中全部通过。全部 R13 用例在两次最终全量运行中均通过，包含 160 格边界与 162 格超出范围的断言。较早单列高空测试场时为 130/133，最终验收合并至已有空爆测试场。完整套件的核爆并发时序仍待排查。

## R12b 加色光学星芒（2026-12-06）

空爆爆心使用紧凑白光核与八条长短不一的细光芒，地面命中点抬高 0.32 格，绘制两条贴地长芒和四条短斜芒。每条光芒从中心向两侧和尖端渐隐，朝向由种子混合值确定。轨道炮接地点略带红色，白色破片与红白光束同时可见。手动复核可在开阔地使用 `/cbcstratagems debug impactfx airburst ~ ~9 ~32`，依次观察爆心与地面端点。

离线发行构建通过 74/74 项 JUnit，独立目录中的全量 clean build 通过 132/132 项 GameTest。JAR SHA-256 为 `be66108f60f4639d195138af6052c5ddf86f3aeccfdb1a68713d0c502c75fa42`。Vanilla 与 Iris、Sodium、Complementary 各重拍六张 1720 × 1040 截图，两次基准运行的 OpenGL 错误均为零。逐帧 CSV、截图及校验值位于 scratch 的 `vfx_r12_check/`。

| 渲染器，整帧中位数（ms） | 集束 | 空爆 | 轨道炮 | 裂变 |
| --- | ---: | ---: | ---: | ---: |
| Vanilla | 2.107 | 1.865 | 1.894 | 3.640 |
| Iris、Sodium、Complementary | 3.640 | 3.324 | 3.307 | 4.444 |

## R12 抵达阶段、音效偏移与白色星芒（2026-12-06）

非零倒计时归零后有 20 tick 的抵达阶段。前半段显示“即将抵达 00:00”，后半段显示“即将抵达”。实弹用例使用 40 tick 倒计时和 7 tick 飞行时间，在第 25 tick 播放来袭音、第 49 tick 播放提前开火音、第 53 tick 发射，第 60 tick 接触基岩并移除光柱。配置零倒计时仍可在部署当 tick 发射。正常 20 TPS 下最后一秒录音在预计落点前 40 tick 开始，约 47 tick 的音频自然跨过命中时刻。提前撤销在两 tick 内淡出。

协议 24 在发射参数中传输 `fire_sound_offset_ticks` 和可选的 `incoming_sound_offset_ticks`，有效范围为 −400 到 +200。清空来袭偏移可恢复自动值。保存、导入、导出共用扁平 JSON。命中之后的待播声音使用维度存档保存到期时刻与坐标。飞鹰集束与 500 kg 分别在投弹前 20 和 16 tick 播放一次掠过声。

集束子爆使用一团浅烟、6–8 枚粗白破片和三 tick 的星芒。空爆用 40 条下落光迹连接空中爆心与地面闪光，轨道炮保留红白光束。手动复核可投掷 500 kg 信标并将准星移至光柱，或在开阔地使用 `/cbcstratagems debug impactfx airburst ~ ~9 ~32` 观察下落和接地。截图与逐帧测量位于本次 scratch 的 `vfx_r12_check/`。

离线 JUnit 74/74、音包构建器 3/3、最终定向 GameTest 25/25 通过。81 条 CBC 导入全部位于兼容包内。JAR、ZIP 和两处资源树的 47 个声音事件及 99 个录音逐字节相同。

| 渲染器，整帧中位数（ms） | 集束 | 空爆 | 轨道炮 | 裂变 |
| --- | ---: | ---: | ---: | ---: |
| Vanilla | 2.056 | 1.858 | 1.877 | 3.388 |
| Iris、Sodium、Complementary | 3.733 | 3.218 | 3.336 | 4.622 |

两个客户端共观察 34,465 帧，OpenGL 错误均为零。集束提交四边形的中位数从 R11 的 1,294 / 1,277 降至 429 / 472。空爆闪光结束较快，最繁忙 20 tick 窗口的中位数为 9 个四边形，瞬时峰值为 412 / 417。逐帧 CSV 和两个渲染器的截图索引见 `benchmark.md` 与 `verification.md`。

全量 clean build 最终通过 131/132 项，唯一失败项为 `barrageLatency`，最慢服务端 tick 为 36.466 ms，上限为 35 ms；该用例在同一源码的 25 项定向 clean build 中测得 24.882 ms 并通过。较早两次将短倒计时单独注册测试场的全量分别通过 130/133、129/133，核爆粒子、弹坑高度图及双核预算在独立世界均通过。把同一组短倒计时断言放入已有实弹时序用例后，这三个核爆用例在最终全量运行中也均通过。所有原有断言和性能阈值保持原值。

## R11 抵达倒计时、爆炸录音与战术火花（2026-12-06）

信标按预计落点反推发射和提示音。40 tick 的实弹用例在第 12 tick 播放接近音，第 33 tick 发射，在第 40 tick 接触基岩。零倒计时首 tick 发射。轨道锁定跟踪到开火。跨齐射逆序发射、飞行中存读档、CBC 实测弹道、近炸距离和每轮一次的飞鹰音均已定向验证。

实机发现，服务端自然移除标记时，客户端最后一帧仍可能显示剩余 2 tick。原版实体抵达事件与离场处理现可保留录音尾部。两个客户端在移除后保持原增益 29 tick，提前撤销则在两 tick 内淡出。

开舱使用四个突出中高频的地雷爆炸混音，六个子爆使用裁去前导声的破片地雷与燃烧地雷瞬态，三个空爆叠加对齐的重炮与破片爆炸。47 个事件和 99 个单声道音档在源码、展开包、JAR 和 ZIP 之间逐字节一致。空爆飞行与地面接触共用 1–3 tick 时长。四档地面火花、弹跳余烬、烟层和原版爆炸在两种渲染器上均已截图。

| 渲染器，整帧中位数（ms） | 集束 | 空爆 | 轨道炮 | 裂变 |
| --- | ---: | ---: | ---: | ---: |
| Vanilla | 2.383 | 2.009 | 2.004 | 3.408 |
| Iris、Sodium、Complementary | 4.036 | 3.871 | 3.628 | 4.674 |

Vanilla 采样 20,906 帧，光影端采样 12,791 帧，OpenGL 错误计数均为零。光影端驱动对缓冲区复制和纹理采样各输出一次诊断。71 项 JUnit、3 项个人音包构建器测试、17 项定向 GameTest 通过。81 条 CBC 导入均位于兼容包。验收资料在本次 scratch 的 `vfx_r11_check/`，含 12 张原始截图、逐帧测量、播放状态及声学时域分析。手工复核可投掷轨道炮信标观察锁定和开火，或用 `/cbcstratagems debug impactfx airburst ~ ~9 ~32` 观察下落与接地。

最终离线 `test assemble` 成功。定向 `clean build` 在全新服务器中通过 20/20 项，涵盖 17 项 R11 回归和三个波动用例。全量测试首次隔离运行时，露天地形用例的床面在 Y −12，上方 Y 32–40 有其他批次留下的石顶。测试现按高度图放置床面与下半球探针。修正后相同源码的两次全量分别通过 130/131 和 128/131。前一次双核任务分别在第 2、7 tick 首次改变探针，超过 3 tick 的差值上限。最后一次双核为第 2、8 tick，齐射最慢 tick 为 37.508 ms（上限 35 ms），露天地形用例有一棵树保留了树冠。三个用例随后在定向 clean build 中全部通过，齐射最慢 tick 为 20.935 ms。断言和限值均沿用仓库设置。

## R10 战术特效、声音和信标（2026-12-06）

协议 23。开舱、子爆、空爆和轨道命中共用受预算约束的多尺度方柱、火核、明暗烟层与原版爆炸粒子。空爆破片与地面闪光按相同端点和起始时间计算 2–7 tick 的抵达时刻。三轴震动、视野变化与近场闪光保留各自的无障碍设置。飞行信标反弹并按距离滚转，落地后八瓣外壳在 14 tick 内展开。光柱与自动瞄准使用三层截面；HUD 用实际投影矩阵求准星水平行交点，在其旁边显示图标、距离与倒计时。

`fire_sound`、`incoming_sound`、`impact_sound`、`explosion_sound` 支持编辑、导出、导入和同步。近场投放、弹体接触、引信及主爆各有独立时机。500 kg 默认采用撞击引信以保留即时爆炸，7.10 秒主爆恢复原始母带。延迟引信沿用 CBC 激活几率，成功激活的实弹在接触后六 tick 播放引信声。轨道炮跟踪声使用四段完整的 2.00 秒扫频变体；客户端按发射序号去重。三个降温步骤与就绪声是本地非空间提示。

映射前测量了 58 个上游样本及六个 HEAD 母带。地雷的中位全长为 6.16 秒，95% 能量集中在前 0.80 秒。开舱使用中位长 0.35 秒且高频占 62.44% 的火箭 B 层，子爆使用中位长 0.62 秒、低频占 84.43% 的完整 A 层。空爆叠加重型爆炸与 B 层，轨道命中叠加重型爆炸与空降舱着地。47 个事件引用 99 个 44.1 kHz 单声道文件，JAR 与独立 ZIP 的音档及声音清单逐字节一致。[完整映射与来源](../resourcepacks/cbc_stratagems_hd2_audio_override/README.md)

原版与 Iris 1.8.12、Sodium 0.6.13、Complementary Reimagined r5.5.1 在 Apple M5 Ultra 上分别采样 18,717 和 11,535 帧。两个客户端均收到 52 个空爆接触点；OpenGL 错误为 0。在两端都观察到一次轨道锁定、开火及随后首个客户端 tick 的已停止状态。客户端设置的 65 tick 冷却触发三阶段提示与一次就绪提示。

| 渲染器 | 集束 | 空爆 | 轨道炮 | 裂变 |
| --- | ---: | ---: | ---: | ---: |
| Vanilla 整帧中位数（ms） | 2.384 | 2.014 | 2.037 | 3.708 |
| Iris/Sodium/Complementary 整帧中位数（ms） | 3.967 | 3.777 | 3.715 | 4.722 |

每个效果按提交四边形数选取最繁忙的连续 20 tick。12 张原始截图、逐帧 CSV、声学分析和渲染报告在本次 scratch 的 `vfx_r10_check/`。手工复核可投掷 500 kg 信标，或在开阔地用 `/cbcstratagems debug impactfx airburst ~ ~9 ~32` 观察下落破片和接触闪光。服务端定向回归涵盖实弹声音及信标落地。全量热阴影测试用现有高度图方法将露天测区布置到附近既有地形之上。

最终离线 `test assemble` 通过 69 项 JUnit。个人音效包构建器 3 项通过；定向 `clean build` 的 14 项 GameTest 全部通过，齐射最慢 tick 为 23.455 ms。使用仓库 JVM 参数的两次最终全量 `clean build` 各通过 125/126 项。一次齐射最慢 43.969 ms；另一次齐射通过（23.996 ms），山地聚变为 38.559 ms，包含一次 35.462 ms 的 G1 暂停（整 tick 上限 35 ms）。相同最终源码的 126 项测试都至少通过了一次。另用 10 ms G1 暂停目标诊断一次，通过 123/126；裂变、山地延迟和弹坑掉落数量断言出现波动。全仓 81 条 CBC 导入均在兼容包内。

## R9 集束与空爆像素特效、HD2 音效（2026-12-05）

`TacticalSparks` 使用随瞬时速度定向的方柱，每次绘制前剔除背面。全粒子档同时最多 480 枚，较低两档分别为 240、120 枚。集束子爆有成束上扬的白金破片与可弹跳一次的原生像素余烬。R9b 空爆的 52 枚下落破片按服务端端点展开。全粒子档从实际命中点均匀选取最多 21 处，在对应破片抵达的第 3–6 tick 各亮起一个像素火核与半径 1.6 格的眩光，向上弹出 6–8 枚破片，每三个落点扬起一小团尘雾。两种爆炸均使用 `FUSION_FIRE`、单四边形局部眩光、浅色 `BRIGHT_CLOUD` 和短促的距离衰减震动。手动复核可在开阔地使用 `/cbcstratagems debug impactfx cluster ~ ~8 ~32` 与 `/cbcstratagems debug impactfx airburst ~ ~9 ~32`。

经作者授权从 BAQjun/sbw-helldivers 提取了 52 个音档，固定版本为 `cd695e9687f968dac79c6bada40cc5fa2b8210b4`。65 个候选文件经 Git blob 校验、ffprobe 检查与波形测量。最终 19 个事件使用导入音频，另保留 380 mm、裂变、聚变与等离子 4 个原始母带，共 23 个事件、56 个文件。导入音频为 44.1 kHz 单声道 Vorbis Q5；解码采样峰值为 −1.550 至 −1.503 dBFS。已分别完整解码模组资源与独立包中的 56 个文件，并逐字节核对 JAR、ZIP、工作区资源与解包版资源包。双语字幕、变体衰减距离和预加载属性均由清单和测试覆盖。[上游项目](https://github.com/BAQjun/sbw-helldivers) · [音频映射、剪辑时长与安装说明](../resourcepacks/cbc_stratagems_hd2_audio_override/README.md)

离线 `test assemble`、独立副本的定向 `clean build`、67 项 JUnit、14 项定向 GameTest、2 项个人音效包构建器测试全部通过。七弹模型校验覆盖 59 个模型、8 个方块状态、27 张纹理。77 条 CBC 导入均在 `compat/cbc` 中。

原版与 Iris 1.8.12、Sodium 0.6.13、Complementary Reimagined r5.5.1 在相同相机位置、1720 × 1040 渲染目标与全粒子设置下比较。表中集束数据沿用 R9，空爆与裂变来自同场 R9b 复测。R9b 离线构建通过 67 项 JUnit 和 9 项空爆与战术弹 GameTest。下表取各效果提交四边形最多的连续 20 tick 内的逐帧中位数。整帧和特效通道均在边界等待 GPU 完成。

| 渲染器 | 效果 | 四边形 | 顶点 | 特效 ms | 整帧 ms |
| --- | --- | ---: | ---: | ---: | ---: |
| vanilla | cluster | 1196 | 4784 | 0.413 | 2.022 |
| vanilla | airburst | 160 | 640 | 0.285 | 1.897 |
| vanilla | fission | 2064 | 8256 | 1.575 | 3.216 |
| iris-sodium | cluster | 1208.5 | 4834 | 0.882 | 3.650 |
| iris-sodium | airburst | 148 | 592 | 0.346 | 3.365 |
| iris-sodium | fission | 2030 | 8120 | 1.698 | 4.460 |

八张原始截图和逐帧记录保存在本次 scratch 的 `vfx_r9_check/`，选帧已逐张复核。两套渲染器都能分辨浅色像素核心、独立方柱和地表薄雾，均报告 0 个 OpenGL 错误。源文件检查与最终解码电平保存在 `sbw_r9_audio_check/`。

## R8 集束与空爆白金火花、个人音效构建器（2026-12-05）

对照本次 scratch 的 `references/hd2_vfx/` 六张原作帧，集束子爆改为沿地表连续亮起的白光、向上扇形火花与贴地飞溅。空爆在空中产生 184 根光迹，随后按服务端掩码在真实端点上反弹。两类效果的浅雾均由低透明度 `BRIGHT_CLOUD` 生成。镜头增亮以中性白保留过曝核心，光晕和光针尾部提供暖色。实现位于 `TacticalImpactVfx`、`TacticalSparks`、`ImpactGeometry` 和 `ImpactFeedback`。实机可用 `/cbcstratagems debug impactfx cluster ~ ~8 ~32` 和 `/cbcstratagems debug impactfx airburst ~ ~9 ~32` 在开阔地复核。

`tools/build_audio_override_pack.py` 支持同名文件、JSON 映射、完整与局部替换包。FFmpeg 的路径可通过 `FFMPEG` 指定，本机默认 Homebrew FFmpeg 缺少 libvorbis，验收使用本机已有的另一套 FFmpeg。双语命令与映射示例见[个人音效包说明](../resourcepacks/cbc_stratagems_hd2_audio_override/README.md)。用有 libvorbis 的 FFmpeg 执行 `python3 -B tools/test_build_audio_override_pack.py -v` 可复测 WAV 转码、单声道采样率、解码峰值、原声回退、局部映射和转换失败时保留原 ZIP。五种输入格式的非静音样本全部解码为 44.1 kHz 单声道 Vorbis，峰值 −1.54 至 −1.51 dBFS，静音样本保持静音。发布包使用 23 个原声，均与模组 JAR 字节一致。

在独立测试世界加载本轮 JAR，以 4 tick 间隔在横向 −12、0、+12 格预览三枚集束弹筒，另在离地 9 格处预览一发空爆。原版与 Iris 1.8.12、Sodium 0.6.13、Complementary Reimagined r5.5.1 各保存四张原始截图至本次 scratch 的 `vfx_r8_check/vanilla/`、`vfx_r8_check/iris-sodium/`。逐帧对照六张 HD2 参考：峰值有纯白像素，后段可分辨独立白金光针及半透明浅雾。两个客户端分别检查 1,422 和 1,281 帧，均记录到 52 个服务端空爆接触点，OpenGL 错误均为 0。另在水平距离 122 格复核了集束闪光与火花。

`./gradlew --offline test assemble` 通过 67 项 JUnit，14 项定向 GameTest 覆盖战术弹、追踪激光、音频、流体和导入。额外的全量服务器在通过 109 项后停在批次切换，终止该临时进程后，在新世界执行离线 clean build，剩余 16 项全部通过。七弹模型校验通过（59 个模型、8 个方块状态、27 张 PNG），77 条 CBC 导入全部位于兼容包。

## R7 战术弹、轨道瞄准与音效替换包（协议 22，2026-12-05）

飞鹰集束弹采用炭黑弹筒、金黄色弹鼻与十字尾翼。轨道空爆弹采用黄铜底、拉丝银钢弹壳、黄色识别环与橙色双段弹鼻。内置飞鹰横向投放三枚弹筒，轨道空爆按 70 tick 间隔发射四轮。七弹模型校验通过，其余五种弹药的 53 个模型、状态和纹理文件均与本轮修改前的 SHA-256 一致。五弹同尺度预览位于本次 scratch 的 `preview_redrawn_shells_r7.png`。

AUTO_LOCK 在倒计时计算实际发射点，服务端保存下一发已经采样的坐标并以 double 精度同步给客户端。轨道炮从横向 42 格、高 96 格的固定位置跟随目标，射击时采用当前实体中心。命中光迹读取弹体发射时保存的起点。测试覆盖移动、重获目标、存档重载、整轮锁定以及带散布的齐射锁定。

集束开舱、地表级联、空中破片及轨道击共用体积粒子池、密度光照、暖色眩光、镜头反馈和冲击音量预算。空爆接触闪光取自服务端命中掩码。Iris 在世界合成完毕后绘制这条通道。实机复核可在开阔地部署轨道炮并在倒计时内移动目标，再用 `debug impactfx airburst` 和 `debug impactfx cluster` 观察破片抵达与烟尘消散。两套渲染器的原始帧保存在 scratch 的 `vfx_r7_check/`。

`./gradlew --offline test assemble` 生成模组 JAR 和 `build/libs/cbc_stratagems-hd2-audio-override-pack.zip`。ZIP 根目录含格式 34 的元数据、双语 23 槽映射表、MIT 许可证与完整覆盖清单。23 个文件与 JAR 内音频逐字节一致，均已用 FFmpeg 完整解码为 44.1 kHz 单声道 Vorbis。将 ZIP 放入资源包目录并启用即可。67 项 JUnit、20 项定向 GameTest 通过，77 条 CBC 导入全部位于兼容包。两套客户端均加载发布音效 ZIP；客户端激光起点、实弹生成点、命中包中的轨迹起点逐坐标完全相等，轨迹终点与服务端命中点也一致。原版渲染器与 Iris 1.8.12、Sodium 0.6.13、Complementary Reimagined r5.5.1 各保留九帧，均记录到零 OpenGL 错误。

独立临时副本中离线 `clean build` 的 125 项 GameTest 全部通过。首轮发现协议断言仍引用旧版本，并复现既有的核爆树冠用例波动；更新协议断言后，两项单独复跑与全量复跑均通过。最终工作区在 AUTO_LOCK 获得目标时消除自定义发射参数的角散布，这个分支也已在 20 项定向验收中通过。发布 JAR SHA-256 为 `775646ce8a74314dc9a650aebfcdf3075fc91f6fd02ac696b96901e1e41a48ea`，音效 ZIP 为 `71e1ce00b6b069180d4de65df83c8c788311be0863891aea949b9058f2c9629e`。

## Phase 3 战备音效（2026-12-05）

两份 Python 生成器共输出 23 个原创 MIT 单声道音效。集束开舱、子爆、空爆与轨道弹命中已接入战术效果包，子爆每客户端每 tick 最多一声。AUTO_LOCK 在目标变化时鸣响，并在最后 36 tick 内有目标时充能一次，充能状态随标记存档。编辑器新增三种开火预设，可试听完整的 2.2 秒飞鹰掠过。两项飞鹰、两项普通轨道打击和轨道炮均已设置开火声。个人替换包支持单文件覆盖，安装步骤见[双语槽位表](../resourcepacks/cbc_stratagems_hd2_audio_override/README.md)。

Java 21 离线 `test assemble` 通过 66 项 JUnit，包括资源清单、双语字幕与替换包一致性断言。13 项定向 GameTest 在临时新世界全部通过，覆盖锁定和充能时序、重载后防重播、开火音与发射点、内置战备、三种战术弹、流体药水与导入。工作区原测试世界的首轮在第 11 项后等待下一批次，已中止该轮。独立副本的离线 `clean build` 通过全部 124 项必需 GameTest。七弹模型校验通过（59 个模型、8 个方块状态、27 张 PNG），77 条 CBC 导入全部位于兼容包。

FFmpeg 逐个解码全部 23 个 Ogg Vorbis，均为 44.1 kHz 单声道、非静音，总计 2,664,816 字节，四倍过采样最高峰值 −1.52 dBFS。JAR 内逐字节核对了声音、清单、双语语言文件与战备定义。实机听感待复核，可在编辑器依次选取三个新预设，在开启字幕时呼叫飞鹰集束弹和轨道炮，再用个人包替换一个槽位并按 F3+T 重载。

## 集束、空爆与轨道炮（协议 21，2026-12-05）

新增三种专用弹、对应内置战备和双语名称。服务器配置入口为 `destruction.cluster`、`destruction.airburst`、`destruction.railcannon`。集束地表级联、掩体遮挡的空爆锥和轨道弹实体直击共用 NeoForge 保护事件。调试使用 `/cbcstratagems debug impactfx` 或 `blast`，再接 `cluster`、`airburst` 或 `railcannon`。

AUTO_LOCK 在倒计时与开火期间按最大生命值获取目标。服务端和客户端共享锁定实体 ID，斜向深红光束与倒计时 HUD 跟随目标中心。内置轨道炮以 28 格每 tick 发射。Iris 1.8.12、Sodium 0.6.13、Complementary Reimagined r5.5.1 的独立实机测试已观察到追踪、实弹直接击中劫掠兽、轨道拖迹、空爆破片和集束子爆。复核时可在开阔处放置劫掠兽和僵尸，在二者之间投下轨道炮信标，再将劫掠兽移至另一侧观察光束。

离线 `test assemble` 通过 64 项 JUnit。25 项定向服务端用例通过，包含四项新玩法用例、原有专用弹、原生 HE、齐射、流体、导入和核爆遮挡回归。模型校验覆盖七种炮弹、59 个模型、8 个方块状态和 27 张纹理。四款原有专用弹的资源哈希通过。三款新弹的四视图已在指定 scratch 目录生成并目检。主代码和测试的 77 条 CBC 导入均位于兼容包内。

全量验收首次发现核爆延时热闪用例的露天冰面上方残留了早先场景的石层。该用例现在先清出设计所需的露天条件，再保存点火地形快照，原有开阔面和背坡遮挡断言均保留。另一次全量运行中，地下拒绝投掷用例的石顶已放置，但异步天光尚未更新。该用例现在等待对应区块的照明任务完成后再检查拒绝路径。两项及早先的热阴影用例在独立服务端联合复跑通过。

最终独立副本的离线 `clean build` 中，123 项 GameTest 通过 121 项。`sustainedShoulderAndFragileBand` 在树冠／地表断言失败，`pureCraterGeometryAndLoot` 开挖 229 格并生成 48 堆掉落，触发了开挖量必须大于掉落堆数五倍的断言。两项在新服务端合并复跑均通过。与 Phase 1 独立构建比对，原有破坏包中 58 个 class 逐字节相同，变更的旧类为新增战术分派的 `StrikeDestructionManager`。工作区 JAR SHA-256 为 `4d320baadcbbcf9ea755a72c664c914d79c2c4b3f738be727ae96e6ad22fe2a5`。

## CBC 原生流体弹药水（协议 20，2026-12-05）

`projectile_stack.fluid` 可指定 `potion` 和 `bottle_type`。两项独立可选，省略的字段在导出时保持省略。编辑器选择 `create:potion` 默认使用 `minecraft:poison`，发射时缺省瓶型为 `regular`。服务端按 CBC 当前数据包的弹容量校验装量（原版 2,000 mB），并校验流体、药水 ID 及瓶型。客户端与服务端需同时升级至协议 20。

CBC 5.11.6 在液滴命中生物时施加药水效果，命中方块时生成 CBC 气体云。Create 的普通、喷溅与滞留瓶型均随液滴保留。已验证普通瓶型的中毒效果、滞留伤害药水的云对爆炸后入场生物造成伤害，以及旧格式水弹灭火。离线 JUnit 共 61 项，定向 GameTest 共 15 项，均通过。十组新增语言键中英文参数一致，主代码和测试的 77 条 CBC 导入全部位于 `compat/cbc/`。

独立副本额外执行未筛选的离线 `clean build`，最终一轮 119 项 GameTest 中 117 项通过。四项流体测试独立成批且全部通过。现有 `barrageLatency` 在不同轮次有通过和超时，最终全量轮次最慢 tick 为 40.489 ms（上限 35 ms）。`intactThermalShadow` 单独运行通过，全量运行中的露天雪和树叶断言失败。检查失败世界存档时，两处目标都在 Y=-41，上方 Y=31–40 留有石层。以上记录保留了原有破坏测试的断言和阈值。

独立客户端已在英文和简体中文的 1708×960、427×240 GUI 尺寸下验证控件布局、按名称和 ID 检索、瓶型循环及切换到熔岩或“无”时的清除逻辑。终端中文详情实测为“流体：create:potion x1000”与“伤害药水（喷溅）”。

手工复核可在编辑器选原生流体弹及 `create:potion`，按药水名或 ID 筛选，切换瓶型、保存并在终端检查详情。将流体改为熔岩或“无”后再次导出，药水和瓶型应已清除。

## 内置战备图标（2026-12-05）

内置资源共 19 张 32×32 RGB PNG。精准打击与 380 mm 高爆弹幕沿用原图，其余 17 张由 `python3 -B tools/generate_ui_assets.py` 生成。7 张飞鹰图标采用朝右下方的 Eagle-1 剪影。新增的凝固汽油弹、烟雾打击和 110 mm 火箭巢可从编辑器选择。地狱火采用 HD2 金色蘑菇云，撕裂者采用 HD1 Mk3 导弹轮廓与珊瑚红边框。

已逐张对照原图、32×32 成品及最近邻采样的 16×16 HUD 预览。对照图保存在本次任务的 scratch 目录 `preview_hd2_icons_comparison.png`。19 张 JAR 图标逐字节匹配源文件，6 项内置定义的图标路径均有效。已核对纹理目录中 96 个非图标文件的 SHA-256，其中含生成器输出的 12 张装备及 UI 纹理。离线 `test assemble` 通过 59 项 JUnit，临时项目副本的离线 `clean build` 通过全部 115 项 GameTest。炮弹校验通过 38 个模型、5 个方块状态及 21 张 PNG，兼容包外 CBC 导入为零。

客户端复核步骤：按 F3+T 重载资源，在编辑器搜索 `eagle_` 查看 7 张缩略图，再切换 GUI 缩放，对照呼叫列表与终端详情中的图标。

## 自定义战备导出与导入（协议 19）

终端可将选中的内置或自定义战备导出到客户端 `cbc_stratagems/exports/` 并复制到剪贴板，也可一次导出全部自定义战备。要把自定义设计发布为内置战备，将导出的相对路径原样放入 `src/main/resources/data/cbc_stratagems/cbc_stratagems/stratagems/`。文件名决定 ID，名称组件、图标、指令、计时与完整齐射计划保留在 JSON 中。

导入屏支持文件、剪贴板、单项预览、批量导入与编辑器草稿。每个文件或剪贴板输入上限为 256 KiB，每包最多 64 项。服务端保护数据包 ID，仅在请求覆盖时替换已有自定义文件；禁用草稿可与活动指令重叠。部分成功时，导入屏保留本地及服务端错误，全成功时返回已刷新目录并选中首个成功项。

Java 21 离线 `test assemble` 通过 59 项 JUnit。定向服务端通过 7 项 GameTest：`importModernStratagem`、`mixedImportProtectsDatapackAndCommands`、`builtInStratagemsLoad`、`pathSpeedCodecsAndBounds`、`tracerAndSubTickVolley`、`lockedOriginsAndFireSounds`、`authoritativePacket`。在独立临时构建目录运行离线 `clean build`，全部 115 项 GameTest 通过。已核对 JAR 内本功能的 26 个 class 条目及两份语言资源，新增 27 组双语键。JAR 的协议常量为 19，SHA-256 为 `030799dfbf0995f5d9b4a19a365129893f9a58f6495a45efaefb674d7e89c8bc`。源码与测试共 72 条 CBC 导入，越界为零。

待客户端手验：分别用中文和英文在较小 GUI 尺寸导出一项，打开目录并从剪贴板读回。用已有指令导入禁用草稿，再从编辑器修改指令并启用。将一个无效 JSON 与有效文件一同导入，检查错误可滚动阅读并能返回更新后的终端。

## 地狱火八角底座（第六轮，2026-12-05）

五段底座和钝顶帽均为正八角，八片梯形斜甲连接 Y=32 的宽 18 底座与 Y=36.5 的宽 9 顶帽。宽 18 截面的正面、侧面、45° 投影均为 18，22.5° 投影为 19.48306（+8.239%），外接半径 9.74153，襟翼半径 11.25。裸弹共烘焙 211 面。水平面覆盖校验逐层对照上下两段实体的截面差，检查 Y=18.5、19.25、20、37.5 的孔洞、重叠与朝向。Y=30、31.5、32 和 36.5 直接共边。

NeoForge 21.1.225 实际烘焙结果如下，单位为模型单位。横放各轴的侧向范围均为 −3.25..19.25。三种物品的七个展示视角均通过，地面视角最高 8.49316。倒置选框及碰撞箱均为 (0,0,0)..(16,24,16)，共用渲染姿态将底引信放在 Y′=30.5..32。

| 状态 | X | Y | Z |
| --- | --- | --- | --- |
| 正放、裸弹物品、底引信物品 | −3.25..19.25 | 0..37.5 | −3.25..19.25 |
| 倒置 | −3.25..19.25 | −5.5..32 | −3.25..19.25 |
| 北 / 南 | −3.25..19.25 | −3.25..19.25 | −21.5..16 / 0..37.5 |
| 东 / 西 | 0..37.5 / −21.5..16 | −3.25..19.25 | −3.25..19.25 |
| 飞行（1.25 倍） | −6.0625..22.0625 | −6.0625..22.0625 | −15.4375..31.4375 |
| 头引信物品 | −3.25..19.25 | 0..39 | −3.25..19.25 |
| 头引信附件 | 7.1875..8.8125 | 37.5..39 | 7.1875..8.8125 |
| 底引信附件 | 6.6..9.4 | 0..1.5 | 6.6..9.4 |

生成器支持 `--shell fission_shell`。先运行纹理和模型生成器，再运行 `python3 -B tools/validate_shell_models.py`。本轮检查通过 38 个 JSON 模型、5 个方块状态、21 张 PNG 和三款兄弟弹的 R4 哈希。离线 `test assemble` 通过 54 项 JUnit，两项定向 GameTest（`dedicatedShellFuzesAndPresets`、`dedicatedShellFirstFace`）均通过。独立临时构建目录的离线 `clean build` 通过全部 113 项 GameTest。产物中 191 份客户端资源与源码逐字节一致，JAR SHA-256 为 `3d0fd275d8bdd98c8ac8f604d443a2b280cdefb6621acbb5bf0aa4d88e687f54`。CBC 越界导入为 0。

三张 R6 预览位于任务 scratch 目录。渲染器的 `--r6` 可直接从资源重建，`--baked-dir` 可读取真实烘焙顶点。实机使用 Iris 1.8.12、Sodium 0.6.13 和 Complementary Reimagined r5.5.1，在石台上距倒置模型 12 格正视、约 8.5 格对角观察，每个角度复核两帧，法兰接缝和警戒带均连续。

## 地狱火底座比例（第五轮，2026-12-05）

地狱火底座宽 18，从翼根到暗钢底唇高 13.5（0.844 格）。石面倒置后，底唇占 Y′=0..0.5，完整斜纹带占 0.5..2，深炭灰肋条鼓体及两级法兰占 2..13.5。四片黄边襟翼的翼展为 22.5，尾帽顶面距地两格。三张 R5 预览已核对。

按顺序运行 `python3 -B tools/generate_shell_textures.py`、`python3 -B tools/generate_shell_models.py` 和 `python3 -B tools/validate_shell_models.py` 可重建资源并检查三款兄弟弹的 R4 哈希、斜面遮罩、贴地分层和七种物品视图。另以 NeoForge 21.1.225 实际烘焙测得正放外壳 Y=0..37.5，倒置外壳 Y′=−5.5..32。头、底引信复合物品均只抬升弹体一次，引信分别位于 Y=37.5..39 和 0..1.5。1.25 倍飞行模型沿飞行轴的端点为 −15.4375 和 31.4375，中心为 8。

离线 `test assemble` 通过 54 项 JUnit，已核对产物 JAR 中的地狱火资源。完整 GameTest 首轮通过 111/113 项。齐射计时 `barrageLatency` 测得 39.183 ms（门槛 35 ms），弹坑掉落 `pureCraterGeometryAndLoot` 测得开挖 222 格、掉落 48 堆。新服务端合并复跑这两项与 `dedicatedShellFuzesAndPresets`、`dedicatedShellFirstFace`，四项全过，齐射最慢 tick 为 31.947 ms。

## 首面触爆与四档伤害（第四轮，2026-12-05）

500kg、地狱火和撕裂者的首面触爆走同一专用弹碰撞入口，编辑器覆写正穿透可恢复 CBC 判定。常规开挖对水、岩浆按路径长度扣除 1.0、1.2 能量，含水方块保留宿主抗性。配置界面从模组列表进入，服务端 TOML 的 `destruction.damage` 按档位和伤害通道分组。[默认数值与半径定义](destruction-design.md#entity-damage-curves)

Java 21 离线 `clean test assemble build` 通过 54 项 JUnit 与全部 113 项 GameTest。裸露的满血监守者分别在距 380mm 爆心 1.5 格、距 500kg 爆心 6 格处一次死亡。首面碰撞用例断言爆炸开始时墙块仍在、起爆点位于入射面且只触发一次。核爆三个通道的峰值、0.25/1/4 威力比例与掩体用例通过。齐射 40 tick 最大 24.974 ms，四发 380mm 同 tick 为 11.072 ms。七组核爆基准最高 28.163 ms。模型校验通过 38 个模型、5 个方块状态与 21 张纹理，CBC 导入边界扫描通过。

浅埋地狱火测试的远端土层伸出模板，失败存档中其上方有邻近石台。测试床已移高，并在起爆前验证外层泥土为最高地表、下方两格为石头。保留了原有岩肩、土层、木柱和玻璃遮挡断言。

实机外观复核可在石面倒置地狱火、分别装上头引信和底引信，再切换背包与双手视角。配置可在单人世界分别切换简体中文和英文，打开对应档位调整数值，并使用 `/cbcstratagems debug blast` 验证效果。

## 常规弹坑与紧凑外波（2026-12-05）

默认 380mm 核心半径为 11.385–13.455 格，起爆时一次结算，实体范围为 22.77–26.91 格。500kg 核心半径为 26.91–31.05 格，外波分五步到达 33.6–38.8 格，比核心多约 6.7–7.8 格。贴地浅角度射线形成成簇缺口，泥土保留坑齿下方的原有支撑。固定种子 721 下，沿两个水平轴扫描，半径 12、29 的泥土坑分别出现 17、36 次同一扫描线重新进入坑内。两种常规弹在射线耗尽的外露坑面使用 CBC 数据包转化，每坐标最多一次。服务端开关为 `projectilesChangeSurroundings`。常规射线擦过方块棱角也须满足最低破坏能量。默认威力下，测试中的黑曜石地面和遮挡面均保留。[材质实测与外圈规则](destruction-design.md#craters-and-loot)

本轮 Java 21 离线 clean build 通过全部 52 项 JUnit 和 109 项 GameTest，另起专用服复跑 31 项常规、核爆和弹药用例全过。两次 `barrageLatency` 的 40 tick 最大值分别为 22.355、8.469 ms，均在 35 ms 内。全量套件的四发 380mm 整 tick 为 10.640 ms，500kg 外波均在第 5 tick 完成。与上一轮 JAR 比对，59 个已有破坏模块 class 中，仅常规半径、核心开挖和常规外波扫描三个 class 有差异。领地用例通过 Detonate 过滤半场，重力用例验证一次转化后松动的沙砾落下。客户端覆雪地形的观感留待实机复核。

复查失败现场的区块存档，`(-14717304, -37, 11436716)` 是测试场地北面的 `minecraft:barrier`，位于模板本地 z=-1。大石砖平台的检查区和空爆薄壳分别跨过北、西边界。已将夹具移入场地，并按实际抽取的半径检查石砖坑径。空爆仍逐格检查 0.95 Rc 附近的悬空薄壳，另有基岩、屏障和黑曜石后的遮挡断言。

上轮回调前，12 项常规 GameTest、17 项核爆／弹药及区块定向回归、50 项 JUnit 均通过。独立输出目录的离线 clean build 合并运行上述 29 项 GameTest 通过。常规核心按四象限原始柱顶裁掉空域，补采样限定在球内并包含该列原始柱顶。固定种子下两种半径、四种材质的中心深度和地表面积与优化前一致。

回调前的专用服基线通过 106/107 项。唯一失败项为 `barrageLatency`，500kg 起爆整 tick 为 49.014 ms（同步核心 48.739 ms），四发 380mm 整 tick 为 13.362 ms，40 tick 的 p95 为 7.755 ms。此前相同用例测得过 31.722、34.598 和 41.863 ms。35 ms 上限仍有波动，已保留原有断言。

全量复核时修正了两个核爆测试场地。枯灌木现在有有效的沙块支撑，玻璃碎裂后的邻接更新可独立于马赫波命中检查。双层玻璃平台现在高于场内已有的最高地形，避免上一批留下的高空石层被当作原地表。双 500kg 共享预算测试也在同一片净空布置两圈目标，以免单侧残余石层影响最初的扫描进度。两处核爆原失败坐标在重构前源码副本上以修正后的夹具重放均通过，其中平台重放人为恢复了残余石层。与上一轮验证 JAR 比对，18 个核爆、坑面规划及剖面 class 条目逐字节相同。

桌面手验可在同一高度的覆雪草地、木板和石砖平台中心分别运行 `/cbcstratagems debug blast 380mm` 和 `500kg`，从上方看坑缘，再沿对侧坑壁比较深度。观察雪线内凹、外伸的草皮以及坑壁圆石和裂纹石砖，再关闭 CBC 的 `projectilesChangeSurroundings` 对照同类地形。在 500kg 爆心两侧布玻璃至 45 格，观察核心外的一圈破碎和最外侧的完整玻璃。500kg 客户端火球、尘环、烟柱和云冠视觉参数仍为 20、68、58、18 格。

## C 组领地与内容模组

FTB Chunks 八组边界测试、三组连续地形、AE2 存储跨进程读档和第三方 CBC 炮弹发射已通过。Shoulder Surfing 与 JEI 完成客户端变换加载。桌面仍需复核肩射准星、FOV 脉冲及 JEI 配方视图。[版本、日志与验收范围](../research/content-mod-compatibility.md)

## A 组客户端兼容复核

已修正 Iris 活跃光影的云目标与场景采样、阴影阶段保护，以及标记光柱顶部的裁剪盒。七组客户端变换、50 项 JUnit、四项定向地形回归通过。DH 专用服开坑后实测 SQLite LOD 更新。实际图形帧、仅客户端安装 DH 的远景更新仍待桌面复核。[发布版本、证据与手工步骤](../research/optimization-mod-compatibility.md#阶段-3--a-组发布包复验与修复2026-12-01)

## B 组服务端优化模组（ScalableLux、Lithium、C2ME、FerriteCore、ModernFix、ServerCore）

已落地三项服务端修复：`RockColumns` 兼容 ScalableLux 置空的 `skyLightSources`（消除写入后 NPE 并保留高度图与光照检查）、惰性检测 Lithium `BlockListeningSection`（仅开启 `mixin.util.block_tracking=true` 时回退逐格写入）、`StratagemEnvironment` 与 `StratagemMarkerEntity` 通过 `getChunkNow` 防止跨未加载区块边界同步载入。ScalableLux、Lithium（默认与开启监听）、C2ME 单装及五模组全量同装回归均通过，FerriteCore、ModernFix、ServerCore 单装均 6/6 通过。版本、数据与复跑命令见[兼容性排查记录](../research/optimization-mod-compatibility.md#阶段-12--b-组服务端优化模组排查与修复2026-12-01)。

## 齐射发射点、弹道覆盖与开火音效（协议 18）

六种内置战备共用整轮发射点。旧 JSON 逐发计算发射点，沿用弹种属性且无开火音效。标记保存整轮和各齐射的基点，恢复后逐发重新选取落点。编辑器可清空耐久质量、穿透力和韧性以恢复默认值，也可输入资源包音效 ID 并试听。

离线 JUnit 43 项通过。`granularPenetration` 验证大炮弹与机炮弹零质量触壁、黑曜石上的质量损耗、碎裂及读档。`lockedOriginsAndFireSounds` 验证齐射及整轮锁点、随机落点、散布、读档与两类音效的逐 tick 去重。兼容包外 CBC 导入为零，JAR 已打包。客户端仍待手验中英文发射区的滚动、试听以及地面听到的距离衰减与方向。

## 核爆覆土与地表贯通

裂变和聚变以连续天然覆土厚度计算地表贯通权重。默认裂变浅埋四格保留 97.87% 权重，28.9 格达到完全封闭。JUnit 覆盖权重的单调性、浅埋取值和封闭深度。定向 GameTest `shallowHellbombBreaksOutThroughFourBlocks` 在四格覆土下直接起爆，检查坑底、外肩、土层、树干，以及基岩墙两侧的热闪光和马赫波。`continuousGeologyAndBuriedRoof` 在四分之一尺寸下检查地下洞室、承重石顶和地表方块。

## 齐射飞行、亚 tick 调度与编辑器（协议 17）

旧战备 JSON 继续沿用 CBC 弹道、烟迹、跳弹与材质命中效果。齐射可独立选滑翔、隐藏烟迹、禁止方块跳弹以及金属火花或无命中粒子。编辑器与服务端使用 CBC 曳光弹头目录，图标选择器列出已加载资源包的 PNG。间隔接受小数，速度路径按每发精确时间取点。

离线 JUnit 37 项通过。定向 GameTest `tracerAndSubTickVolley` 验证真实标记实体一次 tick 发射四弹及其落点；`cbcLaunchModifiers` 验证大炮弹和机炮弹的飞行、NBT、实体同步与命中包，以及铁块上跳弹和禁止跳弹的对照。JAR 已核对四个 Mixin 和双语资源，兼容包外 CBC 导入为零。客户端画面待手验：加载含自定义图标的资源包，搜索并选中缩略图，再对照有无烟迹、石块上的火花与无粒子命中。

<details>
<summary>本次变更文件（36 个）</summary>

| 目录 | 文件 |
| --- | --- |
| `.` | `design.md` |
| `docs/` | `implementation-plan.md`, `session-handoff.md` |
| `research/` | `cbc-source-map.md` |
| `src/main/java/com/aeroseira/cbcstratagems/client/` | `StratagemClientState.java`, `StratagemEditorScreen.java`, `StratagemTerminalScreen.java` |
| `src/main/java/com/aeroseira/cbcstratagems/compat/cbc/` | `CbcBlockImpactClient.java`, `CbcBlockImpactPacket.java`, `CbcLaunchModifiers.java`, `CbcProjectileCatalog.java`, `CbcProjectileLauncher.java` |
| `src/main/java/com/aeroseira/cbcstratagems/compat/cbc/mixin/` | `BackupBlockHitEffectMixin.java`, `BlockHitEffectMixin.java`, `CannonProjectileMixin.java`, `ProjectileFlightMixin.java` |
| `src/main/java/com/aeroseira/cbcstratagems/entity/` | `StratagemMarkerEntity.java` |
| `src/main/java/com/aeroseira/cbcstratagems/network/` | `ClientboundStratagemSaveResultPacket.java`, `ServerboundStratagemTerminalActionPacket.java` |
| `src/main/java/com/aeroseira/cbcstratagems/registry/` | `ModPackets.java` |
| `src/main/java/com/aeroseira/cbcstratagems/stratagem/` | `StratagemCustomManager.java`, `StratagemFireEntry.java`, `StratagemFirePlan.java`, `StratagemFireSchedule.java`, `StratagemImpactEffect.java`, `StratagemLaunchSpec.java`, `StratagemMotionMode.java`, `StratagemTargetingSpec.java`, `StratagemValidator.java` |
| `src/main/resources/` | `cbc_stratagems.projectiles.mixins.json` |
| `src/main/resources/assets/cbc_stratagems/lang/` | `en_us.json`, `zh_cn.json` |
| `src/main/templates/META-INF/` | `neoforge.mods.toml` |
| `src/test/java/com/aeroseira/cbcstratagems/compat/cbc/` | `VolleyGameTests.java` |
| `src/test/java/com/aeroseira/cbcstratagems/destruction/` | `NuclearDestructionGameTests.java` |
| `src/test/java/com/aeroseira/cbcstratagems/stratagem/` | `VolleyCodecTest.java` |

</details>

## 内置战备与专用 CBC 炮弹

380mm 使用 64×64 主贴图，另三弹使用 128×128 主贴图。地狱火使用八片梯形斜甲和 128×128 钢面图集。其余三弹每段由四张朝外的旋转面片围合，斜面遮罩为 64×64。

| 模型 | 主体元素 | 轮廓与头引信安装位（模型单位） |
| --- | ---: | --- |
| 380mm | 19 | 保留黄铜底环与拉丝钢壳。橄榄绿裙部至 Y=20.5，下段倾斜 22.5° 至 Y=25.5，上段倾斜 45° 至 Y=27.25，头引信落在 Y=28 的钝顶。 |
| 500kg | 19 | 放置高 48，弹身宽 7.5，后掠翼展 14.5。深炭灰弹身从 Y=38.5 以 22.5° 收束。环形头引信在 Y=46.5..48 套住暗钢尖。 |
| 发射型地狱火 | 尾段 20 个元素，八角网格 96 面 | 黄环与银灰尾帽朝 Y=0，四片黄边宽翼延伸至 Y=18.5，X/Z 均为 −3.25 至 19.25。八角装甲底座延伸至 Y=32，45° 八角斜面收至 Y=36.5，头引信落在 Y=37.5 的钝顶帽上。 |
| 撕裂者 | 18 | 放置高 48，弹身宽 6，十字翼展 14。冷白前弹体从 Y=28.5 延伸至 40，再以 22.5° 收束。银白尖与头引信在 Y=46.5..48 齐平装配。 |

四款底引信均嵌入正放时 Y=0..1.5 的 3×3 底槽。倒置地狱火的选框与碰撞箱为 (0,0,0)..(16,24,16)，尾帽内的底引信位于 Y′=30.5..32。三格弹的飞行长度为 3.3 格。

客户端复核时，可开关 Flywheel 分别检查倒置地狱火的底引信与贴地警戒带，再把三格弹横放，让头引信进入视野边缘。用物品栏、展示框和左右手对照引信装配，最后用 CBC 手装一次并观察飞行朝向与曳光。

第三轮离线验收通过 38 个模型、5 份方块状态和 21 张贴图的校验，已检查四弹总览、倒置贴地和引信装配三张预览。NeoForge 21.1.225 实际烘焙的复合物品顶点确认两款长弹的弹体为 Y=0..48，头引信为 46.5..48，底引信为 0..1.5。独立 Java 检查验证了倒置地狱火的碰撞箱、选框和引信姿态。

Java 21 构建已产出 JAR，50 项 JUnit 全部通过。全量 107 项 GameTest 首轮通过 104 项。定向复跑通过 `fairBudgetAndWaveMaterials`、`sustainedWindowKeepsHighOuterDeck` 和专用弹的 `dedicatedShellFuzesAndPresets`。`barrageLatency` 的最慢 tick 首轮 36.955 ms、复跑 50.086 ms，均超过 35 ms 门槛。在临时副本还原本轮两个 Java 类后，该基准也超限（74.872 ms）。

四个专用战备各用对应炮弹：轨道 380mm、“飞鹰”500KG、试验型地狱火炸弹和撕裂者核弹。四种炮弹沿用原注册 ID。调试 120mm 使用 CBC 原生 HE 弹，`debug_test` 保留 500kg 单发与 `→ → ↑` 指令。两张核弹图标由 `tools/generate_ui_assets.py` 生成。

六项定义均已核对中英文名称、图标、弹药和指令。离线 JUnit 34 项通过，单独运行的 `builtInStratagemsLoad` 确认服务端加载全部六项，指令前缀冲突为零。`compat/cbc/` 外的 CBC 导入为零，JAR 已打包。

此前的两个炮弹 GameTest 已覆盖引信与曳光装配、CBC 手装快照、击发后的近炸空爆、四档打击事件，以及原生 HE 的爆炸事件与实际玻璃破坏。客户端手验可在创造栏终端后取出四弹，检查物品与放置外观，再用已装引信和曳光的炮弹实炮试射，观察弹头朝向与曳光。

## 核爆弱区松土剥蚀

裂变、聚变的松土剥蚀分别渐退至名义半径 111.45、143.15 格，岩层开挖限制在半径 95.16、118.95 格的三维强区内。8 格斑块、2.8 格凹坑与逐列扰动共同决定坑缘。种子 880 下，剥蚀带 65% 处的裂变、聚变样本分别有 53%、57% 的列失去表土，到 94% 处降至 4%、7%。Java 21 离线 JUnit 通过 33 项，单独运行的 `weakBandScoursOnlyExposedSoftSoil` GameTest 验证了浅层草方块与泥土剥蚀、四类硬底岩层、遮挡和高地球界。

## 四档起爆特效的离地距离

协议 16 记录开挖前到支撑地形的最近距离。预览在创建烟团时采样一次。火球与抛散轨迹按同一距离衰减。核爆尘裙、吸入柱和贴地马赫云各自使用持续波或马赫波的到达时间。相邻悬崖可提前响应，低处烟尘仍需等到波面抵达其实际位置。火雨下落时逐 tick 检查当前位置的地形。

Java 21 离线 JUnit 通过 31 项。单独运行的 `authoritativePacket` GameTest 通过四档预设的协议往返与悬台边缘距离断言。已打包 JAR，`compat/cbc/` 外的 CBC 导入为零。画面待实机复核，可在同一平地上方 0、10、35、60、100 格依次预览裂变，侧看火球下沿、马赫云最先触地的位置、尘裙到达和吸入柱的宽度。

## 核爆地形批写与兼容性

马赫波、树冠与核坑共用分区写入器。每个实际写入的位置单独登记客户端区块同步，寻路按区段合并。清除区间之间的内部面由掩码剔除，回流或外部重新放置方块会恢复相邻的边界检查。方块实体、自定义移除回调、方块快照捕获和调试世界使用普通写入路径。

离线 JUnit 通过 23 项。通过 `-PcbcGameTestFilter` 运行的四象限马赫波、裂变空爆森林与抗性核坑三项 GameTest 共用时 2.990 秒。森林用例验证树叶第 3 tick、地表第 7 tick 到达，并按实际世界坐标验证外缘斑块。整段清空用例核对区段计数、调色板、生物群系容器、原始地形与柱顶。JAR 已打包。生产负载下的整 tick 耗时和客户端渲染器兼容性仍需单独实测。

## 核空爆的地表到达时间

核爆马赫波改用单个四象限同心环游标。每个 4×4 小片只枚举一次，按原始柱顶到爆心的最近三维距离开启，落后的低列或断开的叶片在各自球面到达时处理。脆弱半径外沿 20% 使用固定种子的片状衰减。常规炮弹继续使用原来的逐行球壳。

本轮 Java 21 离线单元测试通过 22 项。定向 GameTest 通过 2 项，覆盖下述 80 格时序、四向叶片在单次编辑预算下的中途进度、同列高低叶片的分别到达，以及达到脆弱半径高度时马赫扫描的零探测开销。四向每组 7 个等距标记，波前半径 37 时各清除 6 个，任一编辑后的四向进度差至多为 1。JAR 已打包。本轮未重跑独立的 220 格海岸场景或专用服耗时基准。

80 格裂变空爆的定向 GameTest 已通过。固定种子下，爆心旁的悬浮原木在第 1 tick 命中。受上层叶片遮挡的下层树叶在第 3 tick 被马赫波清除。正下方的四格树干在第 4–6 tick 保持完整，第 7 tick 清除并收到地表原版爆炸粒子。渐变带留下树桩，外圈白桦保留完整树干。Java 21 离线单元测试 22 项通过，JAR 已打包。实机目视复核可在同一片森林上方 80 格起爆，对照近处高塔、树冠和地表粒子的先后顺序。

## 空爆抛散物与核爆破坏分区（历史记录）

该版本四档空爆均为零条抛散轨迹。当时接地的 380mm、500kg 为 0–3 条，裂变为 20–26 条，聚变为 25–32 条。裂变与聚变的地形切深分别在约 95、119 格归零。弱区前 60% 延伸到约 146、195 格，石砖、木板和原木沿球面距离依次保留。八格连续噪声和原始地表以上的高度共同决定树干断点。后 40% 的秃树林延伸至约 180、245 格，暴露的树冠、草木和玻璃由马赫波清扫。

Java 21 离线单元测试通过 22 项。裂变和聚变的两项定向 GameTest 使用四分之一半径，核对了由内向外的断木比例、半截树干、外圈完整树干与清空到顶的树冠，并在爆心以下用同一列的两个高度验证三维球界。森林全景观感待实机复核。

## 高空核爆与云层合成

Java 21 离线验证通过 17 项单元测试和 4 项定向 GameTest。220 格空爆逐格保留海岸场景，地面实体生命值、速度与着火状态均通过断言；85 格空爆保留整片深水，持续波扣血与三维衰减公式一致。海平面聚变汽化核心海水，裂变与聚变均通过恶地高柱回归。

Fancy 与 Fabulous 的画面仍待实机目视复核。可在同一空爆位置移动相机穿过原版云层，观察发光云冠的过渡、初期火球下沿和上升后的尾烟，再回到地面与山坡核对烟根。

## 海平面起爆与恶地高柱

地表核爆从原始柱顶向下掘进。核心内的高柱与同半径的平地共用爆心基准碗底，外圈向远端原有地形平滑过渡。柱身外露侧面命中也使用地表规则。真正埋入岩层的爆点仍形成有顶洞室。

Java 21 离线 clean 构建通过 17 项 JUnit 与 91 项必需 GameTest。带 70 格高柱的恶地聚变核心在第 11 tick 完成，外圈在第 35 tick 完成，最慢整 tick 为 28.169 ms。八组基准最高为 32.723 ms。1 与 4 个规划线程在 203,391 格范围内得到相同方块状态。各场景节拍见[恶地高柱基准](destruction-design.md#sea-level-badlands-pillars)。

复核截图中的地形时，在一次性存档的恶地海岸将爆点放在 Y=63、靠近高柱侧面。分别引爆裂变与聚变，从侧面检查原柱顶、连续坑底及四周回流，再移到干燥平地，将爆点升至地表上方 70 格复核地面。客户端烟柱根部以当前碰撞面为准，可在柱顶消失后比对烟根与实际坑底。

## 单遍核爆与实测节拍

本版按欧氏半径和四象限轮转推进 4×4 地形块。核心中的水、岩浆、气泡柱及含水宿主均可清为空气，保留负破坏速度与达到配置阈值的硬块。外圈继续依据起爆快照计算透射与削坡，结构扫描高度随半径缩小。服主现有半径、抗性阈值和粒子参数继续适用。

专用服基准在 tick 间执行原版任务并补足 50 ms 节拍，记录核心、外圈、任务退出及流体和光照排空时间。协议 15 增加逐玩家的马赫波到达包，记录施加击退前的穿越 tick。服务端与客户端需同时升级。两个实连客户端在本机专用服上核对了服务端命中 tick 和坑底高度。分项结果见[破坏设计](destruction-design.md#release-benchmarks)。

## 模组地层遮挡、持续波与爆炸演出（上一版）

- 默认硬遮挡阈值为 3,600,000，负破坏速度始终免疫。测试覆盖 Create 石灰岩、锌矿、带双方块结构的终端，以及同一自定义方块在两个位置返回不同抗性的情形。服主可设阈值为 1,200 恢复黑曜石硬遮挡。
- `entityDamageShielding` 默认关闭，开启时常规与马赫波在完整掩体后保留 30% 伤害和冲量。开启时掩体也能挡住热闪和持续波。地表受热单独检查视线。
- 裂变与聚变核心半径分别为 56、76 格，持续波外缘约为 146、183 格，马赫波名义半径为 145、200 格。单一到达时间队列提交当前曲线给出的真实挖深。完整封闭的海床岩列可直接填入下落水，遇到洞口或侧面水源使用原版回流。
- Java 21 离线验收通过 15 项单测及 85 项 GameTest。默认自动规划使用四个工作线程。工作区打包实测混合山地最坏整 tick 为 18.421 ms，深水为 15.124 ms。两次构建的八组基准均低于 35 ms，整表见破坏设计。双客户端到达时刻使用无头客户端实例验证。
- 聚变底照烟、云冠、火雨和火焰翻页使用浅暖色。500kg 和 380mm 共享 0–3 条初始抛散轨迹和烟尾。500kg 的初期火球、爆闪、尘环和震动均已加强。
- 图形客户端复核可在同一地形比较 `/cbcstratagems debug impactfx 380mm` 与 `500kg`，再用 `/cbcstratagems debug blast fusion` 观察夜间云冠底色、下半柱根和尘裙贴地。构建及专用服整 tick 数据见[破坏设计](destruction-design.md#release-benchmarks)。

## 常规打击抛散物（前一轮）

- 380mm 每发 0–3 条，500kg 每发 0–4 条。两档的碎屑只从爆点抛出。裂变与聚变仍分别为 20–26 条和 25–32 条，包含从上升火球中发射的后发碎屑。
- 客户端单测对每档的接地与空爆各抽样 4,096 个种子，并用零条种子逐 tick 验证常规烟团的配额与粒子发射。离线构建通过 8 项单测和 78 项 GameTest。服务端齐射计时在默认 JVM 下两次超出 35 ms；限定 GameTest JVM 为 8 个可用处理器、2–4 GiB 堆后，工作区与独立 clean 构建分别测得 30.818 ms、30.914 ms。
- 手工复核时，在平地反复预览 `/cbcstratagems debug impactfx 500kg ~30 ~ ~` 和 `380mm`，再将起爆点升高 50 格。观察地爆的落地碎块、空爆的外射与陡升轨迹，以及抽到零条时的火球与烟雾。用 `fission`、`fusion` 对照云冠上升期间的后发碎屑。

## 爆炸威力与森林树冠回归

- 服务端配置 `destruction.powerMultiplier` 默认为 1.0，范围为 0.25–4.0。各档默认半径见服务端配置注释和中英文提示。倍率在起爆时确定。
- 新增 8 项 GameTest，覆盖实际掘深、建筑穿透、热闪与两级冲击的伤害和冲量、三种预设的高树及双层林、边缘剥离与森林性能。黑曜石和基岩阴影、起爆后的替换方块与原有空隙均有断言。
- 独立 clean 构建与仓库 `./gradlew --offline test runGameTestServer build` 各通过 78 项。20 TPS 下，发布构建的最坏整 tick 为 25.639 ms，其中双层森林为 16.124 ms，常规齐射为 15.833 ms。完整分项见[本轮基准](destruction-design.md#power-and-forest-release-measurements)。

## 水面与水下核爆回归

- 裂变与聚变用原始海床作为坑面基准。纯水和混合区段内的水均按 0.06/格计费，床面上连续的水柱在挖深与岸坡衰减中按半高计入。基岩、黑曜石、含水屏障和未知模组碰撞体在当时的实现中会投下阴影。
- 服务器在全维度共享每 tick 256 格的水下地层开挖预算，掘进时唤醒正上方的原版流体。18 格深水基准在五处检查原海床下 12 格已经回填，并等待整个覆盖范围内的流体、光照和区块工作排空。
- 新增 7 项 GameTest，覆盖 6 格浅水河床、18 格海床、18 格水中的悬浮起爆、30 格深水的水面起爆、掩体、实体三阶段伤害与客户端接地。
- Java 21 离线 clean 构建通过全部 70 项。18 格深水基准共采样 751 个整 tick，p95 为 13.515 ms，最坏 28.057 ms，流体待执行数从峰值 4,586 降至 0。对应的常规火炮基准最坏为 20.330 ms。工作区最终按指定命令再次通过全部 70 项，深水采样 829 个整 tick，p95 13.179 ms，最坏 26.220 ms，流体队列峰值 4,616 后归零。常规火炮基准最坏 49.519 ms，另一次中间运行曾测到 57.946 ms。
- 独立客户端在 18 格水深的世界实测裂变。测试服存档中的中心海床表面原为 Y=17，水面起爆后降至 Y=−15，海床起爆后降至 Y=−7，两处水面所在格的上边界均保持 Y=35。水面起爆和海床起爆在第 140 tick 的柱根都位于水面 Y=34.89，尘裙粒子分别为 414 和 499 个。复核时可从岸上侧看两次起爆，比较云颈出水与尘裙展开。第 145 tick 截图位于 `build/reports/underwater-blast/surface-145.png` 和 `submerged-145.png`。

## 核爆连续坑面与接地特效

- 协议 14 在起爆包中保留开挖前的接地判定。客户端从区块包实际发送的 `MOTION_BLOCKING` 高度向下检查碰撞面与流体，逐块排除树叶。锚点迟到时可直接在已加载坑面生成烟雾。
- 烟柱的地表追随权重平滑覆盖下半段。按实际获配的粒子名额轮换云柱各高度、BASE 与 SKIRT，尘裙翻越上坡台阶，生成期延长到演出时长的 95%。新增回归覆盖崖壁接地、开挖后迟到重放、50 格下沉连续性、爬坡与低配额下的中期出烟。
- 在与测试存档同种子的独立山地世界，裂变起爆 Y=113.5，坑底降至 Y=80。客户端第 140 tick 实测有 381 个 BASE、393 个 SKIRT 及 453 个仍追随地表的烟柱粒子。该批柱体粒子的保守垂直投影从坑底连续覆盖 65 格。同种子河谷另一次裂变在 Y=67.5 起爆，坑底降到 Y=33。第 225 tick 的原始客户端画面见 `build/reports/continuous-blast/smoke-grounded-verify.png`。
- 开启 `destruction.alterBlockMaterials` 可恢复外露面的双热源焦化。默认保留原生岩层，普通火、植被破坏、流体更新和暴露面通知独立运行。
- 裂变／聚变持续波在标称时长下分别于第 47／60 tick 扫到范围边缘。真实破坏与纯演出的尘裙下落最高实测均为 5.74 格/tick，出生超过 10 tick 的 BASE 与柱根分别达到 5.71 和 5.73 格/tick。
- 两台独立客户端在约 95／129 格处的裂变抵达为第 4／6 tick，聚变为第 3／5 tick，与服务端受击一致。高台顶裂变原点 Y=112，第 10／20 tick 实测柱根接触面为 Y=85／72。
- Java 21 最终离线构建通过全部 63 项 GameTest。五组核爆基准的最慢整 tick 分别为全石 20.466 ms、高台 17.758 ms、深水 19.531 ms、重叠 11.924 ms、倍率 2 的全石 18.094 ms。常规 500kg 与四发 380mm 混合场景的峰值为 40.218 ms，其用例时限为 50 ms。采样范围与此前基准见[破坏设计](destruction-design.md#phase-2-measurements)。
- 美术复核可在同一高台执行 `/cbcstratagems debug impactfx fusion` 和 `/cbcstratagems debug blast fusion`，侧看崖顶前冲、崖脚重新接地和坑底连续下沉。在红沙／普沙与彩色陶瓦分层处切换材质配置，比较同地形两次起爆的外露面。

## 矢量路径速度

- 协议 11 新增 `targeting.path_speed`。省略或设为 0 时，每轮按发次均分路径；正速度按齐射开始后的总时间推进，轮间等待计入距离。Java 21 的 clean build 通过 32 项必需 GameTest（原有 28 项、新增 4 项），覆盖旧 JSON、重复轮次、同时开火、旋转、端点、网络往返、校验和精确数值编辑。
- 客户端复核可将路径 X 从 −32 设到 32，每轮 3 发、间隔 20 tick，共 2 轮、重复间隔 60 tick。自动模式每轮依次取 −32、0、32。在速度框输入 8，两轮的点应依次位于 −32、−24、−16、−8、0、8；按 Esc 恢复原来三个位置。输入 12.54321 并确认后，重新打开可见完整小数，点击加号得到 13.54321。

## 机炮弹与编辑器精确输入

- CBC 5.11.6 实际 JAR 的机炮工厂、弹头组件、寿命和高射榴弹起爆路径已用 `javap` 核对，源码行号见[机炮弹调研](../research/cbc-source-map.md#机炮弹的物品入口与引信)。配置可选择穿甲弹头、高射榴弹弹头或机枪弹。传入装有弹头的弹药筒栈会保留内部组件。
- Java 21 下 `./gradlew clean build --no-daemon` 通过全部 28 项必需 GameTest（原有 24 项与新增 4 项）。覆盖目录/校验、装弹弹药筒、机炮弹的发射者、初速和第一 tick 位移，以及定时高射榴弹的原生爆炸、曳光和战备破坏事件隔离。数值输入测试覆盖字符、上下界、极长整数、负方位角回绕与浮点精度。主代码和测试中的 CBC 导入均在 `compat/cbc/`。
- 在测试世界副本的英文与简体中文客户端，用实际编辑框、按键、步进、滚动、下拉选择和画布拖动验证了修改、放弃及保存。中文客户端复核覆盖 45 个编辑器渲染帧，OpenGL 错误为 0。服务端保存的 JSON 保留了 `0.05` 散布、`42.75` 终点 X、`120.5` 终点 Z、`359.75` 固定方位角及两条齐射的独立时序。实机截图位于 `build/reports/editor-vector-input.png` 与 `build/reports/editor-autocannon-dropdown.png`，下次 clean 时清除。
- 手工复核时，选中矢量路径并在起点 X 输入 `-255.125`。回车后预览显示 `-255.13`，再点开应全选原值。输入另一个值按 Esc，检查坐标与编辑器均保留。拖动起点、滚动至速度与散布行，设置散布 `0.05` 后直接保存并重开。机炮弹可在炮弹下拉框按 `autocannon` 或 `machine_gun` 筛选。

## 打击破坏阶段 1

- 常规两档的服务端球形射线弹坑、三维球壳、遮挡伤害、掉落上限、四项配置、扩展事件与 `debug blast` 已接入。当时的常规弹坑、共享预算与后续核爆规格见[打击破坏规格](destruction-design.md)。
- Java 21 / NeoForge 21.1.225 下，两次独立 JVM 的 `./gradlew clean build --no-daemon` 均通过全部 24 个必需 GameTest。默认半径下，单发 500kg 和四发 380mm 齐射的两个 40 tick 窗口中，最慢整 tick 分别为 7.967 ms 和 8.414 ms。瞬时核心可以超出该 tick 的方块预算，同 tick 的外圈只能消费剩余额度。
- 客户端手工复核可在一次性测试世界对放置了玻璃、树叶与石墙的地面执行 `/cbcstratagems debug blast 380mm ~ ~ ~20` 和 `500kg`，比较地面与空爆对高墙、头顶玻璃和硬质掩体后方的影响，并观察坑缘水沙回落。调试命令的音效来自本模组的落点演出。用带引信的实弹单独复核 CBC 原生声音。

## 上一阶段仓库状态

- `main` 当前基线为 `0181e7d`。v0.2.0 Sprint 2 已在工作区完成，协议沿用 Sprint 1 的版本 10。
- Java 21、Minecraft 1.21.1、NeoForge 21.1.225 下，`./gradlew clean build --no-daemon` 构建成功。构建中的 GameTest 服务器运行 10 项必需测试，全部通过。
- 自动回归覆盖八个朝向的落点及固定生成方位、信标落地与 Marker 存档恢复、旧 JSON、双向通信所用的定义与玩家状态 codec、冷却倍率及调试开关、管理命令与创造栏许可证排序。

## Sprint 2 交付与复核

- 呼叫面板按 ID 显示已解锁目录，滚轮翻动溢出行；两次同步之间使用游戏时间更新冷却。F3+T 从同一份 JSON 应用 `screen`、`marker_overlay`、`input_overlay`。字段、尺寸与路径见 [主题设计 §4.3](../design.md#43-ui-主题与资源包覆盖)。
- 使用键按住时完成方向码，左侧面板立即收起，手中变为绯红环带信标球。松键后可再次按住蓄力，10 tick 半蓄、20 tick 满蓄。切槽保留待发球并取消蓄力。松键出手时，无论生成结果如何，手中装置都恢复呼叫形态，清除选定战备。
- `BeaconDeviceGameTests` 验证了 0/10/20/40 tick 的出手速度、呼叫取消与完成、切槽重蓄、生成被否决时复位，以及未解锁、冷却、地下、下界、缺少或未知战备时的拒绝路径。
- 12 张新增战备图标、4 张箭头、3 帧 16×16 信标球、数据卡及终端顶面可用 `python3 tools/generate_ui_assets.py` 再生（需 Pillow）。`python3 -B tools/generate_ui_audio.py` 可再生 9 个原创战术音效。FFmpeg / FFprobe 验证全部可解码，48 kHz 单声道，标签 `LICENSE=MIT`，最高真峰值 −4.4 dBTP，削波样本为 0，合计 83,100 字节。个人资源包可覆盖 `assets/cbc_stratagems/sounds/<事件名>.ogg`。
- 两张参考图标和五个爆炸音轨的 SHA-256 与编辑前一致。模型继承、材质变量、8 种方块状态、所有主题纹理和 PNG 尺寸均已检查；打包资源与源文件一致。CBC 导入检查通过。
- 前次独立客户端测试已覆盖连续开关 24 次、移动键抑制、滚轮翻页、金色前缀、地下拒绝、无冷却切换、绑定许可证提示及缺图回退，并在一次资源重载中读取三段新主题。
- 本轮在独立 NeoForge 客户端使用测试世界副本，核对呼叫开关、完成后持续按住、半蓄/满蓄模型、蓄力中切到另一部呼叫装置、切回重蓄及松键出手。最终实测覆盖 379 帧，待发与蓄力期间均未显示呼叫面板，录得 3 次主动开面板、3 次方向键、1 次完成和 1 次投出。第一人称待发与满蓄截图位于 `build/reports/beacon-ready.png` 和 `build/reports/beacon-charged.png`，下次 clean 时清除。
- 多人服手工复核可用中英文客户端观察同伴的拉弓动作，比较轻抛与满蓄的落点，试听连续方向键、金属球落地与打击确认。将同名 Ogg 放入个人资源包后按 F3+T，可复核声音替换。

## Sprint 1 客户端实机复核

以下交互保留给单人和专用服客户端验收。

- 在编辑器新建自定义 `vector_path` 齐射，启用相对投掷朝向，向画布上方拖动终点。切换中英文确认“前方 ↑”及 “Forward ↑”，再打开固定弹道的相对开关。测试 ESC 放弃提示、保存并重开；独立关闭其中一项，确认另一项的状态。
- 用固定方位 90° 朝北、东南各投一次，出手后转身。确认落点沿出手方向推进，炮弹从右侧出现。打击中途存档重进，观察后续落点与入射方向。
- 在远程服保持创造栏打开，让管理员新增、禁用或重载一个战备，检查绑定许可证及搜索结果随目录刷新。切换到另一台服务器，确认目录来自当前连接。
- 用两个玩家测试 `/cbcstratagems unlock @a all`、`resetcooldown @a`。已有冷却时切换 `debug nocooldown true`，确认两端终端均显示就绪且可再次呼叫，切回 `false` 后显示尚未到期的原冷却。

## 下一次会话建议切入点

1. **Sprint 3** 调研 Warium 可选依赖与条件加载。
2. **Sprint 4–5** 制作内置战备，完成单人与专用服的实机调参及版本验收。

## 爆炸视听回归的实机复核（历史记录）

- 在平地侧看 `/cbcstratagems debug impactfx fission ~ ~ ~80` 和 `fusion ~ ~ ~80`。等蘑菇云升起，观察火雨是否沿整个云冠散开，沿较重熔渣的轨迹检查火星和暗烟是否衔接，再对照旁边缓慢摆动的余烬。切换三档粒子设置，观察云冠消散时雨幕逐渐变稀。
- 聚变起爆时可从侧面观察 5–8 道带分叉的方截面电弧。第 0、3、6 tick 重新闪亮，第 9 tick 熄灭。白热弧芯外有橙金与绯红色光晕。Fancy、Fabulous 实机分别比对了 22,082,515 和 17,864,595 个前景云像素，均无串色。投影弧线在云后的采样分别有 1,010 和 1,270 个。两个模式共检查 2,561 帧，OpenGL 错误为 0。实机截图见 `build/reports/fusion-red-arcs-preview.jpg`（左为第 1 tick 的电弧，右为同次爆炸第 260 tick 的云冠）。
- 无头对照每档核爆各取 96 个种子。裂变熔渣头占火雨新生粒子的比例从 1.61% 增至 2.37%，聚变从 1.42% 增至 2.11%。单发同时存活的熔渣最多 5 块。两档均覆盖 16 个方位扇区，共享的尾迹火星间隔至少 6 tick，最大实测下降速度为 1.033 格/tick。12 发重叠时，「全部」「较少」「最少」的每 tick 新生数与存活数峰值分别为 180/2,400、90/1,200、45/600。
- 水平直视前方，将「屏幕效果」设为 100% 并允许闪光，运行 `/execute anchored eyes run cbcstratagems debug impactfx fission ^ ^ ^128`，再换用 `fusion ^ ^ ^160`。这两个距离及以内的起爆帧白光不透明度应达到 70%（ARGB 为 `0xb2ffffff`），随后立即平滑衰减，火球、星芒和激波仍应清晰可见。裂变约 10 tick 降至峰值的一半，余光偏暖，44 tick 时消退。聚变约 12–13 tick 降至峰值的一半，余光偏红橙，56 tick 时消退。在 512 格重复时闪光应较弱。固定爆点后背对它，亮度应进一步降低。开启「隐藏闪电闪光」或将「屏幕效果」设为 0，核爆眩光应关闭。
- 核爆激波加深后，用相同的白昼帧缓冲回放新旧着色器，Fancy 与 Fabulous 合计 30,136 个前景云像素串色数为 0。对照图见 `build/reports/shockwave-rim-comparison.jpg`（左旧右新，上裂变下聚变）。实机复核时，观察暖象牙色单沿、白热与浅绯橙色双沿之间的透景间隙，以及贴地尘雾和穿越时的短促边缘闪光。
- NeoForge 21.1.225 / Apple OpenGL 4.1 实测，裂变在 95.23 格处第 4 tick 穿过相机，聚变在 128.17 格处第 5 tick 穿过相机，爆音同 tick 起播。逐像素对照中，Fancy 前景云 13,607 个像素、Fabulous 前景云 16,529 个像素与染色玻璃 178,003 个像素均无冲击波串色。实机对照图位于 `build/reports/shockwave-preview.jpg`。
- 在第一人称平地面向树线，依次在前方约 95 格、128 格执行裂变和聚变预览。分别使用 Fancy、Fabulous，观察树叶、云边的方格折射、贴地白雾和越过相机时的边缘闪光。将「视场效果」或「屏幕效果」调至 0，检查视场脉冲关闭。穿过云层或隔着染色玻璃观察波面，调整窗口大小、按 F3+T，再次触发并退出世界检查资源清理。
- 固定音量，在同一听点依次预览 `500kg`、`fission`、`fusion`。聚变可用 `/cbcstratagems debug impactfx fusion ~80 ~ ~` 区分闪光时的短促电弧噼啪声和随后抵达的雷击爆音。听完整段裂变（15 秒）和聚变（20 秒），确认冲击波抵达时只有一次雷击，随后低频余震连续衰减至消失。
- 在平地执行 `/cbcstratagems debug impactfx 500kg ~30 ~ ~`，侧看爆点附近的闪光是否立即亮起，500kg 在第 10 tick 熄灭，380mm 在第 6 tick 熄灭。500kg 烟柱发射期为 200 tick，烟尾基准为 96 tick。约第 5–8 秒看炭灰色烟头是否连贯、底部是否先收窄，末缕烟应在起爆后约 11–14 秒散去。
- 依次预览四档地爆，在三档粒子设置下侧看飞溅轨迹。平地无头抽样中，380mm、500kg、裂变、聚变每发最高上冲轨迹的中位数约为 18、55、89、123 格，最远横距约为 13、52、82、115 格。上冲线在转落前结束，另有 15%–25% 的碎块沿抛物线落地。较大三档最远落点的中位数约为 100、157、193 格。
- 四档预设均已通过同位置、同 tick 的 16 发回归。在三档粒子设置下，192 个实例的种子各异，落地碎屑占 15%–25%。叠加时峰值为每 tick 180 个新粒子、2400 个存活粒子、10° 视场脉冲，声音振幅之和按各音轨峰值折算最高为 0.88。
- Fancy、Fabulous 实机连发检查覆盖 1439 帧，OpenGL 错误为 0，五种音轨均以多种音高起播。三组激波颗粒相位逐像素回放中，30,136 个前景云像素均无串色。手工复核时，在同一坐标连续触发同档爆炸，比较烟柱的高宽、倾斜方向、烟灰色调、飞散轨迹和爆音音高。
- 本轮每档抽样 4,096 个种子，380mm、500kg、裂变、聚变分别覆盖 4–9、5–11、13–23、17–28 条抛散轨迹。平地落地轨迹占 15%–30%。在粒子设置为「全部」时，从起爆至最后一个粒子消散，380mm 为 157–197 tick，500kg 为 233–280 tick。三档粒子设置下，380mm 最晚均早于 500kg 最早消散的时间。
- 独立客户端按 12 发再加 4 发测试 380mm、500kg 和混合核爆，每 tick 最多生成 180 个粒子，最多同时存活 2,400 个。打乱输入并移动相机时，6,144 次同深度或近同深度的绘制顺序检查均通过。121 个近相机采样点的透明度平滑递增。Fancy 和 Fabulous 的前景云分别核对了 1,643,024 和 1,365,255 个像素，串色均为 0，两种画质的地面接触淡化均连续，OpenGL 错误为 0。
- 在平地并排预览 `380mm` 和 `500kg`，侧看 380mm 的瞬时火光、深色烟柱和最后一缕尾烟。再在相距 0–6 格的位置连续预览 12 发以上，穿过烟柱并沿地面观察烟幕交界。在 Fancy、Fabulous 下分别隔着前景云观察空爆，并在爆炸期间调整窗口大小或按 F3+T。用相同方法叠加裂变与聚变，观察蘑菇云上升期间的后发碎屑，及裂变约 230 tick、聚变约 285 tick 时的星芒收尾。

## 常用构建命令

```bash
./gradlew clean build --no-daemon
./gradlew runGameTestServer --no-daemon
./gradlew runClient
```

Windows 使用 `gradlew.bat`。
