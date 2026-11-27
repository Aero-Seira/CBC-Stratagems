# CBC-Stratagems 会话交接记录

> 本文件仅记录**当前工作区动态状态与下一次会话的即时切入点**。
> - 架构与技术规范：[`design.md`](../design.md)
> - 代码地图、路线图与完整验收清单：[`docs/implementation-plan.md`](implementation-plan.md)
> - 开发红线与协作规则：[`AGENT.md`](../AGENT.md)

---

## 当前仓库状态

- **分支**：`main`（已包含统一时间线火力调度重建、四区编辑器二轮迭代、文档体系重构及 P1.2 技术债清理）。
- **构建状态**：`./gradlew clean build` 已通过；`compat/cbc/` 之外零 CBC 内部类导入。

### 本轮已完成事项

1. **规划与文档重构**：新建 `README.md`，重构 `AGENT.md`、`design.md`、`docs/implementation-plan.md` 与本交接文档，全部与当前代码实现对齐并确立 Phase 1–4 路线图。
2. **Phase 1（P1.2）技术债清理**：
   - `StratagemMarkerOverlay` 接入 `RegisterClientReloadListenersEvent`，`F3+T` 同步热重载 `marker_overlay`。
   - `StratagemValidator` 的 CBC `ProjectileBlock`/`FuzeItem` 判定收口到 `CbcProjectileCatalog`，恢复 `compat/cbc/` 严格包隔离。
   - `StratagemMarkerEntity` 使用 `StratagemFirePlan.CODEC` + `NbtOps.INSTANCE` 持久化 `fire_plan_snapshot`。
   - `StratagemMarkerRenderer` 移除失效的 `stratagem_marker.png` 引用，改为返回 `BeaconRenderer.BEAM_LOCATION`。

## 下一次会话建议切入点

1. **执行 0.1.0 游戏内手工验收（P1.1）**
   - 对照 [`docs/implementation-plan.md` §5](implementation-plan.md#5-核心验收与回归测试清单) 过一遍游戏内回归测试（包含 `F3+T` 热重载与 Marker 存档恢复）。
2. **推进 Phase 1（P1.3）：输入面板 HUD 主题化与基础音频补齐**
   - 升级 `StratagemInputClient.onRenderGui` 接入 `StratagemUiTheme` 并展示候选战备列表、前缀高亮与冷却状态。
   - 补齐 `sounds.json` 的 9 个默认音效资源。

## 常用构建命令

```bash
./gradlew clean build
./gradlew runClient
```

Windows 使用 `gradlew.bat`。
