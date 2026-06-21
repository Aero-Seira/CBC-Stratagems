package com.aeroseira.cbcstratagems.client;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.network.ServerboundSaveCustomStratagemPacket;
import com.aeroseira.cbcstratagems.stratagem.StratagemCommand;
import com.aeroseira.cbcstratagems.stratagem.StratagemDefinitionSummary;
import com.aeroseira.cbcstratagems.stratagem.StratagemFireEntry;
import com.aeroseira.cbcstratagems.stratagem.StratagemFirePhase;
import com.aeroseira.cbcstratagems.stratagem.StratagemFirePlan;
import com.aeroseira.cbcstratagems.stratagem.StratagemFirePlanType;
import com.aeroseira.cbcstratagems.stratagem.StratagemLaunchSpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemProjectileStackSpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemTargetDistribution;
import com.aeroseira.cbcstratagems.stratagem.StratagemTargetMode;
import com.aeroseira.cbcstratagems.stratagem.StratagemTargetingSpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemTargetingType;
import com.aeroseira.cbcstratagems.stratagem.StratagemTerminalEntry;
import com.aeroseira.cbcstratagems.stratagem.StratagemTrajectorySpec;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;

public final class StratagemEditorScreen extends Screen {
    private static final int BACKGROUND = 0xE80A0C0F;
    private static final int PANEL = 0xE016191F;
    private static final int PANEL_LIGHT = 0xE0212530;
    private static final int SELECTED = 0xFF303A49;
    private static final int TEXT = 0xFFE8E8E8;
    private static final int MUTED = 0xFF9DA5B2;
    private static final int ACCENT = 0xFFFFD04D;
    private static final int DISABLED = 0xFF777D86;
    private static final int MARGIN = 18;
    private static final int ACTION_HEIGHT = 20;

    private StratagemDefinitionSummary definition;
    private final boolean disabled;
    private final boolean overwrite;
    private final List<ActionButton> buttons = new ArrayList<>();

    private StratagemEditorScreen(StratagemDefinitionSummary definition, boolean disabled, boolean overwrite) {
        super(Component.translatable("screen.cbc_stratagems.editor.title"));
        this.definition = definition;
        this.disabled = disabled;
        this.overwrite = overwrite;
    }

    public static StratagemEditorScreen create() {
        return new StratagemEditorScreen(defaultDefinition(), true, false);
    }

    public static StratagemEditorScreen edit(StratagemTerminalEntry entry) {
        return new StratagemEditorScreen(entry.definition(), entry.disabled(), true);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, this.width, this.height, BACKGROUND);
        graphics.drawString(this.font, this.title, MARGIN, 10, TEXT, false);
        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.close_hint"), this.width - 104, 10, MUTED, false);

        Layout layout = layout();
        graphics.fill(layout.leftX(), layout.top(), layout.leftX() + layout.leftWidth(), layout.bottom(), PANEL);
        graphics.fill(layout.centerX(), layout.top(), layout.centerX() + layout.centerWidth(), layout.bottom(), PANEL);
        graphics.fill(layout.rightX(), layout.top(), layout.right(), layout.bottom(), PANEL);

