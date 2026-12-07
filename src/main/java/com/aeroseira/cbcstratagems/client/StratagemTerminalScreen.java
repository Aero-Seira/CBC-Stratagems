package com.aeroseira.cbcstratagems.client;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.client.ui.StratagemScreen;
import com.aeroseira.cbcstratagems.client.ui.StratagemUiTheme.ScreenTheme;
import com.aeroseira.cbcstratagems.network.ServerboundStratagemTerminalActionPacket;
import com.aeroseira.cbcstratagems.stratagem.StratagemCommand;
import com.aeroseira.cbcstratagems.stratagem.StratagemDefinitionSummary;
import com.aeroseira.cbcstratagems.stratagem.StratagemFireEntry;
import com.aeroseira.cbcstratagems.stratagem.StratagemFirePlan;
import com.aeroseira.cbcstratagems.stratagem.StratagemFireSchedule;
import com.aeroseira.cbcstratagems.stratagem.StratagemLaunchSpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemProjectileStackSpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemTargetingSpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemTargetingType;
import com.aeroseira.cbcstratagems.stratagem.StratagemTerminalAction;
import com.aeroseira.cbcstratagems.stratagem.StratagemTerminalEntry;
import com.aeroseira.cbcstratagems.stratagem.StratagemTrajectoryMode;
import com.aeroseira.cbcstratagems.stratagem.StratagemTrajectorySpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemTransfer;
import java.io.IOException;
import java.nio.file.Path;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 战略配备终端：左列为战备目录，中间为选中战备的火力计划详情预览，
 * 右缘一列管理操作按钮（vanilla Button）。保存/删除/禁用后由服务端重发
 * {@code ClientboundOpenStratagemTerminalPacket} 重建本屏刷新数据。
 */
public final class StratagemTerminalScreen extends StratagemScreen {
    private static final int ROW_HEIGHT = 30;
    private static final int LINE_HEIGHT = 11;
    private static final int LIST_WIDTH = 230;
    private static final int ACTION_WIDTH = 96;
    private static final int ACTION_HEIGHT = 20;
    private static final int ACTION_GAP = 4;
    private static final ResourceLocation FALLBACK_ICON = CBCStratagems.id("textures/item/stratagem_device.png");

    private static ResourceLocation lastSelectedId;

    private List<StratagemTerminalEntry> entries;
    private final boolean canCustomize;
    private final EnumMap<StratagemTerminalAction, Button> actionButtons = new EnumMap<>(StratagemTerminalAction.class);
    private Button exportButton;
    private int separatorY;
    private Component banner;
    private boolean bannerError;
    private ResourceLocation selectedId;
    private int listScroll;
    private int detailScroll;

    public StratagemTerminalScreen(List<StratagemTerminalEntry> entries, boolean canCustomize) {
        this(entries, canCustomize, lastSelectedId, null);
    }

    StratagemTerminalScreen(List<StratagemTerminalEntry> entries, boolean canCustomize, ResourceLocation selection, Component banner) {
        super(Component.translatable("screen.cbc_stratagems.terminal.title"));
        this.entries = List.copyOf(entries);
        this.canCustomize = canCustomize;
        this.selectedId = selection;
        this.banner = banner;
        ensureSelection();
    }

    void replaceEntries(List<StratagemTerminalEntry> entries) {
        this.entries = entries;
        ensureSelection();
        rebuildWidgets();
    }

    private void ensureSelection() {
        if (selectedEntry() == null) {
            selectedId = entries.isEmpty() ? null : entries.getFirst().id();
        }
    }

    @Override
    protected void init() {
        clearWidgets();
        actionButtons.clear();
        Layout layout = layout();
        if (selectedEntry() != null) {
            int row = entries.indexOf(selectedEntry()) * ROW_HEIGHT;
            int visible = layout.bottom() - layout.top() - 24;
            listScroll = Mth.clamp(listScroll, Math.max(0, row + ROW_HEIGHT - visible), row);
            lastSelectedId = selectedId;
        }
        int y = layout.top() + 4;
        int step = Math.min(ACTION_HEIGHT + ACTION_GAP, (layout.bottom() - y - 8) / 9);
        int buttonHeight = Math.min(ACTION_HEIGHT, step - 2);
        for (StratagemTerminalAction action : StratagemTerminalAction.values()) {
            Button button = Button.builder(actionLabel(action), pressed -> handleAction(action))
                    .bounds(layout.actionX(), y, ACTION_WIDTH, buttonHeight)
                    .build();
            actionButtons.put(action, addRenderableWidget(button));
            y += step;
        }
        separatorY = y + 1;
        y += 5;
        exportButton = transferButton("export", y, buttonHeight, () -> export(false));
        transferButton("export_all", y + step, buttonHeight, () -> export(true)).active =
                entries.stream().anyMatch(StratagemTerminalEntry::custom);
        transferButton("import", y + step * 2, buttonHeight, () -> minecraft.setScreen(new StratagemImportScreen())).active = canCustomize;
        transferButton("open_folder", y + step * 3, buttonHeight, () -> {
            try {
                StratagemImportScreen.openFolder();
            } catch (IOException | RuntimeException exception) {
                fileError(exception);
            }
        });
        updateButtonStates();
    }

