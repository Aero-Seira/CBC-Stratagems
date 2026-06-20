package com.aeroseira.cbcstratagems.client;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.stratagem.StratagemCommand;
import com.aeroseira.cbcstratagems.stratagem.StratagemDefinitionSummary;
import com.aeroseira.cbcstratagems.stratagem.StratagemFireEntry;
import com.aeroseira.cbcstratagems.stratagem.StratagemFirePhase;
import com.aeroseira.cbcstratagems.stratagem.StratagemFirePlan;
import com.aeroseira.cbcstratagems.stratagem.StratagemFirePlanType;
import com.aeroseira.cbcstratagems.stratagem.StratagemLaunchSpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemProjectileStackSpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemTargetingSpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemTrajectorySpec;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

public final class StratagemFirePlanScreen extends Screen {
    private static final ResourceLocation FALLBACK_ICON = CBCStratagems.id("textures/item/stratagem_device.png");
    private static final int BACKGROUND = 0xD80B0D10;
    private static final int PANEL = 0xE015171C;
    private static final int PANEL_LIGHT = 0xE01D2028;
    private static final int SELECTED = 0xFF2D3645;
    private static final int HOVERED = 0xCC242A34;
    private static final int TEXT = 0xFFE8E8E8;
    private static final int MUTED = 0xFF9FA6B2;
    private static final int LOCKED = 0xFF777D86;
    private static final int ACCENT = 0xFFFFD04D;
    private static final int DANGER = 0xFFFF6666;
    private static final int ROW_HEIGHT = 28;
    private static final int LINE_HEIGHT = 11;
    private static final int MARGIN = 18;
    private static final int LIST_WIDTH = 188;

    private ResourceLocation selectedId;
    private int listScroll;
    private int detailScroll;

    public StratagemFirePlanScreen() {
        super(Component.translatable("screen.cbc_stratagems.fire_plan.title"));
    }

    @Override
    protected void init() {
        ensureSelection();
    }