        renderOverview(graphics, layout);
        renderArrangement(graphics, layout);
        renderControls(graphics, layout, mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            for (ActionButton actionButton : buttons) {
                if (actionButton.contains(mouseX, mouseY) && actionButton.enabled()) {
                    apply(actionButton.action());
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private void renderOverview(GuiGraphics graphics, Layout layout) {
        int x = layout.leftX() + 12;
        int y = layout.top() + 12;
        StratagemFireEntry entry = primaryEntry();
        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.identity"), x, y, ACCENT, false);
        drawClipped(graphics, definition.name(), x, y + 16, layout.leftWidth() - 24, TEXT);
        drawClipped(graphics, Component.literal(definition.id().toString()), x, y + 28, layout.leftWidth() - 24, MUTED);
        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.command", commandText(definition.command())), x, y + 46, MUTED, false);

        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.ammo"), x, y + 76, ACCENT, false);
        drawClipped(graphics, Component.literal(entry.projectileStack().id().toString()), x, y + 92, layout.leftWidth() - 24, TEXT);
        entry.projectileStack().fuze().ifPresent(fuze -> drawClipped(graphics, Component.literal(fuze.id().toString()), x, y + 104, layout.leftWidth() - 24, MUTED));

        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.type"), x, y + 134, ACCENT, false);
        graphics.drawString(this.font, planTypeText(), x, y + 150, TEXT, false);
        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.call_time", ticks(definition.countdownTicks())), x, y + 168, MUTED, false);
        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.cooldown", ticks((int)Math.min(Integer.MAX_VALUE, definition.cooldownTicks()))), x, y + 180, MUTED, false);
    }

    private void renderArrangement(GuiGraphics graphics, Layout layout) {
        int x = layout.centerX() + 12;
        int y = layout.top() + 12;
        int width = layout.centerWidth() - 24;
        StratagemFireEntry entry = primaryEntry();
        StratagemFirePhase phase = primaryPhase();

        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.timeline"), x, y, ACCENT, false);
        int timelineY = y + 18;
        int timelineHeight = 48;
        graphics.fill(x, timelineY, x + width, timelineY + timelineHeight, PANEL_LIGHT);
        int duration = Math.max(1, activeDuration());
        int shotCount = Math.max(1, actionCount());
        for (int i = 0; i < shotCount; i++) {
            int fireTick = fireTickForPreview(i, entry, phase);
            int markerX = x + 6 + (width - 12) * fireTick / Math.max(1, duration);
            graphics.fill(markerX - 1, timelineY + 8, markerX + 2, timelineY + timelineHeight - 8, ACCENT);
        }
        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.duration", ticks(duration)), x + 6, timelineY + timelineHeight - 12, MUTED, false);

        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.target_plane"), x, y + 84, ACCENT, false);
        int planeSize = Math.min(width, Math.max(96, layout.bottom() - (y + 112) - 12));
        int planeX = x + (width - planeSize) / 2;
        int planeY = y + 102;
        graphics.fill(planeX, planeY, planeX + planeSize, planeY + planeSize, PANEL_LIGHT);
        int centerX = planeX + planeSize / 2;
        int centerY = planeY + planeSize / 2;
        graphics.fill(centerX - 1, planeY + 8, centerX + 1, planeY + planeSize - 8, 0x88404A58);
        graphics.fill(planeX + 8, centerY - 1, planeX + planeSize - 8, centerY + 1, 0x88404A58);
        drawDisc(graphics, centerX, centerY, radiusPixels(entry, planeSize), ACCENT);
        graphics.fill(centerX - 2, centerY - 2, centerX + 3, centerY + 3, TEXT);
        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.radius", radius(entry)), planeX + 6, planeY + planeSize - 12, MUTED, false);
    }

    private void renderControls(GuiGraphics graphics, Layout layout, int mouseX, int mouseY) {
        buttons.clear();
        int x = layout.rightX() + 10;
        int y = layout.top() + 12;
        int width = layout.right() - layout.rightX() - 20;
        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.controls"), x, y, ACCENT, false);

        addButton(graphics, EditorAction.SAVE, x, y + 20, width, mouseX, mouseY, true);
        addButton(graphics, EditorAction.TOGGLE_TYPE, x, y + 46, width, mouseX, mouseY, true);
        addButton(graphics, EditorAction.CALL_DOWN, x, y + 78, width / 2 - 2, mouseX, mouseY, definition.countdownTicks() > 20);
        addButton(graphics, EditorAction.CALL_UP, x + width / 2 + 2, y + 78, width / 2 - 2, mouseX, mouseY, true);
        addButton(graphics, EditorAction.SHOTS_DOWN, x, y + 110, width / 2 - 2, mouseX, mouseY, primaryEntry().shots() > 1);
        addButton(graphics, EditorAction.SHOTS_UP, x + width / 2 + 2, y + 110, width / 2 - 2, mouseX, mouseY, true);
        addButton(graphics, EditorAction.RADIUS_DOWN, x, y + 142, width / 2 - 2, mouseX, mouseY, radius(primaryEntry()) > 0);
        addButton(graphics, EditorAction.RADIUS_UP, x + width / 2 + 2, y + 142, width / 2 - 2, mouseX, mouseY, true);
        if (definition.firePlan().type() == StratagemFirePlanType.FIRE_GRID) {
            addButton(graphics, EditorAction.ITER_DOWN, x, y + 174, width / 2 - 2, mouseX, mouseY, primaryPhase().iterations() > 1);
            addButton(graphics, EditorAction.ITER_UP, x + width / 2 + 2, y + 174, width / 2 - 2, mouseX, mouseY, true);
        }
    }

    private void addButton(GuiGraphics graphics, EditorAction action, int x, int y, int width, int mouseX, int mouseY, boolean enabled) {
        boolean hovered = enabled && mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + ACTION_HEIGHT;
        int fill = enabled ? (hovered ? SELECTED : 0xFF262C36) : 0xFF1A1D23;
        int border = enabled ? (hovered ? ACCENT : 0xFF404957) : 0xFF2A2E36;
        graphics.fill(x, y, x + width, y + ACTION_HEIGHT, border);
        graphics.fill(x + 1, y + 1, x + width - 1, y + ACTION_HEIGHT - 1, fill);
        Component label = actionLabel(action);
        drawClipped(graphics, label, x + 6, y + 6, width - 12, enabled ? TEXT : DISABLED);
        buttons.add(new ActionButton(action, x, y, width, ACTION_HEIGHT, enabled));
    }

    private void apply(EditorAction action) {
        StratagemFirePlanType type = definition.firePlan().type();
        StratagemFireEntry entry = primaryEntry();
        StratagemFirePhase phase = primaryPhase();
        switch (action) {
            case SAVE -> {
                PacketDistributor.sendToServer(new ServerboundSaveCustomStratagemPacket(definition, disabled, overwrite));
                return;
            }
            case TOGGLE_TYPE -> type = type == StratagemFirePlanType.INSTANT ? StratagemFirePlanType.FIRE_GRID : StratagemFirePlanType.INSTANT;
            case CALL_DOWN -> definition = withCountdown(Math.max(20, definition.countdownTicks() - 20));
            case CALL_UP -> definition = withCountdown(definition.countdownTicks() + 20);
            case SHOTS_DOWN -> entry = withShots(entry, Math.max(1, entry.shots() - 1));
            case SHOTS_UP -> entry = withShots(entry, entry.shots() + 1);
            case RADIUS_DOWN -> entry = withRadius(entry, Math.max(0.0D, radius(entry) - 4.0D));
            case RADIUS_UP -> entry = withRadius(entry, radius(entry) + 4.0D);
            case ITER_DOWN -> phase = withIterations(phase, Math.max(1, phase.iterations() - 1));
            case ITER_UP -> phase = withIterations(phase, phase.iterations() + 1);
        }
        definition = withFirePlan(type, phase, entry);
    }

    private StratagemDefinitionSummary withCountdown(int countdownTicks) {
        return new StratagemDefinitionSummary(definition.id(), definition.name(), definition.icon(), definition.command(), definition.cooldownTicks(), countdownTicks, definition.firePlan());
    }

    private StratagemDefinitionSummary withFirePlan(StratagemFirePlanType type, StratagemFirePhase phase, StratagemFireEntry entry) {
        StratagemFirePhase resolvedPhase = new StratagemFirePhase(
                type == StratagemFirePlanType.FIRE_GRID ? phase.delayTicks() : 0,
                type == StratagemFirePlanType.FIRE_GRID ? phase.iterations() : 1,
                type == StratagemFirePlanType.FIRE_GRID ? Math.max(60, phase.iterationIntervalTicks()) : 0,
                List.of(entry)
        );
        StratagemFirePlan firePlan = new StratagemFirePlan(type, List.of(resolvedPhase));
        return new StratagemDefinitionSummary(definition.id(), definition.name(), definition.icon(), definition.command(), definition.cooldownTicks(), definition.countdownTicks(), firePlan);
    }

    private StratagemFireEntry withShots(StratagemFireEntry entry, int shots) {
        return new StratagemFireEntry(entry.projectileStack(), shots, entry.shotIntervalTicks(), entry.targeting(), entry.trajectory(), entry.launch());
    }

    private StratagemFireEntry withRadius(StratagemFireEntry entry, double radius) {
        StratagemTargetingSpec targeting = new StratagemTargetingSpec(
                radius > 0.0D ? StratagemTargetingType.RANDOM_AREA : StratagemTargetingType.PRECISE,
                StratagemTargetMode.MARKER,
                radius > 0.0D ? StratagemTargetDistribution.RANDOM_DISC : StratagemTargetDistribution.POINT,
                radius,
                entry.targeting().startOffsetX(),
                entry.targeting().startOffsetZ(),
                entry.targeting().endOffsetX(),
                entry.targeting().endOffsetZ(),
                entry.targeting().lockRadius(),
                entry.targeting().hostileOnly()
        );
        return new StratagemFireEntry(entry.projectileStack(), entry.shots(), entry.shotIntervalTicks(), targeting, entry.trajectory(), entry.launch());
    }

    private StratagemFirePhase withIterations(StratagemFirePhase phase, int iterations) {
        return new StratagemFirePhase(phase.delayTicks(), iterations, phase.iterationIntervalTicks(), phase.entries());
    }

    private StratagemFirePhase primaryPhase() {
        if (!definition.firePlan().phases().isEmpty()) {
            return definition.firePlan().phases().getFirst();
        }
        return defaultFirePlan().phases().getFirst();
    }

    private StratagemFireEntry primaryEntry() {
        StratagemFirePhase phase = primaryPhase();
        if (!phase.entries().isEmpty()) {
            return phase.entries().getFirst();
        }
        return defaultFirePlan().phases().getFirst().entries().getFirst();
    }

    private int actionCount() {
        StratagemFireEntry entry = primaryEntry();
        StratagemFirePhase phase = primaryPhase();
        int iterations = definition.firePlan().type() == StratagemFirePlanType.FIRE_GRID ? phase.iterations() : 1;
        return Math.max(1, iterations * entry.shots());
    }

    private int activeDuration() {
        StratagemFireEntry entry = primaryEntry();
        StratagemFirePhase phase = primaryPhase();
        if (definition.firePlan().type() != StratagemFirePlanType.FIRE_GRID) {
            return Math.max(1, entry.shots() * Math.max(1, entry.shotIntervalTicks()));
        }
        return Math.max(1, (phase.iterations() - 1) * Math.max(1, phase.iterationIntervalTicks()) + entry.shots() * Math.max(1, entry.shotIntervalTicks()));
    }

    private int fireTickForPreview(int index, StratagemFireEntry entry, StratagemFirePhase phase) {
        if (definition.firePlan().type() != StratagemFirePlanType.FIRE_GRID) {
            return index * entry.shotIntervalTicks();
        }
        int shot = index % entry.shots();
        int iteration = index / entry.shots();
        return iteration * Math.max(1, phase.iterationIntervalTicks()) + shot * Math.max(1, entry.shotIntervalTicks());
    }

    private double radius(StratagemFireEntry entry) {
        return Math.max(0.0D, entry.targeting().radius());
    }

    private int radiusPixels(StratagemFireEntry entry, int planeSize) {
        return (int)Math.min(planeSize / 2 - 8, radius(entry) / 48.0D * (planeSize / 2 - 8));
    }

    private void drawDisc(GuiGraphics graphics, int centerX, int centerY, int radius, int color) {
        if (radius <= 0) {
            return;
        }
        for (int angle = 0; angle < 360; angle += 6) {
            double radians = Math.toRadians(angle);
            int x = centerX + (int)Math.round(Math.cos(radians) * radius);
            int y = centerY + (int)Math.round(Math.sin(radians) * radius);
            graphics.fill(x, y, x + 1, y + 1, color);
        }
    }

    private Component planTypeText() {
        return definition.firePlan().type() == StratagemFirePlanType.FIRE_GRID
                ? Component.translatable("screen.cbc_stratagems.fire_plan.type.fire_grid")
                : Component.translatable("screen.cbc_stratagems.fire_plan.type.instant");
    }

    private Component actionLabel(EditorAction action) {
        return switch (action) {
            case SAVE -> Component.translatable("screen.cbc_stratagems.editor.save");
            case TOGGLE_TYPE -> Component.translatable("screen.cbc_stratagems.editor.toggle_type");
            case CALL_DOWN -> Component.literal("-1s");
            case CALL_UP -> Component.literal("+1s");
            case SHOTS_DOWN -> Component.translatable("screen.cbc_stratagems.editor.shots_down");
            case SHOTS_UP -> Component.translatable("screen.cbc_stratagems.editor.shots_up");
            case RADIUS_DOWN -> Component.translatable("screen.cbc_stratagems.editor.radius_down");
            case RADIUS_UP -> Component.translatable("screen.cbc_stratagems.editor.radius_up");
            case ITER_DOWN -> Component.translatable("screen.cbc_stratagems.editor.iter_down");
            case ITER_UP -> Component.translatable("screen.cbc_stratagems.editor.iter_up");
        };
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
        return ticks + "t / " + String.format(java.util.Locale.ROOT, "%.1fs", ticks / 20.0D);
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

    private Layout layout() {
        int top = 30;
        int bottom = this.height - MARGIN;
        int leftX = MARGIN;
        int right = this.width - MARGIN;
        int leftWidth = Math.min(190, Math.max(140, this.width / 4));
        int rightWidth = Math.min(112, Math.max(88, this.width / 6));
        int rightX = right - rightWidth;
        int centerX = leftX + leftWidth + 8;
        int centerWidth = Math.max(120, rightX - centerX - 8);
        return new Layout(top, bottom, leftX, leftWidth, centerX, centerWidth, rightX, right);
    }

    private static StratagemDefinitionSummary defaultDefinition() {
        return new StratagemDefinitionSummary(
                CBCStratagems.id("custom/new_stratagem"),
                Component.translatable("stratagem.cbc_stratagems.custom"),
                CBCStratagems.id("textures/icon/orbital_precision_strike.png"),
                List.of(StratagemCommand.UP, StratagemCommand.DOWN, StratagemCommand.LEFT, StratagemCommand.RIGHT),
                1200L,
                100,
                defaultFirePlan()
        );
    }

    private static StratagemFirePlan defaultFirePlan() {
        ResourceLocation projectileId = ResourceLocation.fromNamespaceAndPath("createbigcannons", "he_shell");
        ResourceLocation fuzeId = ResourceLocation.fromNamespaceAndPath("createbigcannons", "impact_fuze");
        StratagemProjectileStackSpec projectile = new StratagemProjectileStackSpec(
                projectileId,
                1,
                Optional.of(new StratagemProjectileStackSpec.FuzeSpec(fuzeId, Optional.empty(), Optional.empty())),
                Optional.empty(),
                Optional.empty()
        );
        StratagemFireEntry entry = new StratagemFireEntry(
                projectile,
                1,
                20,
                StratagemTargetingSpec.DEFAULT,
                StratagemTrajectorySpec.DEFAULT,
                StratagemLaunchSpec.DEFAULT
        );
        return new StratagemFirePlan(StratagemFirePlanType.INSTANT, List.of(new StratagemFirePhase(0, 1, 80, List.of(entry))));
    }

    private enum EditorAction {
        SAVE,
        TOGGLE_TYPE,
        CALL_DOWN,
        CALL_UP,
        SHOTS_DOWN,
        SHOTS_UP,
        RADIUS_DOWN,
        RADIUS_UP,
        ITER_DOWN,
        ITER_UP
    }

    private record ActionButton(EditorAction action, int x, int y, int width, int height, boolean enabled) {
        private boolean contains(double mouseX, double mouseY) {
            return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
        }
    }

    private record Layout(
            int top,
            int bottom,
            int leftX,
            int leftWidth,
            int centerX,
            int centerWidth,
            int rightX,
            int right
    ) {
    }
}