    private Button transferButton(String key, int y, int height, Runnable action) {
        return addRenderableWidget(Button.builder(Component.translatable("screen.cbc_stratagems.terminal." + key), b -> action.run())
                .bounds(layout().actionX(), y, ACTION_WIDTH, height).build());
    }

    private void export(boolean all) {
        try {
            Path directory = StratagemImportScreen.directory();
            if (all) {
                int count = StratagemTransfer.exportAllCustom(directory, entries).size();
                banner = Component.translatable("screen.cbc_stratagems.terminal.exported_all", count);
            } else {
                var definition = selectedEntry().definition().definition();
                var file = StratagemTransfer.exportDefinition(directory, definition);
                minecraft.keyboardHandler.setClipboard(StratagemTransfer.encode(definition));
                banner = Component.translatable("screen.cbc_stratagems.terminal.exported", StratagemTransfer.relativeName(directory, file));
            }
            bannerError = false;
        } catch (IOException | RuntimeException exception) {
            fileError(exception);
        }
    }

    private void fileError(Exception exception) {
        CBCStratagems.LOGGER.warn("Stratagem export directory operation failed", exception);
        banner = Component.translatable("message.cbc_stratagems.import.io", exception.toString());
        bannerError = true;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderChrome(graphics);

        ScreenTheme theme = theme();
        Layout layout = layout();
        graphics.fill(MARGIN, layout.top(), MARGIN + layout.listWidth(), layout.bottom(), theme.panel());
        graphics.fill(layout.detailX(), layout.top(), layout.detailX() + layout.detailWidth(), layout.bottom(), theme.panel());
        graphics.fill(layout.actionX() - 6, layout.top(), this.width - MARGIN, layout.bottom(), theme.panel());

        graphics.fill(layout.actionX(), separatorY, layout.actionX() + ACTION_WIDTH, separatorY + 1, theme.muted());
        renderList(graphics, layout, theme, mouseX, mouseY);
        renderDetails(graphics, layout, theme);
        if (banner != null) {
            int x = layout.detailX(), y = layout.bottom() - 18;
            graphics.fill(x, y, x + layout.detailWidth(), layout.bottom(), theme.selected());
            drawClipped(graphics, banner, x + 4, y + 5, layout.detailWidth() - 8, bannerError ? theme.danger() : theme.text());
            if (mouseX >= x && mouseX < x + layout.detailWidth() && mouseY >= y && mouseY < layout.bottom()) {
                graphics.renderTooltip(font, font.split(banner, Math.min(300, width - 30)), mouseX, mouseY);
            }
        }
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // 背景由 renderChrome 统一绘制。
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        Layout layout = layout();
        if (button == 0
                && mouseX >= MARGIN && mouseX < MARGIN + layout.listWidth()
                && mouseY >= layout.top() + 24 && mouseY < layout.bottom()) {
            int index = ((int)mouseY - (layout.top() + 24) + listScroll) / ROW_HEIGHT;
            if (index >= 0 && index < entries.size()) {
                selectedId = entries.get(index).id();
                lastSelectedId = selectedId;
                detailScroll = 0;
                updateButtonStates();
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        Layout layout = layout();
        if (mouseX >= MARGIN && mouseX < MARGIN + layout.listWidth() && mouseY >= layout.top() && mouseY < layout.bottom()) {
            int contentHeight = layout.bottom() - layout.top() - 24;
            listScroll = Mth.clamp(listScroll - (int)(scrollY * ROW_HEIGHT), 0, Math.max(0, entries.size() * ROW_HEIGHT - contentHeight));
            return true;
        }
        if (mouseX >= layout.detailX() && mouseX < layout.detailX() + layout.detailWidth() && mouseY >= layout.top() + 60 && mouseY < layout.bottom()) {
            List<DetailLine> lines = detailLines(selectedEntry());
            int contentHeight = layout.bottom() - (layout.top() + 60) - (banner == null ? 8 : 20);
            detailScroll = Mth.clamp(detailScroll - (int)(scrollY * LINE_HEIGHT * 2), 0, Math.max(0, lines.size() * LINE_HEIGHT - contentHeight));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private void renderList(GuiGraphics graphics, Layout layout, ScreenTheme theme, int mouseX, int mouseY) {
        int x = MARGIN;
        int y = layout.top();
        int width = layout.listWidth();
        int bottom = layout.bottom();

        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.terminal.server_entries", entries.size()), x + 8, y + 8, theme.muted(), false);
        int contentTop = y + 24;
        int contentHeight = bottom - contentTop;
        listScroll = Mth.clamp(listScroll, 0, Math.max(0, entries.size() * ROW_HEIGHT - contentHeight));

        graphics.enableScissor(x, contentTop, x + width, bottom);
        for (int i = 0; i < entries.size(); i++) {
            StratagemTerminalEntry entry = entries.get(i);
            int rowY = contentTop + i * ROW_HEIGHT - listScroll;
            if (rowY > bottom || rowY + ROW_HEIGHT < contentTop) {
                continue;
            }

            boolean selected = entry.id().equals(selectedId);
            boolean hovered = mouseX >= x && mouseX < x + width && mouseY >= rowY && mouseY < rowY + ROW_HEIGHT;
            if (selected) {
                graphics.fill(x + 4, rowY + 2, x + width - 4, rowY + ROW_HEIGHT - 2, theme.selected());
            } else if (hovered) {
                graphics.fill(x + 4, rowY + 2, x + width - 4, rowY + ROW_HEIGHT - 2, theme.hovered());
            }
            ResourceLocation icon = entry.icon() == null ? FALLBACK_ICON : entry.icon();
            graphics.blit(icon, x + 10, rowY + 7, 16, 16, 0.0F, 0.0F, 32, 32, 32, 32);
            drawClipped(graphics, entry.name(), x + 32, rowY + 5, width - 40, entry.disabled() ? theme.disabled() : theme.text());
            drawClipped(graphics, entry.custom()
                    ? Component.translatable("screen.cbc_stratagems.terminal.custom")
                    : Component.translatable("screen.cbc_stratagems.terminal.builtin"), x + 32, rowY + 17, width - 40, theme.muted());
        }
        graphics.disableScissor();

        if (entries.isEmpty()) {
            graphics.drawCenteredString(this.font, Component.translatable("screen.cbc_stratagems.terminal.empty"), x + width / 2, (contentTop + bottom) / 2, theme.muted());
        }
    }

    private void renderDetails(GuiGraphics graphics, Layout layout, ScreenTheme theme) {
        int x = layout.detailX();
        int y = layout.top();
        int width = layout.detailWidth();
        StratagemTerminalEntry entry = selectedEntry();

        Component permission = canCustomize
                ? Component.translatable("screen.cbc_stratagems.terminal.permission.enabled")
                : Component.translatable("screen.cbc_stratagems.terminal.permission.denied");
        graphics.drawString(this.font, permission, x + width - 8 - this.font.width(permission), y + 8, canCustomize ? theme.text() : theme.disabled(), false);

        if (entry == null) {
            drawClipped(graphics, Component.translatable("screen.cbc_stratagems.terminal.empty"), x + 12, y + 12, width - 24, theme.muted());
            return;
        }

        ResourceLocation icon = entry.icon() == null ? FALLBACK_ICON : entry.icon();
        graphics.blit(icon, x + 12, y + 10, 24, 24, 0.0F, 0.0F, 32, 32, 32, 32);
        drawClipped(graphics, entry.name(), x + 44, y + 10, width - 56, theme.text());
        drawClipped(graphics, Component.literal(entry.id().toString()), x + 44, y + 22, width - 56, theme.muted());
        drawClipped(graphics, statusText(entry.definition()), x + 44, y + 34, width - 56, statusColor(entry.definition(), theme));

        List<DetailLine> lines = detailLines(entry);
        int contentTop = y + 60;
        int contentBottom = layout.bottom() - (banner == null ? 8 : 20);
        detailScroll = Mth.clamp(detailScroll, 0, Math.max(0, lines.size() * LINE_HEIGHT - (contentBottom - contentTop)));

        graphics.enableScissor(x, contentTop, x + width, contentBottom);
        int lineY = contentTop - detailScroll;
        for (DetailLine line : lines) {
            if (lineY + LINE_HEIGHT >= contentTop && lineY <= contentBottom) {
                graphics.drawString(this.font, line.component(), x + 12 + line.indent(), lineY, line.color(), false);
            }
            lineY += LINE_HEIGHT;
        }
        graphics.disableScissor();
    }

    private List<DetailLine> detailLines(StratagemTerminalEntry entry) {
        ScreenTheme theme = theme();
        if (entry == null) {
            return List.of();
        }

        StratagemDefinitionSummary definition = entry.definition();
        List<DetailLine> lines = new ArrayList<>();
        StratagemFirePlan plan = definition.firePlan();
        addSection(lines, Component.translatable("screen.cbc_stratagems.fire_plan.overview"), theme);
        addLine(lines, 0, Component.translatable("screen.cbc_stratagems.fire_plan.command", StratagemCommand.arrows(definition.command(), " ")), theme);
        addLine(lines, 0, Component.translatable("screen.cbc_stratagems.fire_plan.call_time", ticks(definition.countdownTicks())), theme);
        addLine(lines, 0, Component.translatable("screen.cbc_stratagems.fire_plan.cooldown", ticks((int)Math.min(Integer.MAX_VALUE, definition.cooldownTicks()))), theme);
        addLine(lines, 0, Component.translatable("screen.cbc_stratagems.fire_plan.actions", StratagemFireSchedule.totalShots(plan), ticks(StratagemFireSchedule.totalDurationTicks(plan))), theme);

        addSection(lines, Component.translatable("screen.cbc_stratagems.fire_plan.timeline"), theme);
        if (plan.volleys().isEmpty()) {
            lines.add(new DetailLine(Component.translatable("screen.cbc_stratagems.fire_plan.no_volleys"), 0, theme.danger()));
            return lines;
        }

        for (int volleyIndex = 0; volleyIndex < plan.volleys().size(); volleyIndex++) {
            StratagemFireEntry volley = plan.volleys().get(volleyIndex);
            lines.add(new DetailLine(Component.translatable(
                    "screen.cbc_stratagems.fire_plan.volley",
                    volleyIndex + 1,
                    ticks(volley.startTicks()),
                    volley.repeat(),
                    ticks(volley.repeatIntervalTicks())
            ), 0, theme.accent()));
            lines.add(new DetailLine(Component.translatable(
                    "screen.cbc_stratagems.fire_plan.volley_shots",
                    volley.shots(),
                    ticks(volley.shotIntervalTicks())
            ), 8, theme.text()));
            addProjectile(lines, volley.projectileStack(), theme);
            addTargeting(lines, volley.targeting(), theme);
            addTrajectory(lines, volley.trajectory(), theme);
            addLaunch(lines, volley.launch(), theme);
        }
        return lines;
    }

    private void addProjectile(List<DetailLine> lines, StratagemProjectileStackSpec projectile, ScreenTheme theme) {
        lines.add(new DetailLine(Component.translatable("screen.cbc_stratagems.fire_plan.projectile", projectile.id().toString(), projectile.count()), 16, theme.text()));
        projectile.fuze().ifPresent(fuze -> lines.add(new DetailLine(Component.translatable("screen.cbc_stratagems.fire_plan.fuze", fuze.id().toString()), 24, theme.muted())));
        projectile.tracer().ifPresent(tracer -> lines.add(new DetailLine(Component.translatable("screen.cbc_stratagems.fire_plan.tracer", tracer.id().toString()), 24, theme.muted())));
        projectile.fluid().ifPresent(fluid -> {
            lines.add(new DetailLine(Component.translatable("screen.cbc_stratagems.fire_plan.fluid", fluid.id().toString(), fluid.amount()), 24, theme.muted()));
            if (fluid.potion().isPresent() || fluid.bottleType().isPresent()) {
                lines.add(new DetailLine(Component.translatable("screen.cbc_stratagems.fire_plan.potion",
                        PotionLabels.name(fluid.potion().orElse(null)), PotionLabels.bottle(fluid.bottleType().orElse(null))), 32, theme.muted()));
            }
        });
    }

    private void addTargeting(List<DetailLine> lines, StratagemTargetingSpec targeting, ScreenTheme theme) {
        lines.add(new DetailLine(Component.translatable(
                "screen.cbc_stratagems.fire_plan.targeting",
                targeting.type().getSerializedName(),
                targeting.distribution().getSerializedName(),
                decimal(targeting.radius())
        ), 16, theme.text()));
        if (targeting.type() == StratagemTargetingType.VECTOR_PATH) {
            lines.add(new DetailLine(Component.translatable(
                    "screen.cbc_stratagems.fire_plan.vector",
                    decimal(targeting.startOffsetX()),
                    decimal(targeting.startOffsetZ()),
                    decimal(targeting.endOffsetX()),
                    decimal(targeting.endOffsetZ())
            ), 24, theme.muted()));
        }
        if (targeting.type() == StratagemTargetingType.AUTO_LOCK) {
            lines.add(new DetailLine(Component.translatable(
                    "screen.cbc_stratagems.fire_plan.lock",
                    decimal(targeting.lockRadius()),
                    targeting.hostileOnly()
            ), 24, theme.muted()));
        }
    }

    private void addTrajectory(List<DetailLine> lines, StratagemTrajectorySpec trajectory, ScreenTheme theme) {
        lines.add(new DetailLine(Component.translatable(
                "screen.cbc_stratagems.fire_plan.trajectory",
                trajectory.mode().getSerializedName(),
                trajectory.maxObstructionBlocks(),
                decimal(trajectory.minElevationDegrees())
        ), 16, theme.text()));
        addLine(lines, 24, Component.translatable(
                "screen.cbc_stratagems.fire_plan.trajectory_samples",
                decimal(trajectory.searchRadius()),
                trajectory.bearingSteps(),
                trajectory.radiusSteps()
        ), theme);
        if (trajectory.mode() == StratagemTrajectoryMode.FIXED) {
            lines.add(new DetailLine(Component.translatable(
                    "screen.cbc_stratagems.fire_plan.fixed",
                    decimal(trajectory.spawnBearingDegrees()),
                    decimal(trajectory.spawnDistance())
            ), 24, theme.muted()));
        }
    }

    private void addLaunch(List<DetailLine> lines, StratagemLaunchSpec launch, ScreenTheme theme) {
        addLine(lines, 16, Component.translatable(
                "screen.cbc_stratagems.fire_plan.launch",
                launch.spawnHeight(),
                decimal(launch.spawnScatter()),
                decimal(launch.power()),
                decimal(launch.spread())
        ), theme);
    }

    private void addSection(List<DetailLine> lines, Component component, ScreenTheme theme) {
        if (!lines.isEmpty()) {
            lines.add(new DetailLine(Component.literal(""), 0, theme.muted()));
        }
        lines.add(new DetailLine(component, 0, theme.accent()));
    }

    private void addLine(List<DetailLine> lines, int indent, Component component, ScreenTheme theme) {
        lines.add(new DetailLine(component, indent, theme.text()));
    }

    private void sendAction(StratagemTerminalAction action) {
        Optional<ResourceLocation> id = action == StratagemTerminalAction.CREATE
                ? Optional.empty()
                : Optional.ofNullable(selectedId);
        PacketDistributor.sendToServer(new ServerboundStratagemTerminalActionPacket(action, id));
    }

    private void handleAction(StratagemTerminalAction action) {
        if (action == StratagemTerminalAction.CREATE) {
            this.minecraft.setScreen(StratagemEditorScreen.create());
            return;
        }
        if (action == StratagemTerminalAction.EDIT) {
            StratagemTerminalEntry selected = selectedEntry();
            if (selected != null && selected.custom()) {
                this.minecraft.setScreen(StratagemEditorScreen.edit(selected));
            }
            return;
        }
        if (action == StratagemTerminalAction.DISABLE && selectedEntry().disabled()) {
            var conflict = StratagemEditorScreen.commandConflictId(selectedId, selectedEntry().definition().command());
            if (conflict != null) {
                banner = Component.translatable("screen.cbc_stratagems.editor.command_conflict_with", conflict.toString());
                bannerError = true;
                return;
            }
        }
        sendAction(action);
    }

    private boolean actionEnabled(StratagemTerminalAction action) {
        StratagemTerminalEntry selected = selectedEntry();
        if (!canCustomize) {
            return false;
        }
        return switch (action) {
            case CREATE -> true;
            case EDIT -> selected != null && selected.custom();
            case COPY, DISABLE -> selected != null;
            case DELETE -> selected != null && selected.custom();
        };
    }

    private void updateButtonStates() {
        exportButton.active = selectedEntry() != null;
        actionButtons.forEach((action, button) -> {
            button.active = actionEnabled(action);
            button.setMessage(actionLabel(action));
        });
    }

    private Component actionLabel(StratagemTerminalAction action) {
        return switch (action) {
            case CREATE -> Component.translatable("screen.cbc_stratagems.terminal.create");
            case EDIT -> Component.translatable("screen.cbc_stratagems.terminal.edit");
            case COPY -> Component.translatable("screen.cbc_stratagems.terminal.copy");
            case DISABLE -> {
                StratagemTerminalEntry selected = selectedEntry();
                yield selected != null && selected.disabled()
                        ? Component.translatable("screen.cbc_stratagems.terminal.enable")
                        : Component.translatable("screen.cbc_stratagems.terminal.disable");
            }
            case DELETE -> Component.translatable("screen.cbc_stratagems.terminal.delete");
        };
    }

    private Component statusText(StratagemDefinitionSummary definition) {
        if (!StratagemClientState.isUnlocked(definition.id())) {
            return Component.translatable("screen.cbc_stratagems.fire_plan.locked");
        }
        long cooldownEnd = StratagemClientState.cooldownEnd(definition.id());
        long remainingTicks = cooldownEnd <= 0L || this.minecraft == null || this.minecraft.level == null
                ? 0L
                : Math.max(0L, cooldownEnd - this.minecraft.level.getGameTime());
        if (remainingTicks > 0L) {
            return Component.translatable("screen.cbc_stratagems.fire_plan.cooling", ticks((int)Math.min(Integer.MAX_VALUE, remainingTicks)));
        }
        return Component.translatable("screen.cbc_stratagems.fire_plan.ready");
    }

    private int statusColor(StratagemDefinitionSummary definition, ScreenTheme theme) {
        if (!StratagemClientState.isUnlocked(definition.id())) {
            return theme.disabled();
        }
        long cooldownEnd = StratagemClientState.cooldownEnd(definition.id());
        long remainingTicks = cooldownEnd <= 0L || this.minecraft == null || this.minecraft.level == null
                ? 0L
                : Math.max(0L, cooldownEnd - this.minecraft.level.getGameTime());
        return remainingTicks > 0L ? theme.accent() : theme.text();
    }

    private StratagemTerminalEntry selectedEntry() {
        if (selectedId == null) {
            return null;
        }
        for (StratagemTerminalEntry entry : entries) {
            if (entry.id().equals(selectedId)) {
                return entry;
            }
        }
        return null;
    }

    private Layout layout() {
        int top = 30;
        int bottom = this.height - MARGIN;
        int listWidth = Math.min(LIST_WIDTH, Math.max(78, this.width / 4));
        int actionX = this.width - MARGIN - ACTION_WIDTH - 8;
        int detailX = MARGIN + listWidth + 8;
        int detailWidth = Math.max(30, actionX - detailX - 8);
        return new Layout(top, bottom, listWidth, detailX, detailWidth, actionX);
    }

    private String ticks(double ticks) {
        if (ticks <= 0) {
            return "0t";
        }
        BigDecimal value = BigDecimal.valueOf(ticks);
        String seconds = value.divide(BigDecimal.valueOf(20)).stripTrailingZeros().toPlainString();
        return value.stripTrailingZeros().toPlainString() + "t / " + seconds + "s";
    }

    private String decimal(double value) {
        if (Math.abs(value - Math.rint(value)) < 0.01D) {
            return Integer.toString((int)Math.rint(value));
        }
        return String.format(Locale.ROOT, "%.1f", value);
    }

    private void drawClipped(GuiGraphics graphics, Component component, int x, int y, int maxWidth, int color) {
        if (maxWidth <= 0) {
            return;
        }
        String text = component.getString();
        if (this.font.width(text) > maxWidth) {
            String ellipsis = "...";
            text = this.font.plainSubstrByWidth(text, Math.max(0, maxWidth - this.font.width(ellipsis))) + ellipsis;
        }
        graphics.drawString(this.font, text, x, y, color, false);
    }

    private record DetailLine(Component component, int indent, int color) {
    }

    private record Layout(int top, int bottom, int listWidth, int detailX, int detailWidth, int actionX) {
    }
}