    @Override
    public void tick() {
        ensureSelection();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        List<StratagemDefinitionSummary> definitions = definitions();
        ensureSelection(definitions);

        graphics.fill(0, 0, this.width, this.height, BACKGROUND);
        graphics.drawString(this.font, this.title, MARGIN, 10, TEXT, false);
        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.fire_plan.close_hint"), this.width - 104, 10, MUTED, false);

        int top = 28;
        int bottom = this.height - MARGIN;
        int left = MARGIN;
        int listRight = left + LIST_WIDTH;
        int detailLeft = listRight + 8;
        int right = this.width - MARGIN;

        graphics.fill(left, top, listRight, bottom, PANEL);
        graphics.fill(detailLeft, top, right, bottom, PANEL);

        renderList(graphics, definitions, left, top, LIST_WIDTH, bottom - top, mouseX, mouseY);
        renderDetails(graphics, selected(definitions), detailLeft, top, right - detailLeft, bottom - top);

        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int top = 28;
        int bottom = this.height - MARGIN;
        int left = MARGIN;
        int listHeight = bottom - top;
        if (button == 0 && mouseX >= left && mouseX < left + LIST_WIDTH && mouseY >= top && mouseY < bottom) {
            int index = ((int)mouseY - top + listScroll) / ROW_HEIGHT;
            List<StratagemDefinitionSummary> definitions = definitions();
            if (index >= 0 && index < definitions.size()) {
                selectedId = definitions.get(index).id();
                detailScroll = 0;
                listScroll = clampScroll(listScroll, definitions.size() * ROW_HEIGHT, listHeight);
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int top = 28;
        int bottom = this.height - MARGIN;
        int left = MARGIN;
        int listRight = left + LIST_WIDTH;
        int detailLeft = listRight + 8;
        int right = this.width - MARGIN;
        if (mouseY < top || mouseY > bottom) {
            return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        }

        if (mouseX >= left && mouseX < listRight) {
            int contentHeight = definitions().size() * ROW_HEIGHT;
            listScroll = clampScroll(listScroll - (int)(scrollY * ROW_HEIGHT), contentHeight, bottom - top);
            return true;
        }
        if (mouseX >= detailLeft && mouseX < right) {
            int contentHeight = detailLines(selected(definitions())).size() * LINE_HEIGHT + 58;
            detailScroll = clampScroll(detailScroll - (int)(scrollY * LINE_HEIGHT * 3), contentHeight, bottom - top);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (super.keyPressed(keyCode, scanCode, modifiers)) {
            return true;
        }

        List<StratagemDefinitionSummary> definitions = definitions();
        int selectedIndex = selectedIndex(definitions);
        if (keyCode == 264 && selectedIndex < definitions.size() - 1) {
            selectedId = definitions.get(selectedIndex + 1).id();
            detailScroll = 0;
            return true;
        }
        if (keyCode == 265 && selectedIndex > 0) {
            selectedId = definitions.get(selectedIndex - 1).id();
            detailScroll = 0;
            return true;
        }
        return false;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private void renderList(
            GuiGraphics graphics,
            List<StratagemDefinitionSummary> definitions,
            int x,
            int y,
            int width,
            int height,
            int mouseX,
            int mouseY
    ) {
        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.fire_plan.loaded", definitions.size()), x + 8, y + 7, MUTED, false);

        int contentTop = y + 22;
        int contentHeight = height - 22;
        listScroll = clampScroll(listScroll, definitions.size() * ROW_HEIGHT, contentHeight);
        graphics.enableScissor(x, contentTop, x + width, y + height);
        for (int i = 0; i < definitions.size(); i++) {
            StratagemDefinitionSummary definition = definitions.get(i);
            int rowY = contentTop + i * ROW_HEIGHT - listScroll;
            if (rowY > y + height || rowY + ROW_HEIGHT < contentTop) {
                continue;
            }

            boolean selected = definition.id().equals(selectedId);
            boolean hovered = mouseX >= x && mouseX < x + width && mouseY >= rowY && mouseY < rowY + ROW_HEIGHT;
            if (selected) {
                graphics.fill(x + 4, rowY + 2, x + width - 4, rowY + ROW_HEIGHT - 2, SELECTED);
            } else if (hovered) {
                graphics.fill(x + 4, rowY + 2, x + width - 4, rowY + ROW_HEIGHT - 2, HOVERED);
            }

            int textColor = StratagemClientState.isUnlocked(definition.id()) ? TEXT : LOCKED;
            graphics.blit(icon(definition), x + 10, rowY + 6, 16, 16, 0.0F, 0.0F, 32, 32, 32, 32);
            graphics.drawString(this.font, definition.name(), x + 32, rowY + 5, textColor, false);
            graphics.drawString(this.font, commandText(definition.command()), x + 32, rowY + 16, MUTED, false);
        }
        graphics.disableScissor();

        if (definitions.isEmpty()) {
            graphics.drawCenteredString(this.font, Component.translatable("screen.cbc_stratagems.fire_plan.empty"), x + width / 2, y + height / 2, MUTED);
        }
    }

    private void renderDetails(GuiGraphics graphics, StratagemDefinitionSummary definition, int x, int y, int width, int height) {
        if (definition == null) {
            graphics.drawCenteredString(this.font, Component.translatable("screen.cbc_stratagems.fire_plan.empty"), x + width / 2, y + height / 2, MUTED);
            return;
        }

        graphics.blit(icon(definition), x + 12, y + 12, 32, 32, 0.0F, 0.0F, 32, 32, 32, 32);
        graphics.drawString(this.font, definition.name(), x + 52, y + 13, TEXT, false);
        graphics.drawString(this.font, definition.id().toString(), x + 52, y + 25, MUTED, false);
        graphics.drawString(this.font, statusText(definition), x + 52, y + 37, StratagemClientState.isUnlocked(definition.id()) ? ACCENT : LOCKED, false);

        List<DetailLine> lines = detailLines(definition);
        int contentTop = y + 54;
        int contentHeight = height - 58;
        int lineContentHeight = lines.size() * LINE_HEIGHT;
        detailScroll = clampScroll(detailScroll, lineContentHeight, contentHeight);

        graphics.enableScissor(x, contentTop, x + width, y + height);
        for (int i = 0; i < lines.size(); i++) {
            DetailLine line = lines.get(i);
            int lineY = contentTop + i * LINE_HEIGHT - detailScroll;
            if (lineY > y + height || lineY + LINE_HEIGHT < contentTop) {
                continue;
            }
            graphics.drawString(this.font, line.component(), x + 12 + line.indent(), lineY, line.color(), false);
        }
        graphics.disableScissor();
    }

    private List<DetailLine> detailLines(StratagemDefinitionSummary definition) {
        if (definition == null) {
            return List.of();
        }

        List<DetailLine> lines = new ArrayList<>();
        StratagemFirePlan plan = definition.firePlan();
        addSection(lines, Component.translatable("screen.cbc_stratagems.fire_plan.overview"));
        addLine(lines, 0, Component.translatable("screen.cbc_stratagems.fire_plan.type", planType(plan.type())));
        addLine(lines, 0, Component.translatable("screen.cbc_stratagems.fire_plan.command", commandText(definition.command())));
        addLine(lines, 0, Component.translatable("screen.cbc_stratagems.fire_plan.call_time", ticks(definition.countdownTicks())));
        addLine(lines, 0, Component.translatable("screen.cbc_stratagems.fire_plan.cooldown", ticks((int)Math.min(Integer.MAX_VALUE, definition.cooldownTicks()))));
        addLine(lines, 0, Component.translatable("screen.cbc_stratagems.fire_plan.actions", actionCount(plan), ticks(activeDuration(plan))));

        addSection(lines, Component.translatable("screen.cbc_stratagems.fire_plan.timeline"));
        if (plan.phases().isEmpty()) {
            addLine(lines, 0, Component.translatable("screen.cbc_stratagems.fire_plan.no_phases"), DANGER);
            return lines;
        }

        for (int phaseIndex = 0; phaseIndex < plan.phases().size(); phaseIndex++) {
            StratagemFirePhase phase = plan.phases().get(phaseIndex);
            addLine(lines, 0, Component.translatable(
                    "screen.cbc_stratagems.fire_plan.phase",
                    phaseIndex + 1,
                    ticks(phase.delayTicks()),
                    phase.iterations(),
                    ticks(phase.iterationIntervalTicks())
            ), ACCENT);
            for (int entryIndex = 0; entryIndex < phase.entries().size(); entryIndex++) {
                StratagemFireEntry entry = phase.entries().get(entryIndex);
                addLine(lines, 8, Component.translatable(
                        "screen.cbc_stratagems.fire_plan.entry",
                        entryIndex + 1,
                        entry.shots(),
                        ticks(entry.shotIntervalTicks())
                ));
                addProjectile(lines, entry.projectileStack());
                addTargeting(lines, entry.targeting());
                addTrajectory(lines, entry.trajectory());
                addLaunch(lines, entry.launch());
            }
        }
        return lines;
    }

    private void addProjectile(List<DetailLine> lines, StratagemProjectileStackSpec projectile) {
        addLine(lines, 16, Component.translatable("screen.cbc_stratagems.fire_plan.projectile", projectile.id().toString(), projectile.count()));
        projectile.fuze().ifPresent(fuze -> addLine(lines, 24, Component.translatable("screen.cbc_stratagems.fire_plan.fuze", fuze.id().toString())));
        projectile.tracer().ifPresent(tracer -> addLine(lines, 24, Component.translatable("screen.cbc_stratagems.fire_plan.tracer", tracer.id().toString())));
        projectile.fluid().ifPresent(fluid -> addLine(lines, 24, Component.translatable("screen.cbc_stratagems.fire_plan.fluid", fluid.id().toString(), fluid.amount())));
    }

    private void addTargeting(List<DetailLine> lines, StratagemTargetingSpec targeting) {
        addLine(lines, 16, Component.translatable(
                "screen.cbc_stratagems.fire_plan.targeting",
                targeting.type().getSerializedName(),
                targeting.distribution().getSerializedName(),
                decimal(targeting.radius())
        ));
        if (targeting.type().getSerializedName().equals("vector_path")) {
            addLine(lines, 24, Component.translatable(
                    "screen.cbc_stratagems.fire_plan.vector",
                    decimal(targeting.startOffsetX()),
                    decimal(targeting.startOffsetZ()),
                    decimal(targeting.endOffsetX()),
                    decimal(targeting.endOffsetZ())
            ));
        }
        if (targeting.type().getSerializedName().equals("auto_lock")) {
            addLine(lines, 24, Component.translatable(
                    "screen.cbc_stratagems.fire_plan.lock",
                    decimal(targeting.lockRadius()),
                    targeting.hostileOnly()
            ));
        }
    }

    private void addTrajectory(List<DetailLine> lines, StratagemTrajectorySpec trajectory) {
        addLine(lines, 16, Component.translatable(
                "screen.cbc_stratagems.fire_plan.trajectory",
                trajectory.mode().getSerializedName(),
                trajectory.maxObstructionBlocks(),
                decimal(trajectory.minElevationDegrees())
        ));
        addLine(lines, 24, Component.translatable(
                "screen.cbc_stratagems.fire_plan.trajectory_samples",
                decimal(trajectory.searchRadius()),
                trajectory.bearingSteps(),
                trajectory.radiusSteps()
        ));
        if (trajectory.mode().getSerializedName().equals("fixed")) {
            addLine(lines, 24, Component.translatable(
                    "screen.cbc_stratagems.fire_plan.fixed",
                    decimal(trajectory.spawnBearingDegrees()),
                    decimal(trajectory.spawnDistance())
            ));
        }
    }

    private void addLaunch(List<DetailLine> lines, StratagemLaunchSpec launch) {
        addLine(lines, 16, Component.translatable(
                "screen.cbc_stratagems.fire_plan.launch",
                launch.spawnHeight(),
                decimal(launch.spawnScatter()),
                decimal(launch.power()),
                decimal(launch.spread())
        ));
    }

    private void addSection(List<DetailLine> lines, Component component) {
        if (!lines.isEmpty()) {
            lines.add(new DetailLine(Component.literal(""), 0, MUTED));
        }
        lines.add(new DetailLine(component, 0, ACCENT));
    }

    private void addLine(List<DetailLine> lines, int indent, Component component) {
        addLine(lines, indent, component, TEXT);
    }

    private void addLine(List<DetailLine> lines, int indent, Component component, int color) {
        lines.add(new DetailLine(component, indent, color));
    }

    private List<StratagemDefinitionSummary> definitions() {
        Collection<StratagemDefinitionSummary> definitions = StratagemClientState.definitions();
        return definitions.stream()
                .sorted(Comparator.comparing(definition -> definition.id().toString()))
                .toList();
    }

    private StratagemDefinitionSummary selected(List<StratagemDefinitionSummary> definitions) {
        ensureSelection(definitions);
        for (StratagemDefinitionSummary definition : definitions) {
            if (definition.id().equals(selectedId)) {
                return definition;
            }
        }
        return null;
    }

    private int selectedIndex(List<StratagemDefinitionSummary> definitions) {
        for (int i = 0; i < definitions.size(); i++) {
            if (definitions.get(i).id().equals(selectedId)) {
                return i;
            }
        }
        return definitions.isEmpty() ? -1 : 0;
    }

    private void ensureSelection() {
        ensureSelection(definitions());
    }

    private void ensureSelection(List<StratagemDefinitionSummary> definitions) {
        if (definitions.isEmpty()) {
            selectedId = null;
            return;
        }
        if (selectedId == null || definitions.stream().noneMatch(definition -> definition.id().equals(selectedId))) {
            selectedId = definitions.getFirst().id();
            detailScroll = 0;
        }
    }

    private int clampScroll(int scroll, int contentHeight, int viewHeight) {
        return Mth.clamp(scroll, 0, Math.max(0, contentHeight - viewHeight));
    }

    private ResourceLocation icon(StratagemDefinitionSummary definition) {
        return definition.icon() == null ? FALLBACK_ICON : definition.icon();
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

    private Component planType(StratagemFirePlanType type) {
        return Component.translatable("screen.cbc_stratagems.fire_plan.type." + type.getSerializedName());
    }

    private int actionCount(StratagemFirePlan plan) {
        int count = 0;
        for (StratagemFirePhase phase : plan.phases()) {
            int iterations = plan.type() == StratagemFirePlanType.FIRE_GRID ? phase.iterations() : 1;
            for (StratagemFireEntry entry : phase.entries()) {
                count += Math.max(0, iterations) * entry.shots();
            }
        }
        return count;
    }

    private int activeDuration(StratagemFirePlan plan) {
        int duration = 0;
        if (plan.type() == StratagemFirePlanType.INSTANT) {
            for (StratagemFirePhase phase : plan.phases()) {
                for (StratagemFireEntry entry : phase.entries()) {
                    duration += Math.max(0, entry.shots() * entry.shotIntervalTicks());
                }
            }
            return duration;
        }

        for (StratagemFirePhase phase : plan.phases()) {
            for (int iteration = 0; iteration < phase.iterations(); iteration++) {
                int cursor = phase.delayTicks() + iteration * phase.iterationIntervalTicks();
                for (StratagemFireEntry entry : phase.entries()) {
                    for (int shot = 0; shot < entry.shots(); shot++) {
                        duration = Math.max(duration, cursor + shot * entry.shotIntervalTicks() + 1);
                    }
                    cursor += Math.max(0, entry.shots() * entry.shotIntervalTicks());
                }
            }
        }
        return duration;
    }

    private String commandText(List<StratagemCommand> command) {
        if (command.isEmpty()) {
            return "-";
        }

        StringBuilder builder = new StringBuilder();
        for (StratagemCommand direction : command) {
            if (!builder.isEmpty()) {
                builder.append(' ');
            }
            builder.append(switch (direction) {
                case UP -> "↑";
                case DOWN -> "↓";
                case LEFT -> "←";
                case RIGHT -> "→";
            });
        }
        return builder.toString();
    }

    private String ticks(int ticks) {
        if (ticks <= 0) {
            return "0t";
        }
        return ticks + "t / " + decimal(ticks / 20.0D) + "s";
    }

    private String decimal(double value) {
        if (Math.abs(value - Math.rint(value)) < 0.01D) {
            return Integer.toString((int)Math.rint(value));
        }
        return String.format(java.util.Locale.ROOT, "%.1f", value);
    }

    private record DetailLine(Component component, int indent, int color) {
    }
}
