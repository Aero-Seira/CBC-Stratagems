# CBC-Stratagems 会话交接记录

> 本文件仅记录**当前工作区动态状态与下一次会话的即时切入点**。
> - 架构与技术规范：[`design.md`](../design.md)
> - 代码地图、v0.2.0 开发计划与验收清单：[`docs/implementation-plan.md`](implementation-plan.md)
> - 开发红线与协作规则：[`AGENT.md`](../AGENT.md)

---

## 当前仓库状态

- **分支**：`main`（已推送基线 `00eb707`，含统一时间线重建、四区编辑器、文档重构与 P1.2 技术债清理）。
- **构建状态**：`./gradlew clean build` 通过；`compat/cbc/` 之外零 CBC 内部类导入。
- **规划状态**：已确立 **v0.2.0 初版可玩版本（内容展示优先）** 开发计划（全战备独立冷却、Debug 无冷却模式、暂缓生存模式闭环、支持纯 CBC 13 战备基座 + Warium 可选爆炸联动）。

## 下一次会话建议切入点

按 [`docs/implementation-plan.md` §4.3](implementation-plan.md#43-开发迭代拆解sprint-15) 顺序推进 **v0.2.0**：

1. **Sprint 1**：实现 `throwerYaw` 传递与 `relative_to_thrower` 相对坐标系（协议升至 `7`）、`debug.noCooldown` / `cooldownMultiplier` 服务端配置、创造栏动态绑定许可证及 `unlock` / `resetcooldown` 命令。
2. **Sprint 2**：重构 `StratagemInputClient` 为 HD2 风格左侧战备呼叫列表 HUD（接入 `StratagemUiTheme` + `F3+T` 热重载），补齐 9 个默认音效与战备图标。
3. **Sprint 3**：完成 NeoForge `1.21.1` 上 `Warium CE` / `CBC: Warium Projectiles` 制品与炮弹 ID 调研，接入条件加载机制。
4. **Sprint 4–5**：落地 13 个纯 CBC 内置战备与 Warium 联动战备 JSON，完成弹道实机调参与 v0.2.0 验收。

## 爆炸视听回归的实机复核

- 水平直视前方，将「屏幕效果」设为 100% 并允许闪光，运行 `/execute anchored eyes run cbcstratagems debug impactfx fission ^ ^ ^128`，再换用 `fusion ^ ^ ^160`。这两个距离及以内的起爆帧白光不透明度应达到 70%（ARGB 为 `0xb2ffffff`），随后立即平滑衰减，火球、星芒和激波仍应清晰可见。裂变约 10 tick 降至峰值的一半，余光偏暖，44 tick 时消退。聚变约 12–13 tick 降至峰值的一半，余光偏冷，56 tick 时消退。在 512 格重复时闪光应较弱。固定爆点后背对它，亮度应进一步降低。开启「隐藏闪电闪光」或将「屏幕效果」设为 0，核爆眩光应关闭。
- 核爆激波加深后，用相同的白昼帧缓冲回放新旧着色器，Fancy 与 Fabulous 合计 30,136 个前景云像素串色数为 0。对照图见 `build/reports/shockwave-rim-comparison.jpg`（左旧右新，上裂变下聚变）。实机复核时，观察暖象牙色单沿、浅青与白色双沿之间的透景间隙，以及贴地尘雾和穿越时的短促边缘闪光。
- NeoForge 21.1.225 / Apple OpenGL 4.1 实测，裂变在 95.23 格处第 4 tick 穿过相机，聚变在 128.17 格处第 5 tick 穿过相机，爆音同 tick 起播。逐像素对照中，Fancy 前景云 13,607 个像素、Fabulous 前景云 16,529 个像素与染色玻璃 178,003 个像素均无冲击波串色。实机对照图位于 `build/reports/shockwave-preview.jpg`。
- 在第一人称平地面向树线，依次在前方约 95 格、128 格执行裂变和聚变预览。分别使用 Fancy、Fabulous，观察树叶、云边的方格折射、贴地白雾和越过相机时的边缘闪光。将「视场效果」或「屏幕效果」调至 0，检查视场脉冲关闭。穿过云层或隔着染色玻璃观察波面，调整窗口大小、按 F3+T，再次触发并退出世界检查资源清理。
- 固定音量，在同一听点依次预览 `500kg`、`fission`、`fusion`。聚变可用 `/cbcstratagems debug impactfx fusion ~80 ~ ~` 区分闪光时的短促电弧噼啪声和随后抵达的雷击爆音。听完整段裂变（15 秒）和聚变（20 秒），确认冲击波抵达时只有一次雷击，随后低频余震连续衰减至消失。
- 在平地执行 `/cbcstratagems debug impactfx 500kg ~30 ~ ~`，从侧面观察。约第 5 秒看烟头是否连贯、略向下风侧偏，暖灰烟是否仍占主体。约第 9–12 秒看下部烟柱是否逐渐收窄、贴地扬尘是否先于上部烟团散去。
- 四档预设均已通过同位置、同 tick 的 16 发回归。在三档粒子设置下，192 个实例的种子各异，落地碎屑占 15%–25%。叠加时峰值为每 tick 180 个新粒子、2400 个存活粒子、10° 视场脉冲，声音振幅之和按各音轨峰值折算最高为 0.88。
- Fancy、Fabulous 实机连发检查覆盖 1439 帧，OpenGL 错误为 0，五种音轨均以多种音高起播。三组激波颗粒相位逐像素回放中，30,136 个前景云像素均无串色。手工复核时，在同一坐标连续触发同档爆炸，比较烟柱的高宽、倾斜方向、烟灰色调、飞散轨迹和爆音音高。
- 在平地预览 `380mm`、`500kg`，观察向上消散的火线、落地碎屑及 380mm 的黑烟尾迹（8–12 秒）。并排对照核爆的白色蘑菇云与凝结环，观察眩光消退时星芒是否连续，及其在裂变约 230 tick、聚变约 285 tick 时的收尾。爆炸过程中可转动视角经过画面边缘，并用 F3+T 检查重载。

## 常用构建命令

```bash
./gradlew clean build
./gradlew runClient
```

Windows 使用 `gradlew.bat`。
