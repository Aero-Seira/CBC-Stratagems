# Warium 爆炸效果与 NeoForge 1.21.1 接入调研报告

> 调研目标：评估如何将 Warium 风格的震撼爆炸演出（冲击波、蘑菇烟柱、飞溅碎片、延迟音速巨响、屏幕震动）接入 **CBC-Stratagems（Minecraft 1.21.1 / NeoForge 21.1.225 / CBC 5.11.6）**。
> 调研原则：仅记录已验证的事实与字节码证据，遵守闭源协议与 `AGENT.md` 兼容红线。

---

## 1. Warium 生态与实际 JAR 拆包核验结果

### 1.1 实测 `Warium 1.3.12.jar`（Modrinth 公开包）依赖审计

已直接拉取 Modrinth 最新 `Warium 1.3.12.jar`（13.4 MB，`/tmp` 检查后已清理）核实其 `META-INF/mods.toml`、包结构与字节码外部引用：

- **没有使用任何第三方爆炸或粒子特效引擎库**：
  - `META-INF/` 下仅有 `MANIFEST.MF` 与 `mods.toml`，**无任何 Jar-in-Jar 内嵌库**。
  - `mods.toml` 声明的唯一外部模组依赖仅有 `geckolib`（且为 `mandatory=false`，仅用于枪械/实体骨骼动画）。
  - 扫描全包 `.class` 常量池：**零引用** `aaaparticles` / `effekseer` / `photon` / `lowdragmc` / `lodestar` / `veil`。
- **Warium 核爆“艺术级”视觉效果的真实实现架构**：全部基于 **Minecraft 原生 `com.mojang.blaze3d` + 分阶段时间轴几何排版 + 分层大尺寸自定义粒子**：
  1. **原生 Blaze3D 程序化 3D 渲染**：通过 `com.mojang.blaze3d.vertex` / `systems` / `shaders` 绘制膨胀/变色的 3D 火球体与瞬间爆心强闪（类名如 `NewFireballRendererProcedure`、`BombFlashRendererProcedure`）。
  2. **分阶段时间轴 + 数学几何造型**：服务端/客户端按时间轴分阶段驱动火球膨胀、蘑菇云帽、茎柱抬升、地面基浪与冲击波环（`WariumNuclearExplosionTickProcedure`、`WariumNuclearExplosionShapesProcedure`、`WariumNuclearPlasmaProcedure`）。
  3. **分层定制粒子库（共 65 种 `TextureSheetParticle`）**：
     - 火球层：`FireballParticle`、`HugeFireballParticle`、`HugeStaticFireballParticle`、`FusionFireballParticle`、`FusionStaticFireballParticle`
     - 烟柱层：`HugeSmokeParticle`、`GroundHugeSmokeParticle`、`LargeSmokeParticle`、`FusionSmokeParticle`
     - 冲击波/尘浪层：`ShockWaveParticle`、`NuclearShockParticleParticle`、`DustWaveParticle`
     - 火星/毒气层：`HugeSparksParticle`、`ExplosionSparksParticle`、`GasCloudParticle`
  4. **配套特效实体与音效/相机反馈**：独立热浪/辐射实体（`NuclearThermalRadEntity`、`FusionHeatWaveEntity`）+ 距离延迟音效 + 相机震动。

### 1.2 Warium 生态在 NeoForge 1.21.1 的发布状态

| 项目 | 内部 Mod ID / 标识 | NeoForge 1.21.1 发布状态 | 协议 / 源码状态 | 依赖与 Gradle 接入现状 |
| --- | --- | --- | --- | --- |
| **Warium**（Modrinth 官方） | `crusty_chunks` | 仅 **Forge 1.20.1**（最新 `1.3.12`） | Modrinth 标 `All Rights Reserved`（`mods.toml` 写 AFL-3.0），闭源无仓库 | 仅可选 `geckolib`；无公开 Maven |
| **Warium CE**（社区移植版） | `crusty_chunks` / `wariumce` | CurseForge 有 **NeoForge 1.21.1** 移植包 | 闭源 | 依赖 `geckolib`；无官方公开 Maven |
| **CBC: Warium Projectiles** | `cbcwariumce-*`（1.21.1） | Modrinth 仅 **Forge 1.20.1**（MIT，最新 `1.3.6`）；CurseForge 有 **1.21.1** 移植包 | MIT（1.20.1 Modrinth），依赖 Warium 二进制 | 依赖 `create` + `createbigcannons` + `Warium` + `geckolib` |
| **WariumAPI** | `wariumapi`（`NotMCGuy/wariumapi`） | 公开记录（1.0.4 爆炸叠加）集中在 **Forge 1.20.1** | 开源桥接 API | 未确认有稳定 NeoForge `1.21.1` Maven |

