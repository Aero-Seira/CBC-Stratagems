# CBC Stratagems personal audio override / 个人音效替换包

Minecraft 1.21.1 · NeoForge · CBC Stratagems

1. 将发布 ZIP 直接放入 `.minecraft/resourcepacks/`。Place the release ZIP directly in `.minecraft/resourcepacks/`.
2. 默认包包含 49 个事件、106 个音档。解压后可替换单个变体；请将 `pack.mcmeta` 保留在包根目录。The release contains 106 recordings across 49 events. Extract the ZIP to replace individual variants under `assets/cbc_stratagems/sounds/`.
3. 在游戏的“选项 → 资源包”启用本包并移至默认资源包上方。修改文件后按 F3+T 重载。In Options → Resource Packs, enable this pack above the defaults. Press F3+T after editing.

使用 Ogg Vorbis 编码，建议 44.1 kHz。游戏世界中的定位音必须为单声道。Use Ogg Vorbis at 44.1 kHz. World sounds require mono for positional playback.

## Build a personal ZIP / 构建个人资源包

From the repository root, run the command below with Python 3.9+ and FFmpeg built with the `libvorbis` encoder. Put WAV, MP3, OGG, FLAC or M4A files anywhere under the input directory. Name each file after an event in the table, for example `eagle_flyby.wav`. For personal audio from your Steam copy of Helldivers 2, first export the clips you have rights to use to a local folder. Community tools such as wwiseutil and vgmstream can help with Wwise bank contents and decoding audio streams.

在仓库根目录运行以下命令。需要 Python 3.9+ 和启用 `libvorbis` 的 FFmpeg。将 WAV、MP3、OGG、FLAC 或 M4A 放在输入目录或其子目录中，按下表事件命名，例如 `eagle_flyby.wav`。若使用个人 Steam 版《绝地潜兵 2》的音效，请先将有权使用的片段导出到本地目录。wwiseutil、vgmstream 等社区工具可协助读取 Wwise 音频库、解码音轨。

```sh
python3 tools/build_audio_override_pack.py --input-dir "./my audio"
```

The builder downmixes and resamples first, then encodes 44.1 kHz mono Vorbis at quality 5 and checks the decoded sample peak against −1.5 dBFS. Silent input stays silent. The default output is `build/libs/cbc_stratagems-hd2-audio-override-pack.zip`, with all release variants filling unused slots. Use a separate `--output` for your personal pack if you also run Gradle assemble. If you have several FFmpeg installations, set the `FFMPEG` environment variable to the full executable path.

工具先混为单声道并重采样，再以质量 5 编码 44.1 kHz Vorbis，解码复测 −1.5 dBFS 采样峰值。静音保持静音。默认输出到 `build/libs/cbc_stratagems-hd2-audio-override-pack.zip`，空缺槽位使用模组原声。若同时使用 Gradle assemble，可用 `--output` 为个人包另取文件名。多套 FFmpeg 共存时，可将环境变量 `FFMPEG` 设为可执行文件的完整路径。

For a partial pack, use the command below. Only the supplied slots appear in its manifest and sounds directory. Other events inherit from lower-priority packs or the mod. A JSON map associates an event stem with a path relative to the input directory. An explicit mapping also resolves multiple candidates for one event.

以下命令生成局部替换包，仅写入所提供的事件及音频，其余由较低优先级资源包或模组提供。JSON 映射以事件名为键，以输入目录内的相对路径为值。同一事件有多个候选文件时，也可用映射指定其一。

`custom_map.json`

```json
{"eagle_flyby": "aircraft/jet pass.wav", "impact_cluster": "bursts/cluster 01.flac"}
```

```sh
python3 tools/build_audio_override_pack.py --input-dir "./my audio" --map custom_map.json --only-provided --output "./personal-sounds.zip"
```

## Credits and recording map / 来源与映射

