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
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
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
    private static final int TIMELINE_HEIGHT = 54;
    private static final int MIN_DURATION_TICKS = 20;
    private static final double PLANE_RANGE = 64.0D;

    private StratagemDefinitionSummary definition;
    private StratagemFirePlanType planType;
    private final boolean disabled;
    private final boolean overwrite;
    private final List<FireAction> actions;
    private final List<ActionButton> buttons = new ArrayList<>();
    private int selectedAction;
    private boolean draggingTimeline;
    private boolean draggingPlane;

    private StratagemEditorScreen(StratagemDefinitionSummary definition, boolean disabled, boolean overwrite) {
        super(Component.translatable("screen.cbc_stratagems.editor.title"));
        this.definition = definition;
        this.planType = definition.firePlan().type();
        this.disabled = disabled;
        this.overwrite = overwrite;
        this.actions = new ArrayList<>(actionsFrom(definition.firePlan()));
        if (this.actions.isEmpty()) {
            this.actions.add(new FireAction(0, defaultEntry()));
        }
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
        renderArrangement(graphics, layout, mouseX, mouseY);
        renderControls(graphics, layout, mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }

        for (ActionButton actionButton : buttons) {
            if (actionButton.contains(mouseX, mouseY) && actionButton.enabled()) {
                apply(actionButton.action());
                return true;
            }
        }

        Layout layout = layout();
        if (timelineBounds(layout).contains(mouseX, mouseY)) {
            updateSelectedTimeline(mouseX, timelineBounds(layout));
            draggingTimeline = true;
            return true;
        }
        if (planeBounds(layout).contains(mouseX, mouseY)) {
            updateSelectedPlane(mouseX, mouseY, planeBounds(layout));
            draggingPlane = true;
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (button == 0 && draggingTimeline) {
            updateSelectedTimeline(mouseX, timelineBounds(layout()));
            return true;
        }
        if (button == 0 && draggingPlane) {
            updateSelectedPlane(mouseX, mouseY, planeBounds(layout()));
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0) {
            draggingTimeline = false;
            draggingPlane = false;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private void renderOverview(GuiGraphics graphics, Layout layout) {
        int x = layout.leftX() + 12;
        int y = layout.top() + 12;
        FireAction selected = selectedFireAction();
        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.identity"), x, y, ACCENT, false);
        drawClipped(graphics, definition.name(), x, y + 16, layout.leftWidth() - 24, TEXT);
        drawClipped(graphics, Component.literal(definition.id().toString()), x, y + 28, layout.leftWidth() - 24, MUTED);
        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.command", commandText(definition.command())), x, y + 46, MUTED, false);

        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.ammo"), x, y + 76, ACCENT, false);
        drawClipped(graphics, Component.literal(selected.entry().projectileStack().id().toString()), x, y + 92, layout.leftWidth() - 24, TEXT);
        selected.entry().projectileStack().fuze().ifPresent(fuze -> drawClipped(graphics, Component.literal(fuze.id().toString()), x, y + 104, layout.leftWidth() - 24, MUTED));

        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.type"), x, y + 134, ACCENT, false);
        graphics.drawString(this.font, planTypeText(), x, y + 150, TEXT, false);
        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.call_time", ticks(definition.countdownTicks())), x, y + 168, MUTED, false);
        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.action_count", actions.size()), x, y + 180, MUTED, false);
        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.selected_time", ticks(selected.fireTick())), x, y + 192, MUTED, false);
        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.selected_offset", decimal(offsetX(selected.entry())), decimal(offsetZ(selected.entry()))), x, y + 204, MUTED, false);
    }

    private void renderArrangement(GuiGraphics graphics, Layout layout, int mouseX, int mouseY) {
        int x = layout.centerX() + 12;
        int y = layout.top() + 12;
        int width = layout.centerWidth() - 24;

        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.timeline"), x, y, ACCENT, false);
        Rect timeline = timelineBounds(layout);
        graphics.fill(timeline.x(), timeline.y(), timeline.x() + timeline.width(), timeline.y() + timeline.height(), PANEL_LIGHT);
        int duration = timelineDuration();
        for (int i = 0; i < actions.size(); i++) {
            FireAction action = actions.get(i);
            int markerX = timeline.x() + 6 + (timeline.width() - 12) * action.fireTick() / Math.max(1, duration);
            int color = i == selectedAction ? ACCENT : TEXT;
            graphics.fill(markerX - 2, timeline.y() + 8, markerX + 3, timeline.y() + timeline.height() - 16, color);
        }
        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.duration", ticks(duration)), timeline.x() + 6, timeline.y() + timeline.height() - 12, MUTED, false);
        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.timeline_hint"), timeline.x() + Math.max(90, width / 2), timeline.y() + timeline.height() - 12, MUTED, false);

        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.target_plane"), x, y + 84, ACCENT, false);
        Rect plane = planeBounds(layout);
        graphics.fill(plane.x(), plane.y(), plane.x() + plane.width(), plane.y() + plane.height(), PANEL_LIGHT);
        int centerX = plane.x() + plane.width() / 2;
        int centerY = plane.y() + plane.height() / 2;
        graphics.fill(centerX - 1, plane.y() + 8, centerX + 1, plane.y() + plane.height() - 8, 0x88404A58);
        graphics.fill(plane.x() + 8, centerY - 1, plane.x() + plane.width() - 8, centerY + 1, 0x88404A58);
        for (int i = 0; i < actions.size(); i++) {
            FireAction action = actions.get(i);
            int pointX = planeX(plane, offsetX(action.entry()));
            int pointY = planeY(plane, offsetZ(action.entry()));
            int color = i == selectedAction ? ACCENT : TEXT;
            graphics.fill(pointX - 2, pointY - 2, pointX + 3, pointY + 3, color);
        }
        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.plane_hint"), plane.x() + 6, plane.y() + plane.height() - 12, MUTED, false);
    }

    private void renderControls(GuiGraphics graphics, Layout layout, int mouseX, int mouseY) {
        buttons.clear();
        int x = layout.rightX() + 10;
        int y = layout.top() + 12;
        int width = layout.right() - layout.rightX() - 20;
        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.controls"), x, y, ACCENT, false);

        addButton(graphics, EditorAction.SAVE, x, y + 20, width, mouseX, mouseY, true);
        addButton(graphics, EditorAction.TOGGLE_TYPE, x, y + 46, width, mouseX, mouseY, true);
        addButton(graphics, EditorAction.ADD_ACTION, x, y + 78, width, mouseX, mouseY, true);
        addButton(graphics, EditorAction.REMOVE_ACTION, x, y + 104, width, mouseX, mouseY, actions.size() > 1);
        addButton(graphics, EditorAction.CALL_DOWN, x, y + 136, width / 2 - 2, mouseX, mouseY, definition.countdownTicks() > 20);
        addButton(graphics, EditorAction.CALL_UP, x + width / 2 + 2, y + 136, width / 2 - 2, mouseX, mouseY, true);
        addButton(graphics, EditorAction.TIME_DOWN, x, y + 168, width / 2 - 2, mouseX, mouseY, selectedFireAction().fireTick() > 0);
        addButton(graphics, EditorAction.TIME_UP, x + width / 2 + 2, y + 168, width / 2 - 2, mouseX, mouseY, true);
    }

    private void addButton(GuiGraphics graphics, EditorAction action, int x, int y, int width, int mouseX, int mouseY, boolean enabled) {
        boolean hovered = enabled && mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + ACTION_HEIGHT;
        int fill = enabled ? (hovered ? SELECTED : 0xFF262C36) : 0xFF1A1D23;
        int border = enabled ? (hovered ? ACCENT : 0xFF404957) : 0xFF2A2E36;
        graphics.fill(x, y, x + width, y + ACTION_HEIGHT, border);
        graphics.fill(x + 1, y + 1, x + width - 1, y + ACTION_HEIGHT - 1, fill);
        drawClipped(graphics, actionLabel(action), x + 6, y + 6, width - 12, enabled ? TEXT : DISABLED);
        buttons.add(new ActionButton(action, x, y, width, ACTION_HEIGHT, enabled));
    }

    private void apply(EditorAction action) {
        switch (action) {
            case SAVE -> {
                syncDefinitionFromActions();
                PacketDistributor.sendToServer(new ServerboundSaveCustomStratagemPacket(definition, disabled, overwrite));
            }
            case TOGGLE_TYPE -> planType = planType == StratagemFirePlanType.INSTANT ? StratagemFirePlanType.FIRE_GRID : StratagemFirePlanType.INSTANT;
            case ADD_ACTION -> addAction();
            case REMOVE_ACTION -> removeSelectedAction();
            case CALL_DOWN -> definition = withCountdown(Math.max(20, definition.countdownTicks() - 20));
            case CALL_UP -> definition = withCountdown(definition.countdownTicks() + 20);
            case TIME_DOWN -> setSelectedFireTick(selectedFireAction().fireTick() - 10);
            case TIME_UP -> setSelectedFireTick(selectedFireAction().fireTick() + 10);
        }
    }

    private void addAction() {
        FireAction copy = selectedFireAction();
        int newTick = copy.fireTick() + 20;
        actions.add(new FireAction(newTick, copy.entry()));
        selectedAction = actions.size() - 1;
        sortActions();
    }

    private void removeSelectedAction() {
        if (actions.size() <= 1) {
            return;
        }
        actions.remove(selectedAction);
        selectedAction = Math.min(selectedAction, actions.size() - 1);
    }

    private void updateSelectedTimeline(double mouseX, Rect timeline) {
        int duration = timelineDuration();
        int fireTick = Mth.clamp((int)Math.round((mouseX - timeline.x() - 6.0D) / Math.max(1.0D, timeline.width() - 12.0D) * duration), 0, duration);
        int nearest = nearestActionOnTimeline(fireTick);
        if (nearest >= 0 && Math.abs(actions.get(nearest).fireTick() - fireTick) <= Math.max(8, duration / 30)) {
            selectedAction = nearest;
        }
        setSelectedFireTick(fireTick);
    }

    private void updateSelectedPlane(double mouseX, double mouseY, Rect plane) {
        double x = Mth.clamp((mouseX - (plane.x() + plane.width() / 2.0D)) / (plane.width() / 2.0D - 8.0D) * PLANE_RANGE, -PLANE_RANGE, PLANE_RANGE);
        double z = Mth.clamp((mouseY - (plane.y() + plane.height() / 2.0D)) / (plane.height() / 2.0D - 8.0D) * PLANE_RANGE, -PLANE_RANGE, PLANE_RANGE);
        FireAction action = selectedFireAction();
        actions.set(selectedAction, new FireAction(action.fireTick(), withPointOffset(action.entry(), x, z)));
    }

    private int nearestActionOnTimeline(int fireTick) {
        int nearest = -1;
        int distance = Integer.MAX_VALUE;
        for (int i = 0; i < actions.size(); i++) {
            int nextDistance = Math.abs(actions.get(i).fireTick() - fireTick);
            if (nextDistance < distance) {
                nearest = i;
                distance = nextDistance;
            }
        }
        return nearest;
    }

    private void setSelectedFireTick(int fireTick) {
        FireAction action = selectedFireAction();
        actions.set(selectedAction, new FireAction(Math.max(0, fireTick), action.entry()));
        sortActions();
    }

    private void sortActions() {
        FireAction selected = selectedFireAction();
        actions.sort(Comparator.comparingInt(FireAction::fireTick));
        selectedAction = Math.max(0, actions.indexOf(selected));
    }

    private void syncDefinitionFromActions() {
        List<FireAction> sorted = actions.stream()
                .sorted(Comparator.comparingInt(FireAction::fireTick))
                .toList();
        StratagemFirePlan firePlan = planType == StratagemFirePlanType.FIRE_GRID
                ? fireGridPlan(sorted)
                : instantPlan(sorted);
        definition = new StratagemDefinitionSummary(definition.id(), definition.name(), definition.icon(), definition.command(), definition.cooldownTicks(), definition.countdownTicks(), firePlan);
    }

    private StratagemFirePlan fireGridPlan(List<FireAction> sorted) {
        List<StratagemFirePhase> phases = sorted.stream()
                .map(action -> new StratagemFirePhase(action.fireTick(), 1, 0, List.of(singleShot(action.entry(), 0))))
                .toList();
        return new StratagemFirePlan(StratagemFirePlanType.FIRE_GRID, phases);
    }

    private StratagemFirePlan instantPlan(List<FireAction> sorted) {
        List<StratagemFireEntry> entries = new ArrayList<>();
        for (int i = 0; i < sorted.size(); i++) {
            int interval = i + 1 < sorted.size() ? Math.max(0, sorted.get(i + 1).fireTick() - sorted.get(i).fireTick()) : 0;
            entries.add(singleShot(sorted.get(i).entry(), interval));
        }
        return new StratagemFirePlan(StratagemFirePlanType.INSTANT, List.of(new StratagemFirePhase(0, 1, 0, entries)));
    }

    private StratagemFireEntry singleShot(StratagemFireEntry entry, int shotIntervalTicks) {
        return new StratagemFireEntry(entry.projectileStack(), 1, shotIntervalTicks, entry.targeting(), entry.trajectory(), entry.launch());
    }

    private StratagemDefinitionSummary withCountdown(int countdownTicks) {
        return new StratagemDefinitionSummary(definition.id(), definition.name(), definition.icon(), definition.command(), definition.cooldownTicks(), countdownTicks, definition.firePlan());
    }

    private FireAction selectedFireAction() {
        selectedAction = Mth.clamp(selectedAction, 0, actions.size() - 1);
        return actions.get(selectedAction);
    }

    private int timelineDuration() {
        int max = MIN_DURATION_TICKS;
        for (FireAction action : actions) {
            max = Math.max(max, action.fireTick() + 20);
        }
        return max;
    }

    private Rect timelineBounds(Layout layout) {
        return new Rect(layout.centerX() + 12, layout.top() + 30, layout.centerWidth() - 24, TIMELINE_HEIGHT);
    }

    private Rect planeBounds(Layout layout) {
        int x = layout.centerX() + 12;
        int y = layout.top() + 116;
        int width = layout.centerWidth() - 24;
        int size = Math.min(width, Math.max(96, layout.bottom() - y - 12));
        return new Rect(x + (width - size) / 2, y, size, size);
    }

    private int planeX(Rect plane, double offsetX) {
        return plane.x() + plane.width() / 2 + (int)Math.round(offsetX / PLANE_RANGE * (plane.width() / 2.0D - 8.0D));
    }

    private int planeY(Rect plane, double offsetZ) {
        return plane.y() + plane.height() / 2 + (int)Math.round(offsetZ / PLANE_RANGE * (plane.height() / 2.0D - 8.0D));
    }

    private double offsetX(StratagemFireEntry entry) {
        return entry.targeting().type() == StratagemTargetingType.VECTOR_PATH ? entry.targeting().startOffsetX() : 0.0D;
    }

    private double offsetZ(StratagemFireEntry entry) {
        return entry.targeting().type() == StratagemTargetingType.VECTOR_PATH ? entry.targeting().startOffsetZ() : 0.0D;
    }

    private StratagemFireEntry withPointOffset(StratagemFireEntry entry, double x, double z) {
        StratagemTargetingSpec targeting = new StratagemTargetingSpec(
                StratagemTargetingType.VECTOR_PATH,
                StratagemTargetMode.MARKER,
                StratagemTargetDistribution.POINT,
                0.0D,
                x,
                z,
                x,
                z,
                entry.targeting().lockRadius(),
                entry.targeting().hostileOnly()
        );
        return new StratagemFireEntry(entry.projectileStack(), 1, entry.shotIntervalTicks(), targeting, entry.trajectory(), entry.launch());
    }

    private Component planTypeText() {
        return planType == StratagemFirePlanType.FIRE_GRID
                ? Component.translatable("screen.cbc_stratagems.fire_plan.type.fire_grid")
                : Component.translatable("screen.cbc_stratagems.fire_plan.type.instant");
    }

    private Component actionLabel(EditorAction action) {
        return switch (action) {
            case SAVE -> Component.translatable("screen.cbc_stratagems.editor.save");
            case TOGGLE_TYPE -> Component.translatable("screen.cbc_stratagems.editor.toggle_type");
            case ADD_ACTION -> Component.translatable("screen.cbc_stratagems.editor.add_action");
            case REMOVE_ACTION -> Component.translatable("screen.cbc_stratagems.editor.remove_action");
            case CALL_DOWN -> Component.literal("-1s");
            case CALL_UP -> Component.literal("+1s");
            case TIME_DOWN -> Component.literal("-10t");
            case TIME_UP -> Component.literal("+10t");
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

    private String decimal(double value) {
        return String.format(java.util.Locale.ROOT, "%.1f", value);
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

    private static List<FireAction> actionsFrom(StratagemFirePlan firePlan) {
        List<FireAction> actions = new ArrayList<>();
        if (firePlan.type() == StratagemFirePlanType.FIRE_GRID) {
            for (StratagemFirePhase phase : firePlan.phases()) {
                for (int iteration = 0; iteration < phase.iterations(); iteration++) {
                    int cursor = phase.delayTicks() + iteration * Math.max(1, phase.iterationIntervalTicks());
                    for (StratagemFireEntry entry : phase.entries()) {
                        for (int shot = 0; shot < entry.shots(); shot++) {
                            actions.add(new FireAction(cursor + shot * Math.max(0, entry.shotIntervalTicks()), singleShotStatic(entry, 0)));
                        }
                        cursor += Math.max(0, entry.shots() * entry.shotIntervalTicks());
                    }
                }
            }
        } else {
            int cursor = 0;
            for (StratagemFirePhase phase : firePlan.phases()) {
                for (StratagemFireEntry entry : phase.entries()) {
                    for (int shot = 0; shot < entry.shots(); shot++) {
                        actions.add(new FireAction(cursor + shot * Math.max(0, entry.shotIntervalTicks()), singleShotStatic(entry, 0)));
                    }
                    cursor += Math.max(0, entry.shots() * entry.shotIntervalTicks());
                }
            }
        }
        actions.sort(Comparator.comparingInt(FireAction::fireTick));
        return actions;
    }

    private static StratagemFireEntry singleShotStatic(StratagemFireEntry entry, int shotIntervalTicks) {
        return new StratagemFireEntry(entry.projectileStack(), 1, shotIntervalTicks, entry.targeting(), entry.trajectory(), entry.launch());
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
        StratagemFireEntry entry = defaultEntry();
        return new StratagemFirePlan(StratagemFirePlanType.INSTANT, List.of(new StratagemFirePhase(0, 1, 0, List.of(entry))));
    }

    private static StratagemFireEntry defaultEntry() {
        ResourceLocation projectileId = ResourceLocation.fromNamespaceAndPath("createbigcannons", "he_shell");
        ResourceLocation fuzeId = ResourceLocation.fromNamespaceAndPath("createbigcannons", "impact_fuze");
        StratagemProjectileStackSpec projectile = new StratagemProjectileStackSpec(
                projectileId,
                1,
                Optional.of(new StratagemProjectileStackSpec.FuzeSpec(fuzeId, Optional.empty(), Optional.empty())),
                Optional.empty(),
                Optional.empty()
        );
        return new StratagemFireEntry(
                projectile,
                1,
                0,
                StratagemTargetingSpec.DEFAULT,
                StratagemTrajectorySpec.DEFAULT,
                StratagemLaunchSpec.DEFAULT
        );
    }

    private enum EditorAction {
        SAVE,
        TOGGLE_TYPE,
        ADD_ACTION,
        REMOVE_ACTION,
        CALL_DOWN,
        CALL_UP,
        TIME_DOWN,
        TIME_UP
    }

    private record FireAction(int fireTick, StratagemFireEntry entry) {
    }

    private record ActionButton(EditorAction action, int x, int y, int width, int height, boolean enabled) {
        private boolean contains(double mouseX, double mouseY) {
            return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
        }
    }

    private record Rect(int x, int y, int width, int height) {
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