### 关键结论
1. **Warium 的核爆艺术感并不是某个神秘爆炸依赖库做出来的**，而是纯原生 Minecraft `Blaze3D` 3D 球体/闪光渲染 + 多层超大粒子 + 分阶段几何时间轴的组合拳。
2. **因此我们完全不需要强依赖 Warium**：一方面可以按相同技术思路在 `CBC-Stratagems` 内实现**零外部依赖的电影级爆炸演出层**；另一方面如果希望用“可视化特效编辑器”快速做更华丽的 3D 核爆/光柱/扭曲气浪，也可评估专门的 1.21.1 开源 VFX 引擎（如 **AAA Particles / Effekseer** 或 **Photon / LDLib**）。

---

## 2. 本地 CBC 5.11.6 爆炸链路字节码证据（关键发现）

通过 `javap -c` 检查本地 Gradle 缓存中的 `createbigcannons-5.11.6+mc.1.21.1.jar`：

- `HEShellProjectile#detonate(Position)` 构造 `ShellExplosion`（继承 `CustomExplosion$Impl extends net.minecraft.world.level.Explosion`），并传入 `this`（炮弹实体）作为 `directSourceEntity`，随后调用 `CreateBigCannons.handleCustomExplosion(Level, T)`。
- `CreateBigCannons.handleCustomExplosion` 的真实执行顺序为：
  1. `IndexPlatform.onExplosionStart(level, explosion)` → **触发标准 NeoForge `ExplosionEvent.Start`**；
  2. `ProjectileDamageHooks.canDamageTerrain(...)` → 检查地形破坏权限；
  3. `explosion.explode()` → **调用原版 `Explosion#explode()`，触发标准 NeoForge `ExplosionEvent.Detonate`**；
  4. `explosion.finalizeExplosion(level.isClientSide)`；
  5. `explosion.sendExplosionToClient(player)` → 推送 `ClientboundCBCExplodePacket`，客户端生成 `ShellExplosionCloudParticle` 与 `ShellExplosionSmokeParticle`。

**架构意义**：
- **无需 Mixin，无需侵入 CBC 内部类**！
- 只要在 `CbcProjectileLauncher` 发射炮弹时给实体打上标记（如 `PersistentData` 记录战备 ID / 演出档位），服务端监听标准 NeoForge `ExplosionEvent.Detonate`，通过 `event.getExplosion().getDirectSourceEntity()` 即可精准识别“本模组发射的炮弹爆炸”，拿到真实爆点 `explosion.center()` 与威力 `explosion.radius()`，在不篡改 CBC 伤害/破甲逻辑的前提下自由叠加任何爆炸演出！

---

## 3. 三条接入路线对比

| 维度 | 路线 A：通过 `CBC: Warium Projectiles` 走数据驱动软联动 | 路线 B：反射/API 直接调用 Warium 内部爆炸类 | 路线 C：基于 `ExplosionEvent.Detonate` 自研轻量 HD2/Warium 风演出层 |
| --- | --- | --- | --- |
| **实现方式** | 玩家/测试端可选安装 `Warium CE + GeckoLib + CBC: Warium Projectiles`；本模组通过 `required_mods` 条件数据包自动启用 Warium 炮弹版战备 | `compileOnly` 引入本地 jar 或反射调用 `crusty_chunks` 内部 Procedure | 在 `CbcProjectileLauncher` 标记战备炮弹，监听 `ExplosionEvent.Detonate` 广播 `ClientboundStratagemImpactFxPacket`，客户端渲染冲击波环/火球烟柱/闪光/延迟音速巨响/屏幕震动 |
| **纯 CBC 环境效果** | 无增强（回退纯 CBC 效果） | 无增强 | **纯 CBC 开箱即有电影级爆炸演出** |
| **装入 Warium 效果** | **原生享受 Warium 全套重型炮弹与核弹/毒气/燃烧/集束特效** | 易触发重复炸方块或与 Warium 自身爆炸重叠 | 可按炮弹所属 mod 或演出配置自动避让/互补 |
| **维护与合规风险** | **极低**（零闭源代码耦合，遵循 `ProjectileBlock` 规范） | **极高**（闭源无 Maven、小版本类名易变、协议风险） | **极低**（100% 自主可控、零额外硬依赖） |
| **开发成本** | 极低（仅需给战备加载加 `required_mods` 条件 + 写 JSON） | 高（需本地反查签名、版本易碎） | 中等（2–3 天可做出高质感初版演出） |