Reference recordings are used with permission from BAQjun/sbw-helldivers. HEAD denotes a CBC Stratagems original master. Paired sources are mixed before mono Vorbis encoding. [Reference revision](https://github.com/BAQjun/sbw-helldivers/tree/cd695e9687f968dac79c6bada40cc5fa2b8210b4)

| Event | Registered range (blocks) | Pack files (omit `.ogg`) | Source paths in playback order |
| --- | ---: | --- | --- |
| `ui_open` | 64 | `ui_open`, `ui_open_2`, `ui_open_3` | `ui/select_0`, `ui/select_1`, `ui/select_2` |
| `ui_close` | 64 | `ui_close` | `terminal/key_0` |
| `input` | 64 | `input`, `input_2`, `input_3`, `input_4`, `input_5`, `input_6`, `input_7`, `input_8` | `beacon/arrow_input_1`, `beacon/arrow_input_2`, `beacon/arrow_input_3`, `beacon/arrow_input_4`, `beacon/arrow_input_5`, `beacon/arrow_input_6`, `beacon/arrow_input_7`, `beacon/arrow_input_8` |
| `input_complete` | 64 | `input_complete` | `beacon/beacon_ready` |
| `input_failed` | 64 | `input_failed`, `input_failed_2` | `beacon/input_error_1`, `beacon/input_error_2` |
| `beacon_throw` | 64 | `beacon_throw` | `HEAD/beacon_throw` |
| `beacon_land` | 96 | `beacon_land` | `beacon/beacon_deploy` |
| `strike_denied` | 64 | `strike_denied` | `terminal/error` |
| `strike_start` | 96 | `strike_start` | `HEAD/strike_start` |
| `eagle_flyby` | 640 | `eagle_flyby`, `eagle_flyby_2`, `eagle_flyby_3` | `original/eagle/flyby_1`, `original/eagle/flyby_2`, `original/eagle/flyby_3` |
| `orbital_fire` | 640 | `orbital_fire`, `orbital_fire_2`, `orbital_fire_3`, `orbital_fire_4`, `orbital_fire_5` | `original/orbital_precision/fire_1`, `original/orbital_precision/fire_2`, `original/orbital_precision/fire_3`, `original/orbital_precision/fire_4`, `original/orbital_precision/fire_5` |
| `railcannon_lock` | 128 | `railcannon_lock`, `railcannon_lock_2`, `railcannon_lock_3`, `railcannon_lock_4` | `original/orbital_railcannon/lock_1`, `original/orbital_railcannon/lock_2`, `original/orbital_railcannon/lock_3`, `original/orbital_railcannon/lock_4` |
| `railcannon_charge` | 128 | `railcannon_lock`, `railcannon_lock_2`, `railcannon_lock_3`, `railcannon_lock_4` | `original/orbital_railcannon/lock_1`, `original/orbital_railcannon/lock_2`, `original/orbital_railcannon/lock_3`, `original/orbital_railcannon/lock_4` |
| `railcannon_fire` | 640 | `orbital_fire`, `orbital_fire_2`, `orbital_fire_3`, `orbital_fire_4`, `orbital_fire_5` | `original/orbital_precision/fire_1`, `original/orbital_precision/fire_2`, `original/orbital_precision/fire_3`, `original/orbital_precision/fire_4`, `original/orbital_precision/fire_5` |
| `impact_super_heavy` | 512 | `impact_super_heavy` | Solo Silo first crack/body/tail stems at 1.00/1.45/1.10, over the original 500 kg master at 0.92× speed with a 210 Hz low-pass |
| `impact_cluster` | 384 | `impact_cluster`, `impact_cluster_2`, `impact_cluster_3`, `impact_cluster_4` | `original/elemental_mine/fire_blast_0 (460 Hz) + original/ap_mine/blast_mix_06 (170 Hz)`; `original/elemental_mine/fire_blast_1 (460 Hz) + original/ap_mine/blast_mix_07 (170 Hz)`; `original/elemental_mine/fire_blast_2 (460 Hz) + original/ap_mine/blast_mix_08 (170 Hz)`; `original/elemental_mine/fire_blast_3 (460 Hz) + original/ap_mine/blast_mix_09 (170 Hz)` |
| `impact_cluster_bomblet` | 320 | `impact_cluster_bomblet`, `impact_cluster_bomblet_2`, `impact_cluster_bomblet_3`, `impact_cluster_bomblet_4`, `impact_cluster_bomblet_5`, `impact_cluster_bomblet_6` | `original/ap_mine/blast_mix_00 + original/elemental_mine/fire_blast_0 (950 Hz high-pass)`; `original/ap_mine/blast_mix_01 + original/elemental_mine/fire_blast_1 (950 Hz high-pass)`; `original/ap_mine/blast_mix_02 + original/elemental_mine/fire_blast_2 (950 Hz high-pass)`; `original/ap_mine/blast_mix_03 + original/elemental_mine/fire_blast_3 (950 Hz high-pass)`; `original/ap_mine/blast_mix_04 + original/elemental_mine/fire_blast_0 (950 Hz high-pass)`; `original/ap_mine/blast_mix_05 + original/elemental_mine/fire_blast_1 (950 Hz high-pass)` |
| `impact_strafe` | 288 | `impact_strafe`, `impact_strafe_2` through `impact_strafe_6` | Corresponding Cluster bomblet master, 135 Hz high-pass, +2.2 dB at 3.2 kHz, 47,250 Hz pitch reinterpretation, 1.55× tempo, exponential decay and a 0.24 s final fade. |
| `impact_airburst` | 384 | `impact_airburst`, `impact_airburst_2`, `impact_airburst_3` | `HEAD/impact_heavy + original/ap_mine/blast_mix_06 (peak-aligned, 330 Hz high-pass)`; `HEAD/impact_heavy + original/ap_mine/blast_mix_07 (peak-aligned, 330 Hz high-pass)`; `HEAD/impact_heavy + original/ap_mine/blast_mix_08 (peak-aligned, 330 Hz high-pass)` |
| `impact_railcannon` | 448 | `impact_railcannon` | `HEAD/impact_heavy + original/weapons_superearth/936256053` |
| `impact_heavy` | 512 | `impact_heavy` | Original 3.60 s 380 mm master, softened above 1.4 kHz |
| `hellbomb_impact` | 320 | `hellbomb_impact` | Fixed Hellbomb · `hellbomb_armed_warning_final.ogg` |
| `impact_fission` | 640 | `impact_fission` | SBW Hellbomb blast/close/low/tail/echo, variant 1 throughout, plus low-passed original fission |
| `impact_fusion` | 640 | `impact_fusion` | SBW Hellbomb blast/close/low/tail/echo, variants 4/3/2/4/2 at 0.84×, plus low-passed original fusion |
| `impact_fusion_plasma` | 448 | `impact_fusion_plasma` | `HEAD/impact_fusion_plasma` |
| `eagle_engine` | 640 | `eagle_engine`, `eagle_engine_2`, `eagle_engine_3` | `original/eagle/engine_1`, `original/eagle/engine_2`, `original/eagle/engine_3` |
| `eagle_strafe` | 640 | `eagle_strafe`, `eagle_strafe_2`, `eagle_strafe_3`, `eagle_strafe_4` | `original/eagle/strafe_1`, `original/eagle/strafe_2`, `original/eagle/strafe_3`, `original/eagle/strafe_4` |
| `eagle_smoke_impact` | 320 | `eagle_smoke_impact`, `eagle_smoke_impact_2`, `eagle_smoke_impact_3`, `eagle_smoke_impact_4` | `original/eagle/smoke_impact_1`, `original/eagle/smoke_impact_2`, `original/eagle/smoke_impact_3`, `original/eagle/smoke_impact_4` |
| `eagle_gas_impact` | 320 | `eagle_gas_impact`, `eagle_gas_impact_2`, `eagle_gas_impact_3`, `eagle_gas_impact_4` | `original/eagle/gas_impact_1`, `original/eagle/gas_impact_2`, `original/eagle/gas_impact_3`, `original/eagle/gas_impact_4` |
| `hellpod_impact` | 320 | `hellpod_impact`, `hellpod_impact_2`, `hellpod_impact_3`, `hellpod_impact_4`, `hellpod_impact_5`, `hellpod_impact_6`, `hellpod_impact_7`, `hellpod_impact_8`, `hellpod_impact_9`, `hellpod_impact_10` | `original/weapons_superearth/936256053`, `original/weapons_superearth/587120015`, `original/weapons_superearth/850611770`, `original/weapons_superearth/430321357`, `original/weapons_superearth/808153259`, `original/weapons_superearth/326667109`, `original/weapons_superearth/979257872`, `original/weapons_superearth/947032293`, `original/weapons_superearth/780676093`, `original/weapons_superearth/659654420` |
| `eagle_500kg_fuse` | 320 | `eagle_500kg_fuse` | `original/eagle_500kg/852824391` |
| `eagle_500kg_impact` | 320 | `eagle_500kg_impact`, `eagle_500kg_impact_2`, `eagle_500kg_impact_3`, `eagle_500kg_impact_4` | `original/eagle_500kg/256342392`, `original/eagle_500kg/82907214`, `original/eagle_500kg/386687583`, `original/eagle_500kg/328700094` |
| `stratagem_ready` | 64 | `stratagem_ready`, `stratagem_ready_2`, `stratagem_ready_3` | `original/stratagem_ui/343379494`, `original/stratagem_ui/1025962110`, `original/stratagem_ui/438112912` |
| `stratagem_inbound_3` | 96 | `stratagem_inbound_3` | `original/stratagem_ui/205963285` |
| `stratagem_inbound_2` | 96 | `stratagem_inbound_2` | `original/stratagem_ui/476404362` |
| `stratagem_inbound_1` | 96 | `stratagem_inbound_1`, `stratagem_inbound_1_2`, `stratagem_inbound_1_3` | `original/stratagem_ui/356476257`, `original/stratagem_ui/660182206`, `original/stratagem_ui/151524753` |
| `stratagem_cooldown_3` | 64 | `stratagem_cooldown_3` | `original/stratagem_ui/991269580` |
| `stratagem_cooldown_2` | 64 | `stratagem_cooldown_2` | `original/stratagem_ui/261668816` |
| `stratagem_cooldown_1` | 64 | `stratagem_cooldown_1` | `original/stratagem_ui/738834294` |
| `input_1` | 64 | `input` | `beacon/arrow_input_1` |
| `input_2` | 64 | `input_2` | `beacon/arrow_input_2` |
| `input_3` | 64 | `input_3` | `beacon/arrow_input_3` |
| `input_4` | 64 | `input_4` | `beacon/arrow_input_4` |
| `input_5` | 64 | `input_5` | `beacon/arrow_input_5` |
| `input_6` | 64 | `input_6` | `beacon/arrow_input_6` |
| `input_7` | 64 | `input_7` | `beacon/arrow_input_7` |
| `input_8` | 64 | `input_8` | `beacon/arrow_input_8` |
| `orbital_ems_impact` | 320 | `orbital_ems_impact`, `orbital_ems_impact_2`, `orbital_ems_impact_3` | `original/orbital_ems/26912141`, `original/orbital_ems/458447687`, `original/orbital_ems/398429810` |
| `orbital_incoming` | 384 | `orbital_incoming`, `orbital_incoming_2`, `orbital_incoming_3`, `orbital_incoming_4`, `orbital_incoming_5` | `original/orbital_precision/incoming_1`, `original/orbital_precision/incoming_2`, `original/orbital_precision/incoming_3`, `original/orbital_precision/incoming_4`, `original/orbital_precision/incoming_5` |