---

## 4. 推荐落地组合方案：**「路线 C（内置基础演出） + 路线 A（Warium 可选软联动）」**

这是最兼顾“**纯 CBC 开箱展示震撼度**”与“**无缝接管 Warium 重型弹药生态**”的方案：

### 第一层（纯 CBC 基座标配）：内置轻量 `StrikeImpactFx` 演出层
1. **炮弹标记**：在 `CbcProjectileLauncher` 中给发射出的炮弹写入 `PersistentData`（或 `Entity` Tag），记录可选的演出配置 `impact_fx`（如 `preset`: `light` / `medium` / `heavy` / `super_heavy` / `none`，默认为按炮弹威力自动推导）。
2. **标准事件拦截**：监听 NeoForge `ExplosionEvent.Detonate`（服务端），若 `directSourceEntity` 带有本模组标记，向附近（例如 256 格内）玩家下发轻量网络包 `ClientboundStratagemImpactFxPacket(pos, intensity, preset)`。
3. **客户端 4 件套演出（纯视觉/听觉，不干涉 CBC 伤害）**：
   - **地面扩展冲击波环 + 高耸翻滚烟柱**：自定义客户端粒子（或增强版烟雾/火光粒子簇），500kg / 380mm 呈现标志性白色气浪环与黑烟柱；
   - **瞬时爆心闪光**：短时高亮光晕，增强远观冲击力；
   - **音速延迟爆炸声**：根据玩家距爆点距离按 `delayTicks = clamp(distance / 14, 0, 40)` 延迟播放远距离低频轰鸣；
   - **距离衰减屏幕震动**：监听 NeoForge `ViewportEvent.ComputeCameraAngles`，按距离和 `intensity` 叠加指数衰减的平滑相机抖动（客户端配置可关闭/调强度）。

### 第二层（可选增强联动）：`CBC: Warium Projectiles` 条件数据包
1. **绝不把 Warium 设为硬依赖**：保持 `build.gradle` 与 `neoforge.mods.toml` 强依赖仅限 Create + CBC + RPL。
2. **支持条件战备加载**：在 `StratagemReloadListener` 读取战备 JSON 前检查可选字段 `required_mods: ["..."]`（调用 `ModList.get().isLoaded(modId)`），未满足条件时静默跳过。
3. **即插即用**：
   - 玩家若在客户端/整合包额外放入 `GeckoLib` + `Warium CE` + `CBC: Warium Projectiles`（以及本地开发可在 `run/mods/` 放入测试）：
     - Warium 全部炮弹自动出现在编辑器炮弹下拉列表中；
     - 条件战备自动解锁（如 Warium 毒气弹版轨道毒气、燃烧弹版凝固汽油、集束弹版飞鹰集束、超重型钻地弹版 500kg）；
     - 若检测到炮弹本身已来自 Warium（如命名空间为 `crusty_chunks` / `cbcwariumce`），内置演出层默认设为 `none` 或仅保留轻微相机震动，避免双倍粒子叠加掉帧。
4. **纯视觉外部搭配（零代码成本）**：演示录制或整合包也可直接搭配 NeoForge `1.21.1` 的纯视觉爆炸模组（如 `Extreme Explosions 2` 或 `ShockWave: Explosion`），因为 CBC `ShellExplosion` 走标准 `Explosion` 与 `ExplosionEvent`，天然兼容。
