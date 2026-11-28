package com.aeroseira.cbcstratagems.client;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.client.ui.StratagemScreen;
import com.aeroseira.cbcstratagems.client.ui.StratagemUiTheme.ScreenTheme;
import com.aeroseira.cbcstratagems.compat.cbc.CbcProjectileCatalog;
import com.aeroseira.cbcstratagems.network.ClientboundStratagemSaveResultPacket;
import com.aeroseira.cbcstratagems.network.ServerboundSaveCustomStratagemPacket;
import com.aeroseira.cbcstratagems.stratagem.StratagemCommand;
import com.aeroseira.cbcstratagems.stratagem.StratagemDefinitionSummary;
import com.aeroseira.cbcstratagems.stratagem.StratagemFireEntry;
import com.aeroseira.cbcstratagems.stratagem.StratagemFirePlan;
import com.aeroseira.cbcstratagems.stratagem.StratagemFireSchedule;
import com.aeroseira.cbcstratagems.stratagem.StratagemLaunchSpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemProjectileStackSpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemTargetDistribution;
import com.aeroseira.cbcstratagems.stratagem.StratagemTargetingSpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemTargetingType;
import com.aeroseira.cbcstratagems.stratagem.StratagemTerminalEntry;
import com.aeroseira.cbcstratagems.stratagem.StratagemTrajectoryMode;
import com.aeroseira.cbcstratagems.stratagem.StratagemTrajectorySpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemValidator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 战备编辑器：左列基础信息，中央时间轴 + 落点坐标系 + 炮弹组件，
 * 右列选中齐射的参数行，底部保存/齐射管理/返回与错误回显。
 * 编辑直接作用于统一时间线模型的齐射列表，不做摊平或类型覆盖。
 */
public final class StratagemEditorScreen extends StratagemScreen {
    private static final int LEFT_WIDTH = 176;
    private static final int RIGHT_WIDTH = 156;
    private static final int ROW_HEIGHT = 16;
    private static final int TIMELINE_HEIGHT = 64;
    private static final int COMPONENT_STRIP_HEIGHT = 68;
    private static final int BOTTOM_BAR = 26;
    private static final double PLANE_RANGE = 64.0D;
    private static final int MAX_COMMAND_LENGTH = 16;
    private static final int MAX_START_TICKS = 6000;
    private static final ResourceLocation FALLBACK_ICON = CBCStratagems.id("textures/item/stratagem_device.png");
    private static final ResourceLocation DEFAULT_PROJECTILE = ResourceLocation.fromNamespaceAndPath("createbigcannons", "he_shell");
    private static final ResourceLocation DEFAULT_FUZE = ResourceLocation.fromNamespaceAndPath("createbigcannons", "impact_fuze");

    private final ResourceLocation id;
    private final boolean overwrite;
    private String nameText;
    private String iconText;
    private String idText;
    private final List<StratagemCommand> command = new ArrayList<>();
    private long cooldownTicks;
    private int countdownTicks;
    private boolean disabled;
    private final List<StratagemFireEntry> volleys = new ArrayList<>();
    private int selectedVolley;
    private boolean dirty;
    private boolean confirmingExit;
    private List<Component> saveErrors = List.of();
    private int rightScroll;
    private boolean suppressBoxEvents;
    private boolean draggingTimeline;
    private boolean draggingPlane;
    private ResourceLocation fuzeId;
    private ResourceLocation tracerId;
    private ResourceLocation fluidId;
    private boolean dropdownOpen;
    private DropdownTarget dropdownTarget;
    private final List<DropdownEntry> dropdownAll = new ArrayList<>();
    private final List<DropdownEntry> dropdownEntries = new ArrayList<>();
    private int dropdownScroll;

    private EditBox nameBox;
    private EditBox iconBox;
    private EditBox idBox;
    private EditBox fuzeTimerBox;
    private EditBox fuzeDistanceBox;
    private EditBox fluidAmountBox;
    private EditBox dropdownFilterBox;
    private Rect fuzeSelectorRect;
    private Rect tracerSelectorRect;
    private Rect fluidSelectorRect;
    private Button saveButton;
    private Button backButton;
    private Button addVolleyButton;
    private Button removeVolleyButton;
    private Button discardButton;
    private Button continueButton;
    private final List<EditBox> stripBoxes = new ArrayList<>();
    private final List<Button> padButtons = new ArrayList<>();
    private final List<Row> leftRows = new ArrayList<>();
    private final List<Row> rightRows = new ArrayList<>();

    private StratagemEditorScreen(StratagemDefinitionSummary definition, boolean disabled, boolean overwrite) {
        super(Component.translatable("screen.cbc_stratagems.editor.title"));
        this.id = definition.id();
        this.overwrite = overwrite;
        this.nameText = definition.name().getString();
        this.iconText = definition.icon().toString();
        this.idText = overwrite && definition.id().getPath().startsWith("custom/")
                ? definition.id().getPath().substring("custom/".length())
                : "new_stratagem";
        this.command.addAll(definition.command());
        this.cooldownTicks = definition.cooldownTicks();
        this.countdownTicks = definition.countdownTicks();
        this.disabled = disabled;
        this.volleys.addAll(definition.firePlan().volleys());
        if (this.volleys.isEmpty()) {
            this.volleys.add(defaultVolley());
        }
    }

    public static StratagemEditorScreen create() {
        return new StratagemEditorScreen(defaultDefinition(), true, false);
    }

    public static StratagemEditorScreen edit(StratagemTerminalEntry entry) {
        return new StratagemEditorScreen(entry.definition(), entry.disabled(), true);
    }

    // ---------------------------------------------------------------- 初始化

    @Override
    protected void init() {
        clearWidgets();
        stripBoxes.clear();
        padButtons.clear();
        Layout layout = layout();

        nameBox = addBox(layout.leftX() + 8, layout.top() + 20, layout.leftWidth() - 16, 16, 64);
        nameBox.setValue(nameText);
        nameBox.setResponder(value -> {
            if (!suppressBoxEvents) {
                nameText = value;
                dirty = true;
            }
        });

        iconBox = addBox(layout.leftX() + 8, layout.top() + 56, layout.leftWidth() - 40, 16, 128);
        iconBox.setValue(iconText);
        iconBox.setResponder(value -> {
            if (!suppressBoxEvents) {
                iconText = value;
                dirty = true;
            }
        });

        idBox = addBox(layout.leftX() + 8, layout.top() + 92, layout.leftWidth() - 16, 16, 48);
        idBox.setValue(idText);
        idBox.setEditable(!overwrite);
        idBox.setFilter(text -> text.chars().allMatch(StratagemEditorScreen::isValidPathChar));
        idBox.setResponder(value -> {
            if (!suppressBoxEvents && !overwrite) {
                idText = value;
                dirty = true;
            }
        });

        int padY = layout.top() + 164;
        addPadButton(layout.leftX() + 8, padY, "↑", () -> appendCommand(StratagemCommand.UP));
        addPadButton(layout.leftX() + 32, padY, "↓", () -> appendCommand(StratagemCommand.DOWN));
        addPadButton(layout.leftX() + 56, padY, "←", () -> appendCommand(StratagemCommand.LEFT));
        addPadButton(layout.leftX() + 80, padY, "→", () -> appendCommand(StratagemCommand.RIGHT));
        addPadButton(layout.leftX() + 104, padY, "⌫", () -> {
            if (!command.isEmpty()) {
                command.removeLast();
                dirty = true;
            }
        });
        addPadButton(layout.leftX() + 128, padY, "×", () -> {
            command.clear();
            dirty = true;
        });

        int stripBoxY = layout.bottom() - COMPONENT_STRIP_HEIGHT + 24;
        int stripX = layout.centerX() + 8;
        int stripWidth = (layout.centerWidth() - 24) / 3;
        fuzeSelectorRect = new Rect(stripX, stripBoxY, stripWidth - 4, 14);
        fuzeTimerBox = addStripBox(stripX + stripWidth, stripBoxY, stripWidth - 4);
        fuzeTimerBox.setFilter(StratagemEditorScreen::isDigitsOnly);
        fuzeDistanceBox = addStripBox(stripX + stripWidth * 2, stripBoxY, stripWidth - 4);
        fuzeDistanceBox.setFilter(StratagemEditorScreen::isDigitsOnly);
        tracerSelectorRect = new Rect(stripX, stripBoxY + 24, stripWidth - 4, 14);
        fluidSelectorRect = new Rect(stripX + stripWidth, stripBoxY + 24, stripWidth - 4, 14);
        fluidAmountBox = addStripBox(stripX + stripWidth * 2, stripBoxY + 24, stripWidth - 4);
        fluidAmountBox.setFilter(StratagemEditorScreen::isDigitsOnly);

        dropdownFilterBox = addBox(0, 0, 224, 14, 48);
        dropdownFilterBox.setHint(Component.translatable("screen.cbc_stratagems.editor.dropdown_filter"));
        dropdownFilterBox.setResponder(value -> refilterDropdown());
        dropdownFilterBox.visible = false;

        int barY = layout.bottom() + 8;
        saveButton = addRenderableWidget(Button.builder(Component.translatable("screen.cbc_stratagems.editor.save"), pressed -> save())
                .bounds(layout.leftX(), barY, 68, 18)
                .build());
        addVolleyButton = addRenderableWidget(Button.builder(Component.translatable("screen.cbc_stratagems.editor.add_volley"), pressed -> addVolley())
                .bounds(layout.leftX() + 74, barY, 68, 18)
                .build());
        removeVolleyButton = addRenderableWidget(Button.builder(Component.translatable("screen.cbc_stratagems.editor.remove_volley"), pressed -> removeVolley())
                .bounds(layout.leftX() + 148, barY, 68, 18)
                .build());
        backButton = addRenderableWidget(Button.builder(Component.translatable("screen.cbc_stratagems.editor.back"), pressed -> requestExit())
                .bounds(layout.leftX() + 222, barY, 68, 18)
                .build());

        int confirmWidth = 220;
        int confirmX = (this.width - confirmWidth) / 2;
        int confirmY = this.height / 2 - 8;
        discardButton = addRenderableWidget(Button.builder(Component.translatable("screen.cbc_stratagems.editor.discard"), pressed -> {
            dirty = false;
            confirmingExit = false;
            exitToTerminal();
        }).bounds(confirmX + 8, confirmY + 24, 98, 18).build());
        continueButton = addRenderableWidget(Button.builder(Component.translatable("screen.cbc_stratagems.editor.continue_edit"), pressed -> confirmingExit = false)
                .bounds(confirmX + 114, confirmY + 24, 98, 18)
                .build());

        loadBoxesFromVolley(selectedVolley());
        updateWidgetVisibility();
    }

    private EditBox addBox(int x, int y, int width, int height, int maxLength) {
        EditBox box = new EditBox(this.font, x, y, width, height, Component.empty());
        box.setMaxLength(maxLength);
        return addRenderableWidget(box);
    }

    private EditBox addStripBox(int x, int y, int width) {
        EditBox box = addBox(x, y, width, 14, 128);
        box.setResponder(value -> {
            if (!suppressBoxEvents) {
                dirty = true;
            }
        });
        stripBoxes.add(box);
        return box;
    }

    private void addPadButton(int x, int y, String label, Runnable action) {
        padButtons.add(addRenderableWidget(Button.builder(Component.literal(label), pressed -> action.run())
                .bounds(x, y, 20, 16)
                .build()));
    }

    // ---------------------------------------------------------------- 事件

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (dropdownOpen) {
            if (button == 0) {
                dropdownFilterBox.mouseClicked(mouseX, mouseY, button);
                handleDropdownClick(mouseX, mouseY);
            }
            return true;
        }
        if (confirmingExit) {
            super.mouseClicked(mouseX, mouseY, button);
            return true;
        }
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (button != 0) {
            return false;
        }

        if (fuzeSelectorRect.contains(mouseX, mouseY)) {
            openDropdown(DropdownTarget.FUZE);
            return true;
        }
        if (tracerSelectorRect.contains(mouseX, mouseY)) {
            openDropdown(DropdownTarget.TRACER);
            return true;
        }
        if (fluidSelectorRect.contains(mouseX, mouseY)) {
            openDropdown(DropdownTarget.FLUID);
            return true;
        }

        for (Row row : leftRows) {
            if (row.click(mouseX, mouseY, this.font)) {
                return true;
            }
        }
        for (Row row : rightRows) {
            if (row.click(mouseX, mouseY, this.font)) {
                return true;
            }
        }

        Layout layout = layout();
        Rect timeline = timelineBounds(layout);
        if (timeline.contains(mouseX, mouseY)) {
            selectNearestVolley(timeline.tickAt(mouseX, timelineDuration()));
            updateTimelineDrag(mouseX, timeline);
            draggingTimeline = true;
            return true;
        }

        Rect plane = planeBounds(layout);
        if (plane.contains(mouseX, mouseY)) {
            updatePlaneDrag(mouseX, mouseY, plane);
            draggingPlane = true;
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (!confirmingExit && button == 0 && draggingTimeline) {
            updateTimelineDrag(mouseX, timelineBounds(layout()));
            return true;
        }
        if (!confirmingExit && button == 0 && draggingPlane) {
            updatePlaneDrag(mouseX, mouseY, planeBounds(layout()));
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
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (dropdownOpen) {
            Rect bounds = dropdownBounds();
            int rowHeight = 18;
            int listHeight = bounds.height() - 34;
            dropdownScroll = Mth.clamp(dropdownScroll - (int)(scrollY * rowHeight), 0, Math.max(0, dropdownEntries.size() * rowHeight - listHeight));
            return true;
        }
        Layout layout = layout();
        if (mouseX >= layout.rightX() && mouseX < layout.rightX() + RIGHT_WIDTH && mouseY >= layout.top() && mouseY < layout.bottom()) {
            rightScroll = Math.max(0, rightScroll - (int)(scrollY * ROW_HEIGHT * 2));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (dropdownOpen) {
            if (keyCode == 256) {
                closeDropdown();
                return true;
            }
            return super.keyPressed(keyCode, scanCode, modifiers) || true;
        }
        if (confirmingExit && keyCode == 256) {
            confirmingExit = false;
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void onClose() {
        if (dirty && !confirmingExit) {
            confirmingExit = true;
            updateWidgetVisibility();
            return;
        }
        confirmingExit = false;
        super.onClose();
    }

    public void onSaveResult(ClientboundStratagemSaveResultPacket result) {
        if (result.success()) {
            dirty = false;
            saveErrors = List.of();
            return;
        }
        saveErrors = result.errors().isEmpty()
                ? List.of(Component.translatable("message.cbc_stratagems.terminal.action_failed"))
                : result.errors().stream().<Component>map(Component::literal).toList();
    }

    // ---------------------------------------------------------------- 渲染

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        updateWidgetVisibility();
        renderChrome(graphics);

        ScreenTheme theme = theme();
        Layout layout = layout();
        graphics.fill(layout.leftX(), layout.top(), layout.leftX() + layout.leftWidth(), layout.bottom(), theme.panel());
        graphics.fill(layout.centerX(), layout.top(), layout.centerX() + layout.centerWidth(), layout.bottom(), theme.panel());
        graphics.fill(layout.rightX(), layout.top(), layout.rightX() + RIGHT_WIDTH, layout.bottom(), theme.panel());

        renderLeft(graphics, layout, theme, mouseX, mouseY);
        renderCenter(graphics, layout, theme, mouseX, mouseY);
        renderRight(graphics, layout, theme, mouseX, mouseY);
        renderBottomBar(graphics, layout, theme);

        super.render(graphics, mouseX, mouseY, partialTick);

        if (dropdownOpen) {
            renderDropdown(graphics, theme, mouseX, mouseY, partialTick);
        }

        if (confirmingExit) {
            renderConfirmOverlay(graphics, theme);
            discardButton.render(graphics, mouseX, mouseY, partialTick);
            continueButton.render(graphics, mouseX, mouseY, partialTick);
        }
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // 背景由 renderChrome 统一绘制。
    }

    private void renderLeft(GuiGraphics graphics, Layout layout, ScreenTheme theme, int mouseX, int mouseY) {
        int x = layout.leftX() + 8;
        int width = layout.leftWidth() - 16;

        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.name"), x, layout.top() + 8, theme.accent(), false);
        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.icon"), x, layout.top() + 44, theme.accent(), false);
        ResourceLocation icon = ResourceLocation.tryParse(iconText);
        graphics.blit(icon != null ? icon : FALLBACK_ICON, x + width - 26, layout.top() + 56, 16, 16, 0.0F, 0.0F, 32, 32, 32, 32);

        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.id"), x, layout.top() + 80, theme.accent(), false);
        graphics.drawString(this.font, Component.literal("cbc_stratagems:custom/"), x, layout.top() + 110, theme.disabled(), false);

        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.command"), x, layout.top() + 128, theme.accent(), false);
        graphics.drawString(this.font, commandText(), x, layout.top() + 140, command.isEmpty() ? theme.disabled() : theme.text(), false);
        if (commandConflicts()) {
            graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.command_conflict"), x, layout.top() + 152, theme.danger(), false);
        }

        leftRows.clear();
        int rowY = layout.top() + 188;
        leftRows.add(Row.stepper(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.cooldown"), formatTicks(cooldownTicks),
                () -> stepCooldown(-20), () -> stepCooldown(20)));
        rowY += ROW_HEIGHT;
        leftRows.add(Row.stepper(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.countdown"), formatTicks(countdownTicks),
                () -> stepCountdown(-20), () -> stepCountdown(20)));
        rowY += ROW_HEIGHT;
        leftRows.add(Row.stepper(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.enabled"), enabledText(!disabled),
                () -> {
                    disabled = !disabled;
                    dirty = true;
                }, () -> {
                    disabled = !disabled;
                    dirty = true;
                }));
        for (Row row : leftRows) {
            row.render(graphics, this.font, theme, mouseX, mouseY);
        }
    }

    private void renderCenter(GuiGraphics graphics, Layout layout, ScreenTheme theme, int mouseX, int mouseY) {
        int x = layout.centerX() + 8;

        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.timeline"), x, layout.top() + 8, theme.accent(), false);
        Rect timeline = timelineBounds(layout);
        graphics.fill(timeline.x(), timeline.y(), timeline.x() + timeline.width(), timeline.y() + timeline.height(), theme.panelLight());
        renderTimeline(graphics, timeline, theme);

        Rect plane = planeBounds(layout);
        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.target_plane"), x, plane.y() - 12, theme.accent(), false);
        graphics.fill(plane.x(), plane.y(), plane.x() + plane.width(), plane.y() + plane.height(), theme.panelLight());
        renderPlane(graphics, plane, theme);

        int stripTop = layout.bottom() - COMPONENT_STRIP_HEIGHT;
        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.components"), x, stripTop + 2, theme.accent(), false);
        int labelY = stripTop + 14;
        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.field.fuze"), fuzeSelectorRect.x(), labelY, theme.muted(), false);
        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.field.fuze_timer"), fuzeTimerBox.getX(), labelY, theme.muted(), false);
        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.field.fuze_distance"), fuzeDistanceBox.getX(), labelY, theme.muted(), false);
        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.field.tracer"), tracerSelectorRect.x(), labelY + 24, theme.muted(), false);
        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.field.fluid"), fluidSelectorRect.x(), labelY + 24, theme.muted(), false);
        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.field.fluid_amount"), fluidAmountBox.getX(), labelY + 24, theme.muted(), false);

        renderSelector(graphics, fuzeSelectorRect, fuzeId, theme, mouseX, mouseY);
        renderSelector(graphics, tracerSelectorRect, tracerId, theme, mouseX, mouseY);
        renderSelector(graphics, fluidSelectorRect, fluidId, theme, mouseX, mouseY);
    }

    private void renderSelector(GuiGraphics graphics, Rect rect, ResourceLocation value, ScreenTheme theme, int mouseX, int mouseY) {
        boolean hovered = rect.contains(mouseX, mouseY);
        graphics.fill(rect.x(), rect.y(), rect.x() + rect.width(), rect.y() + rect.height(), hovered ? theme.selected() : theme.panelLight());
        String text = value == null
                ? Component.translatable("screen.cbc_stratagems.editor.select_none").getString()
                : shortId(value);
        drawClipped(graphics, Component.literal(text), rect.x() + 4, rect.y() + 3, rect.width() - 8, value == null ? theme.disabled() : theme.text());
    }

    private void renderTimeline(GuiGraphics graphics, Rect timeline, ScreenTheme theme) {
        int duration = timelineDuration();
        for (int i = 0; i < volleys.size(); i++) {
            StratagemFireEntry volley = volleys.get(i);
            int color = i == selectedVolley ? theme.accent() : theme.text();
            for (int round = 0; round < Math.max(1, volley.repeat()); round++) {
                int tick = StratagemFireSchedule.roundStartTick(volley, round);
                int markerX = timeline.x() + 6 + (int)Math.round((timeline.width() - 12.0D) * tick / duration);
                int markerColor = round == 0 ? color : theme.muted();
                int half = round == 0 ? 2 : 1;
                graphics.fill(markerX - half, timeline.y() + 8, markerX + half + 1, timeline.y() + timeline.height() - 16, markerColor);
            }
        }
        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.duration", formatTicks(timelineDuration())), timeline.x() + 6, timeline.y() + timeline.height() - 12, theme.muted(), false);
        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.timeline_hint"), timeline.x() + Math.max(96, timeline.width() / 2), timeline.y() + timeline.height() - 12, theme.muted(), false);
    }

    private void renderPlane(GuiGraphics graphics, Rect plane, ScreenTheme theme) {
        int centerX = plane.x() + plane.width() / 2;
        int centerY = plane.y() + plane.height() / 2;
        graphics.fill(centerX - 1, plane.y() + 8, centerX + 1, plane.y() + plane.height() - 8, theme.hovered());
        graphics.fill(plane.x() + 8, centerY - 1, plane.x() + plane.width() - 8, centerY + 1, theme.hovered());

        StratagemTargetingSpec targeting = selectedVolley().targeting();
        switch (targeting.type()) {
            case PRECISE -> {
                graphics.fill(centerX - 2, centerY - 2, centerX + 3, centerY + 3, theme.accent());
                graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.plane_none"), plane.x() + 6, plane.y() + plane.height() - 12, theme.muted(), false);
            }
            case RANDOM_AREA -> {
                drawCircle(graphics, centerX, centerY, plane, targeting.radius(), theme.accent());
                graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.plane_hint"), plane.x() + 6, plane.y() + plane.height() - 12, theme.muted(), false);
            }
            case AUTO_LOCK -> {
                drawCircle(graphics, centerX, centerY, plane, targeting.lockRadius(), theme.accent());
                graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.plane_hint"), plane.x() + 6, plane.y() + plane.height() - 12, theme.muted(), false);
            }
            case VECTOR_PATH -> {
                int startX = planeX(plane, targeting.startOffsetX());
                int startY = planeY(plane, targeting.startOffsetZ());
                int endX = planeX(plane, targeting.endOffsetX());
                int endY = planeY(plane, targeting.endOffsetZ());
                drawLine(graphics, startX, startY, endX, endY, theme.muted());
                graphics.fill(startX - 2, startY - 2, startX + 3, startY + 3, theme.accent());
                graphics.fill(endX - 2, endY - 2, endX + 3, endY + 3, theme.text());
                graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.plane_hint"), plane.x() + 6, plane.y() + plane.height() - 12, theme.muted(), false);
            }
        }
        if (targeting.relativeToThrower()) {
            graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.plane_forward"),
                    plane.x() + 6, plane.y() + 4, theme.accent(), true);
        }
    }

    private void drawCircle(GuiGraphics graphics, int centerX, int centerY, Rect plane, double radius, int color) {
        double pixelRadius = radius / PLANE_RANGE * (plane.width() / 2.0D - 8.0D);
        for (int i = 0; i < 48; i++) {
            double angle = Math.PI * 2.0D * i / 48;
            int dotX = centerX + (int)Math.round(Math.cos(angle) * pixelRadius);
            int dotY = centerY + (int)Math.round(Math.sin(angle) * pixelRadius);
            graphics.fill(dotX - 1, dotY - 1, dotX + 1, dotY + 1, color);
        }
        graphics.fill(centerX - 1, centerY - 1, centerX + 2, centerY + 2, color);
    }

    private void drawLine(GuiGraphics graphics, int startX, int startY, int endX, int endY, int color) {
        int steps = Math.max(1, (int)Math.ceil(Math.hypot(endX - startX, endY - startY) / 2.0D));
        for (int i = 0; i <= steps; i++) {
            double t = (double) i / (double) steps;
            int dotX = (int)Math.round(startX + (endX - startX) * t);
            int dotY = (int)Math.round(startY + (endY - startY) * t);
            graphics.fill(dotX - 1, dotY - 1, dotX + 1, dotY + 1, color);
        }
    }

    private void renderRight(GuiGraphics graphics, Layout layout, ScreenTheme theme, int mouseX, int mouseY) {
        rightRows.clear();
        StratagemFireEntry volley = selectedVolley();
        int x = layout.rightX() + 8;
        int width = RIGHT_WIDTH - 16;
        int rowY = layout.top() + 8 - rightScroll;

        rightRows.add(Row.header(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.section.projectile")));
        rowY += ROW_HEIGHT;
        rightRows.add(Row.select(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.field.id"), shortId(volley.projectileStack().id()),
                () -> openDropdown(DropdownTarget.PROJECTILE)));
        rowY += ROW_HEIGHT;
        rightRows.add(Row.stepper(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.field.count"), Integer.toString(volley.projectileStack().count()),
                () -> stepProjectileCount(-1), () -> stepProjectileCount(1)));
        rowY += ROW_HEIGHT;

        rightRows.add(Row.header(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.section.timing")));
        rowY += ROW_HEIGHT;
        rightRows.add(Row.stepper(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.field.start"), volley.startTicks() + "t",
                () -> stepStart(-10), () -> stepStart(10)));
        rowY += ROW_HEIGHT;
        rightRows.add(Row.stepper(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.field.shots"), Integer.toString(volley.shots()),
                () -> stepShots(-1), () -> stepShots(1)));
        rowY += ROW_HEIGHT;
        rightRows.add(Row.stepper(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.field.interval"), volley.shotIntervalTicks() + "t",
                () -> stepInterval(-5), () -> stepInterval(5)));
        rowY += ROW_HEIGHT;
        rightRows.add(Row.stepper(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.field.repeat"), Integer.toString(volley.repeat()),
                () -> stepRepeat(-1), () -> stepRepeat(1)));
        rowY += ROW_HEIGHT;
        rightRows.add(Row.stepper(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.field.repeat_interval"), volley.repeatIntervalTicks() + "t",
                () -> stepRepeatInterval(-20), () -> stepRepeatInterval(20)));
        rowY += ROW_HEIGHT;

        rightRows.add(Row.header(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.section.targeting")));
        rowY += ROW_HEIGHT;
        StratagemTargetingSpec targeting = volley.targeting();
        rightRows.add(Row.stepper(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.field.targeting_type"), targetingName(targeting.type()),
                () -> cycleTargeting(-1), () -> cycleTargeting(1)));
        rowY += ROW_HEIGHT;
        rightRows.add(Row.stepper(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.field.relative_to_thrower"),
                enabledText(targeting.relativeToThrower()), this::toggleRelativeTargeting, this::toggleRelativeTargeting));
        rowY += ROW_HEIGHT;
        switch (targeting.type()) {
            case RANDOM_AREA -> {
                rightRows.add(Row.stepper(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.field.radius"), formatDecimal(targeting.radius()),
                        () -> stepRadius(-2.0D), () -> stepRadius(2.0D)));
                rowY += ROW_HEIGHT;
            }
            case AUTO_LOCK -> {
                rightRows.add(Row.stepper(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.field.lock_radius"), formatDecimal(targeting.lockRadius()),
                        () -> stepLockRadius(-2.0D), () -> stepLockRadius(2.0D)));
                rowY += ROW_HEIGHT;
                rightRows.add(Row.stepper(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.field.hostile_only"), enabledText(targeting.hostileOnly()),
                        this::toggleHostile, this::toggleHostile));
                rowY += ROW_HEIGHT;
            }
            case VECTOR_PATH -> {
                rightRows.add(Row.hint(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.vector_hint")));
                rowY += ROW_HEIGHT;
            }
            case PRECISE -> {
                rightRows.add(Row.hint(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.plane_none")));
                rowY += ROW_HEIGHT;
            }
        }

        rightRows.add(Row.header(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.section.trajectory")));
        rowY += ROW_HEIGHT;
        StratagemTrajectorySpec trajectory = volley.trajectory();
        rightRows.add(Row.stepper(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.field.trajectory_mode"), trajectoryName(trajectory.mode()),
                () -> cycleTrajectory(-1), () -> cycleTrajectory(1)));
        rowY += ROW_HEIGHT;
        if (trajectory.mode() == StratagemTrajectoryMode.FIXED) {
            rightRows.add(Row.stepper(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.field.relative_to_thrower"),
                    enabledText(trajectory.relativeToThrower()), this::toggleRelativeTrajectory, this::toggleRelativeTrajectory));
            rowY += ROW_HEIGHT;
            rightRows.add(Row.stepper(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.field.bearing"), formatDecimal(trajectory.spawnBearingDegrees()),
                    () -> stepBearing(-5.0D), () -> stepBearing(5.0D)));
            rowY += ROW_HEIGHT;
            rightRows.add(Row.stepper(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.field.distance"), formatDecimal(trajectory.spawnDistance()),
                    () -> stepDistance(-4.0D), () -> stepDistance(4.0D)));
            rowY += ROW_HEIGHT;
        } else {
            rightRows.add(Row.stepper(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.field.search_radius"), formatDecimal(trajectory.searchRadius()),
                    () -> stepSearchRadius(-4.0D), () -> stepSearchRadius(4.0D)));
            rowY += ROW_HEIGHT;
            rightRows.add(Row.stepper(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.field.min_elevation"), formatDecimal(trajectory.minElevationDegrees()),
                    () -> stepMinElevation(-5.0D), () -> stepMinElevation(5.0D)));
            rowY += ROW_HEIGHT;
        }
        rightRows.add(Row.stepper(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.field.max_obstruction"), Integer.toString(trajectory.maxObstructionBlocks()),
                () -> stepObstruction(-1), () -> stepObstruction(1)));
        rowY += ROW_HEIGHT;

        rightRows.add(Row.header(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.section.launch")));
        rowY += ROW_HEIGHT;
        StratagemLaunchSpec launch = volley.launch();
        rightRows.add(Row.stepper(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.field.spawn_height"), Integer.toString(launch.spawnHeight()),
                () -> stepSpawnHeight(-8), () -> stepSpawnHeight(8)));
        rowY += ROW_HEIGHT;
        rightRows.add(Row.stepper(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.field.power"), formatDecimal(launch.power()),
                () -> stepPower(-0.5F), () -> stepPower(0.5F)));
        rowY += ROW_HEIGHT;
        rightRows.add(Row.stepper(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.field.spread"), formatDecimal(launch.spread()),
                () -> stepSpread(-0.05F), () -> stepSpread(0.05F)));
        rowY += ROW_HEIGHT;
        rightRows.add(Row.stepper(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.field.spawn_scatter"), formatDecimal(launch.spawnScatter()),
                () -> stepSpawnScatter(-1.0D), () -> stepSpawnScatter(1.0D)));
        rowY += ROW_HEIGHT;

        int contentTop = layout.top() + 4;
        int contentBottom = layout.bottom() - 4;
        int contentHeight = rowY - (layout.top() + 8 - rightScroll);
        rightScroll = Mth.clamp(rightScroll, 0, Math.max(0, contentHeight - (contentBottom - contentTop)));
        graphics.enableScissor(layout.rightX(), contentTop, layout.rightX() + RIGHT_WIDTH, contentBottom);
        for (Row row : rightRows) {
            row.render(graphics, this.font, theme, mouseX, mouseY);
        }
        graphics.disableScissor();
    }

    private void renderBottomBar(GuiGraphics graphics, Layout layout, ScreenTheme theme) {
        int errorX = layout.leftX() + 300;
        int y = layout.bottom() + 8;
        int maxWidth = this.width - MARGIN - errorX;
        for (int i = 0; i < Math.min(2, saveErrors.size()); i++) {
            drawClipped(graphics, saveErrors.get(i), errorX, y + 2 + i * 10, maxWidth, theme.danger());
        }
    }

    private void renderConfirmOverlay(GuiGraphics graphics, ScreenTheme theme) {
        graphics.fill(0, 0, this.width, this.height, 0xC0000000);
        int panelWidth = 220;
        int panelX = (this.width - panelWidth) / 2;
        int panelY = this.height / 2 - 24;
        graphics.fill(panelX, panelY, panelX + panelWidth, panelY + 56, theme.panel());
        graphics.drawCenteredString(this.font, Component.translatable("screen.cbc_stratagems.editor.confirm_exit"), this.width / 2, panelY + 8, theme.text());
    }

    // ---------------------------------------------------------------- 交互行为

    private void updateWidgetVisibility() {
        if (nameBox == null) {
            return;
        }
        boolean mainVisible = !confirmingExit;
        nameBox.visible = mainVisible;
        iconBox.visible = mainVisible;
        for (EditBox box : stripBoxes) {
            box.visible = mainVisible;
        }
        for (Button button : padButtons) {
            button.visible = mainVisible;
        }
        saveButton.visible = mainVisible;
        backButton.visible = mainVisible;
        addVolleyButton.visible = mainVisible;
        removeVolleyButton.visible = mainVisible;
        discardButton.visible = confirmingExit;
        continueButton.visible = confirmingExit;
    }

    private void appendCommand(StratagemCommand direction) {
        if (command.size() >= MAX_COMMAND_LENGTH) {
            return;
        }
        command.add(direction);
        dirty = true;
    }

    private void addVolley() {
        flushSelectedBoxes();
        StratagemFireEntry selected = selectedVolley();
        volleys.add(selected.withTiming(selected.startTicks() + 20, selected.shots(), selected.shotIntervalTicks(), selected.repeat(), selected.repeatIntervalTicks()));
        selectedVolley = volleys.size() - 1;
        loadBoxesFromVolley(selectedVolley());
        dirty = true;
    }

    private void removeVolley() {
        if (volleys.size() <= 1) {
            return;
        }
        volleys.remove(selectedVolley);
        selectedVolley = Math.min(selectedVolley, volleys.size() - 1);
        loadBoxesFromVolley(selectedVolley());
        dirty = true;
    }

    private void selectNearestVolley(int tick) {
        int nearest = selectedVolley;
        int distance = Integer.MAX_VALUE;
        for (int i = 0; i < volleys.size(); i++) {
            int nextDistance = Math.abs(volleys.get(i).startTicks() - tick);
            if (nextDistance < distance) {
                nearest = i;
                distance = nextDistance;
            }
        }
        if (nearest != selectedVolley) {
            flushSelectedBoxes();
            selectedVolley = nearest;
            loadBoxesFromVolley(selectedVolley());
        }
    }

    private void updateTimelineDrag(double mouseX, Rect timeline) {
        int tick = timeline.tickAt(mouseX, timelineDuration());
        updateSelected(entry -> entry.withTiming(Mth.clamp(tick, 0, MAX_START_TICKS), entry.shots(), entry.shotIntervalTicks(), entry.repeat(), entry.repeatIntervalTicks()));
    }

    private void updatePlaneDrag(double mouseX, double mouseY, Rect plane) {
        double offsetX = Mth.clamp((mouseX - (plane.x() + plane.width() / 2.0D)) / (plane.width() / 2.0D - 8.0D) * PLANE_RANGE, -PLANE_RANGE, PLANE_RANGE);
        double offsetZ = Mth.clamp((mouseY - (plane.y() + plane.height() / 2.0D)) / (plane.height() / 2.0D - 8.0D) * PLANE_RANGE, -PLANE_RANGE, PLANE_RANGE);
        StratagemTargetingSpec targeting = selectedVolley().targeting();
        switch (targeting.type()) {
            case RANDOM_AREA -> updateTargeting(spec -> withRadius(spec, Math.hypot(offsetX, offsetZ)));
            case AUTO_LOCK -> updateTargeting(spec -> withLockRadius(spec, Math.hypot(offsetX, offsetZ)));
            case VECTOR_PATH -> updateTargeting(spec -> {
                double startDistance = Math.hypot(offsetX - spec.startOffsetX(), offsetZ - spec.startOffsetZ());
                double endDistance = Math.hypot(offsetX - spec.endOffsetX(), offsetZ - spec.endOffsetZ());
                if (startDistance <= endDistance) {
                    return new StratagemTargetingSpec(spec.type(), spec.mode(), spec.distribution(), spec.radius(), offsetX, offsetZ, spec.endOffsetX(), spec.endOffsetZ(), spec.lockRadius(), spec.hostileOnly(), spec.relativeToThrower());
                }
                return new StratagemTargetingSpec(spec.type(), spec.mode(), spec.distribution(), spec.radius(), spec.startOffsetX(), spec.startOffsetZ(), offsetX, offsetZ, spec.lockRadius(), spec.hostileOnly(), spec.relativeToThrower());
            });
            case PRECISE -> {
            }
        }
    }

    private void save() {
        flushSelectedBoxes();
        ResourceLocation requestedId = resolveEditorId();
        StratagemDefinitionSummary summary = buildSummary(requestedId);
        List<Component> errors = new ArrayList<>();
        if (requestedId == null) {
            errors.add(Component.translatable("screen.cbc_stratagems.editor.id_invalid"));
        } else if (!overwrite && idTaken(requestedId)) {
            errors.add(Component.translatable("screen.cbc_stratagems.editor.id_exists", requestedId.toString()));
        }
        for (String error : StratagemValidator.validateDefinition(summary.definition())) {
            errors.add(Component.literal(error));
        }
        ResourceLocation conflict = commandConflictId(summary.id(), summary.command());
        if (conflict != null) {
            errors.add(Component.translatable("screen.cbc_stratagems.editor.command_conflict_with", conflict.toString()));
        }
        if (!errors.isEmpty()) {
            saveErrors = List.copyOf(errors);
            return;
        }
        saveErrors = List.of();
        PacketDistributor.sendToServer(new ServerboundSaveCustomStratagemPacket(summary, disabled, overwrite));
    }

    private void requestExit() {
        if (dirty) {
            confirmingExit = true;
            updateWidgetVisibility();
            return;
        }
        exitToTerminal();
    }

    private void exitToTerminal() {
        StratagemClientState.lastTerminalEntries().ifPresentOrElse(
                entries -> this.minecraft.setScreen(new StratagemTerminalScreen(entries, StratagemClientState.lastTerminalCanCustomize())),
                () -> this.minecraft.setScreen(null)
        );
    }

    // ---------------------------------------------------------------- 模型读写

    private StratagemDefinitionSummary buildSummary(ResourceLocation requestedId) {
        ResourceLocation parsedIcon = ResourceLocation.tryParse(iconText);
        return new StratagemDefinitionSummary(
                requestedId != null ? requestedId : id,
                nameText.isBlank() ? Component.translatable("stratagem.cbc_stratagems.custom") : Component.literal(nameText),
                parsedIcon != null ? parsedIcon : FALLBACK_ICON,
                List.copyOf(command),
                cooldownTicks,
                countdownTicks,
                new StratagemFirePlan(volleys)
        );
    }

    /**
     * 编辑器 ID 输入框 → 自定义战备 id。只接受路径片段（custom/ 前缀由模组补齐），
     * 规则与 StratagemCustomManager.isCustomPath 一致；非法输入返回 null。
     */
    private ResourceLocation resolveEditorId() {
        String path = idText == null ? "" : idText.trim();
        if (path.isEmpty()) {
            return null;
        }
        for (String segment : path.split("/")) {
            if (segment.isEmpty() || segment.equals(".") || segment.equals("..")) {
                return null;
            }
        }
        return CBCStratagems.id("custom/" + path);
    }

    private boolean idTaken(ResourceLocation candidate) {
        if (StratagemClientState.get(candidate).isPresent()) {
            return true;
        }
        return StratagemClientState.lastTerminalEntries()
                .map(entries -> entries.stream().anyMatch(entry -> entry.id().equals(candidate)))
                .orElse(false);
    }

    private static boolean isValidPathChar(int character) {
        return character >= 'a' && character <= 'z'
                || character >= '0' && character <= '9'
                || character == '_' || character == '-' || character == '.' || character == '/';
    }

    private static boolean isDigitsOnly(String text) {
        return text.chars().allMatch(Character::isDigit);
    }

    private StratagemFireEntry selectedVolley() {
        selectedVolley = Mth.clamp(selectedVolley, 0, volleys.size() - 1);
        return volleys.get(selectedVolley);
    }

    private void updateSelected(java.util.function.Function<StratagemFireEntry, StratagemFireEntry> updater) {
        volleys.set(selectedVolley, updater.apply(selectedVolley()));
        dirty = true;
    }

    private void updateTargeting(java.util.function.Function<StratagemTargetingSpec, StratagemTargetingSpec> updater) {
        updateSelected(entry -> new StratagemFireEntry(
                entry.projectileStack(), entry.startTicks(), entry.shots(), entry.shotIntervalTicks(), entry.repeat(), entry.repeatIntervalTicks(),
                updater.apply(entry.targeting()), entry.trajectory(), entry.launch()));
    }

    private void updateTrajectory(java.util.function.Function<StratagemTrajectorySpec, StratagemTrajectorySpec> updater) {
        updateSelected(entry -> new StratagemFireEntry(
                entry.projectileStack(), entry.startTicks(), entry.shots(), entry.shotIntervalTicks(), entry.repeat(), entry.repeatIntervalTicks(),
                entry.targeting(), updater.apply(entry.trajectory()), entry.launch()));
    }

    private void updateLaunch(java.util.function.Function<StratagemLaunchSpec, StratagemLaunchSpec> updater) {
        updateSelected(entry -> new StratagemFireEntry(
                entry.projectileStack(), entry.startTicks(), entry.shots(), entry.shotIntervalTicks(), entry.repeat(), entry.repeatIntervalTicks(),
                entry.targeting(), entry.trajectory(), updater.apply(entry.launch())));
    }

    private void updateProjectile(java.util.function.Function<StratagemProjectileStackSpec, StratagemProjectileStackSpec> updater) {
        updateSelected(entry -> new StratagemFireEntry(
                updater.apply(entry.projectileStack()), entry.startTicks(), entry.shots(), entry.shotIntervalTicks(), entry.repeat(), entry.repeatIntervalTicks(),
                entry.targeting(), entry.trajectory(), entry.launch()));
    }

    private void loadBoxesFromVolley(StratagemFireEntry volley) {
        if (fuzeTimerBox == null) {
            return;
        }
        suppressBoxEvents = true;
        StratagemProjectileStackSpec spec = volley.projectileStack();
        fuzeId = spec.fuze().map(StratagemProjectileStackSpec.FuzeSpec::id).orElse(null);
        tracerId = spec.tracer().map(StratagemProjectileStackSpec.TracerSpec::id).orElse(null);
        fluidId = spec.fluid().map(StratagemProjectileStackSpec.FluidSpec::id).orElse(null);
        fuzeTimerBox.setValue(spec.fuze().flatMap(StratagemProjectileStackSpec.FuzeSpec::timerTicks).map(String::valueOf).orElse(""));
        fuzeDistanceBox.setValue(spec.fuze().flatMap(StratagemProjectileStackSpec.FuzeSpec::detonationDistance).map(String::valueOf).orElse(""));
        fluidAmountBox.setValue(spec.fluid().map(fluid -> Integer.toString(fluid.amount())).orElse(""));
        suppressBoxEvents = false;
    }

    private void flushSelectedBoxes() {
        if (fuzeTimerBox == null || volleys.isEmpty()) {
            return;
        }
        Optional<StratagemProjectileStackSpec.FuzeSpec> fuze = fuzeId == null
                ? Optional.empty()
                : Optional.of(new StratagemProjectileStackSpec.FuzeSpec(fuzeId, parseOptionalInt(fuzeTimerBox.getValue()), parseOptionalInt(fuzeDistanceBox.getValue())));
        Optional<StratagemProjectileStackSpec.TracerSpec> tracer = tracerId == null
                ? Optional.empty()
                : Optional.of(new StratagemProjectileStackSpec.TracerSpec(tracerId));
        Optional<Integer> fluidAmount = parseOptionalInt(fluidAmountBox.getValue());
        Optional<StratagemProjectileStackSpec.FluidSpec> fluid = fluidId == null || fluidAmount.isEmpty()
                ? Optional.empty()
                : Optional.of(new StratagemProjectileStackSpec.FluidSpec(fluidId, fluidAmount.get()));

        StratagemFireEntry entry = selectedVolley();
        StratagemProjectileStackSpec updated = new StratagemProjectileStackSpec(
                entry.projectileStack().id(), entry.projectileStack().count(), fuze, tracer, fluid);
        volleys.set(selectedVolley, new StratagemFireEntry(
                updated, entry.startTicks(), entry.shots(), entry.shotIntervalTicks(), entry.repeat(), entry.repeatIntervalTicks(),
                entry.targeting(), entry.trajectory(), entry.launch()));
    }

    // ---------------------------------------------------------------- 字段步进

    private void stepCooldown(int delta) {
        cooldownTicks = Mth.clamp(cooldownTicks + delta, 0L, 72000L);
        dirty = true;
    }

    private void stepCountdown(int delta) {
        countdownTicks = Mth.clamp(countdownTicks + delta, 0, 72000);
        dirty = true;
    }

    // ---------------------------------------------------------------- 下拉选择器

    private void openDropdown(DropdownTarget target) {
        dropdownTarget = target;
        dropdownAll.clear();
        switch (target) {
            case PROJECTILE -> {
                for (ResourceLocation itemId : CbcProjectileCatalog.projectileItemIds()) {
                    dropdownAll.add(new DropdownEntry(itemIcon(itemId), itemId.toString(), itemId));
                }
            }
            case FUZE -> {
                dropdownAll.add(DropdownEntry.none());
                for (ResourceLocation itemId : CbcProjectileCatalog.fuzeItemIds()) {
                    dropdownAll.add(new DropdownEntry(itemIcon(itemId), itemId.toString(), itemId));
                }
            }
            case TRACER -> {
                dropdownAll.add(DropdownEntry.none());
                BuiltInRegistries.ITEM.keySet().stream()
                        .sorted(ResourceLocation::compareNamespaced)
                        .forEach(itemId -> dropdownAll.add(new DropdownEntry(itemIcon(itemId), itemId.toString(), itemId)));
            }
            case FLUID -> {
                dropdownAll.add(DropdownEntry.none());
                BuiltInRegistries.FLUID.keySet().stream()
                        .sorted(ResourceLocation::compareNamespaced)
                        .forEach(fluidId -> dropdownAll.add(new DropdownEntry(Optional.empty(), fluidId.toString(), fluidId)));
            }
        }
        dropdownOpen = true;
        Rect bounds = dropdownBounds();
        dropdownFilterBox.setX(bounds.x() + 8);
        dropdownFilterBox.setY(bounds.y() + 8);
        dropdownFilterBox.visible = true;
        dropdownFilterBox.setValue("");
        dropdownFilterBox.setFocused(true);
        refilterDropdown();
    }

    private void closeDropdown() {
        dropdownOpen = false;
        dropdownFilterBox.visible = false;
        dropdownFilterBox.setFocused(false);
    }

    private void refilterDropdown() {
        String filter = dropdownFilterBox == null ? "" : dropdownFilterBox.getValue().trim().toLowerCase(Locale.ROOT);
        dropdownEntries.clear();
        for (DropdownEntry entry : dropdownAll) {
            if (filter.isEmpty() || entry.label().toLowerCase(Locale.ROOT).contains(filter)) {
                dropdownEntries.add(entry);
            }
        }
        dropdownScroll = 0;
    }

    private Rect dropdownBounds() {
        int width = 240;
        int height = Math.min(200, this.height - 50);
        return new Rect((this.width - width) / 2, (this.height - height) / 2, width, height);
    }

    private void handleDropdownClick(double mouseX, double mouseY) {
        Rect bounds = dropdownBounds();
        if (!bounds.contains(mouseX, mouseY)) {
            closeDropdown();
            return;
        }
        int rowHeight = 18;
        int listTop = bounds.y() + 26;
        int listBottom = bounds.y() + bounds.height() - 8;
        if (mouseY >= listTop && mouseY < listBottom) {
            int index = ((int)mouseY - listTop + dropdownScroll) / rowHeight;
            if (index >= 0 && index < dropdownEntries.size()) {
                selectDropdownEntry(dropdownEntries.get(index));
            }
        }
    }

    private void selectDropdownEntry(DropdownEntry entry) {
        switch (dropdownTarget) {
            case PROJECTILE -> updateProjectile(spec -> new StratagemProjectileStackSpec(entry.value(), spec.count(), spec.fuze(), spec.tracer(), spec.fluid()));
            case FUZE -> {
                fuzeId = entry.value();
                flushSelectedBoxes();
                dirty = true;
            }
            case TRACER -> {
                tracerId = entry.value();
                flushSelectedBoxes();
                dirty = true;
            }
            case FLUID -> {
                fluidId = entry.value();
                flushSelectedBoxes();
                dirty = true;
            }
        }
        closeDropdown();
    }

    private void renderDropdown(GuiGraphics graphics, ScreenTheme theme, int mouseX, int mouseY, float partialTick) {
        Rect bounds = dropdownBounds();
        graphics.fill(0, 0, this.width, this.height, 0xC0000000);
        graphics.fill(bounds.x(), bounds.y(), bounds.x() + bounds.width(), bounds.y() + bounds.height(), theme.panel());

        int rowHeight = 18;
        int listTop = bounds.y() + 26;
        int listBottom = bounds.y() + bounds.height() - 8;
        dropdownScroll = Mth.clamp(dropdownScroll, 0, Math.max(0, dropdownEntries.size() * rowHeight - (listBottom - listTop)));

        graphics.enableScissor(bounds.x(), listTop, bounds.x() + bounds.width(), listBottom);
        int rowY = listTop - dropdownScroll;
        for (DropdownEntry entry : dropdownEntries) {
            if (rowY + rowHeight >= listTop && rowY <= listBottom) {
                boolean hovered = mouseX >= bounds.x() && mouseX < bounds.x() + bounds.width() && mouseY >= rowY && mouseY < rowY + rowHeight;
                if (hovered) {
                    graphics.fill(bounds.x() + 4, rowY, bounds.x() + bounds.width() - 4, rowY + rowHeight, theme.hovered());
                }
                int textX = bounds.x() + 10;
                if (entry.icon().isPresent()) {
                    graphics.renderItem(entry.icon().get(), bounds.x() + 8, rowY + 1);
                    textX = bounds.x() + 28;
                }
                drawClipped(graphics, Component.literal(entry.label()), textX, rowY + 5, bounds.x() + bounds.width() - 8 - textX, entry.value() == null ? theme.disabled() : theme.text());
            }
            rowY += rowHeight;
        }
        graphics.disableScissor();

        if (dropdownEntries.isEmpty()) {
            graphics.drawCenteredString(this.font, Component.translatable("screen.cbc_stratagems.editor.dropdown_empty"), bounds.x() + bounds.width() / 2, (listTop + listBottom) / 2, theme.disabled());
        }
        dropdownFilterBox.render(graphics, mouseX, mouseY, partialTick);
    }

    private static Optional<ItemStack> itemIcon(ResourceLocation itemId) {
        return BuiltInRegistries.ITEM.getOptional(itemId)
                .filter(item -> item != Items.AIR)
                .map(ItemStack::new);
    }

    private void stepProjectileCount(int delta) {
        updateProjectile(spec -> new StratagemProjectileStackSpec(spec.id(), Mth.clamp(spec.count() + delta, 1, 64), spec.fuze(), spec.tracer(), spec.fluid()));
    }

    private void stepStart(int delta) {
        updateSelected(entry -> entry.withTiming(Mth.clamp(entry.startTicks() + delta, 0, MAX_START_TICKS), entry.shots(), entry.shotIntervalTicks(), entry.repeat(), entry.repeatIntervalTicks()));
    }

    private void stepShots(int delta) {
        updateSelected(entry -> entry.withTiming(entry.startTicks(), Mth.clamp(entry.shots() + delta, 1, 256), entry.shotIntervalTicks(), entry.repeat(), entry.repeatIntervalTicks()));
    }

    private void stepInterval(int delta) {
        updateSelected(entry -> entry.withTiming(entry.startTicks(), entry.shots(), Mth.clamp(entry.shotIntervalTicks() + delta, 0, 6000), entry.repeat(), entry.repeatIntervalTicks()));
    }

    private void stepRepeat(int delta) {
        updateSelected(entry -> entry.withTiming(entry.startTicks(), entry.shots(), entry.shotIntervalTicks(), Mth.clamp(entry.repeat() + delta, 1, 64), entry.repeatIntervalTicks()));
    }

    private void stepRepeatInterval(int delta) {
        updateSelected(entry -> entry.withTiming(entry.startTicks(), entry.shots(), entry.shotIntervalTicks(), entry.repeat(), Mth.clamp(entry.repeatIntervalTicks() + delta, 0, 6000)));
    }

    private void cycleTargeting(int direction) {
        StratagemTargetingType[] types = StratagemTargetingType.values();
        int next = Math.floorMod(selectedVolley().targeting().type().ordinal() + direction, types.length);
        StratagemTargetingType type = types[next];
        updateTargeting(spec -> new StratagemTargetingSpec(
                type,
                spec.mode(),
                type == StratagemTargetingType.RANDOM_AREA ? StratagemTargetDistribution.RANDOM_DISC : StratagemTargetDistribution.POINT,
                spec.radius() > 0.0D ? spec.radius() : 16.0D,
                spec.startOffsetX(),
                spec.startOffsetZ(),
                spec.endOffsetX(),
                spec.endOffsetZ(),
                spec.lockRadius(),
                spec.hostileOnly(), spec.relativeToThrower()
        ));
    }

    private void stepRadius(double delta) {
        updateTargeting(spec -> withRadius(spec, spec.radius() + delta));
    }

    private static StratagemTargetingSpec withRadius(StratagemTargetingSpec spec, double radius) {
        return new StratagemTargetingSpec(spec.type(), spec.mode(), spec.distribution(), Mth.clamp(radius, 0.0D, 512.0D),
                spec.startOffsetX(), spec.startOffsetZ(), spec.endOffsetX(), spec.endOffsetZ(), spec.lockRadius(), spec.hostileOnly(), spec.relativeToThrower());
    }

    private void stepLockRadius(double delta) {
        updateTargeting(spec -> withLockRadius(spec, spec.lockRadius() + delta));
    }

    private static StratagemTargetingSpec withLockRadius(StratagemTargetingSpec spec, double lockRadius) {
        return new StratagemTargetingSpec(spec.type(), spec.mode(), spec.distribution(), spec.radius(),
                spec.startOffsetX(), spec.startOffsetZ(), spec.endOffsetX(), spec.endOffsetZ(), Mth.clamp(lockRadius, 1.0D, 512.0D), spec.hostileOnly(), spec.relativeToThrower());
    }

    private void toggleHostile() {
        updateTargeting(spec -> new StratagemTargetingSpec(spec.type(), spec.mode(), spec.distribution(), spec.radius(),
                spec.startOffsetX(), spec.startOffsetZ(), spec.endOffsetX(), spec.endOffsetZ(), spec.lockRadius(), !spec.hostileOnly(), spec.relativeToThrower()));
    }

    private void toggleRelativeTargeting() {
        updateTargeting(spec -> new StratagemTargetingSpec(spec.type(), spec.mode(), spec.distribution(), spec.radius(),
                spec.startOffsetX(), spec.startOffsetZ(), spec.endOffsetX(), spec.endOffsetZ(), spec.lockRadius(), spec.hostileOnly(), !spec.relativeToThrower()));
    }

    private void toggleRelativeTrajectory() {
        updateTrajectory(spec -> new StratagemTrajectorySpec(spec.mode(), spec.maxObstructionBlocks(), spec.spawnBearingDegrees(), spec.spawnDistance(),
                spec.searchRadius(), spec.minElevationDegrees(), spec.bearingSteps(), spec.radiusSteps(), !spec.relativeToThrower()));
    }

    private void cycleTrajectory(int direction) {
        StratagemTrajectoryMode[] modes = StratagemTrajectoryMode.values();
        int next = Math.floorMod(selectedVolley().trajectory().mode().ordinal() + direction, modes.length);
        StratagemTrajectoryMode mode = modes[next];
        updateTrajectory(spec -> new StratagemTrajectorySpec(mode, spec.maxObstructionBlocks(), spec.spawnBearingDegrees(), spec.spawnDistance(),
                spec.searchRadius(), spec.minElevationDegrees(), spec.bearingSteps(), spec.radiusSteps(), spec.relativeToThrower()));
    }

    private void stepBearing(double delta) {
        updateTrajectory(spec -> new StratagemTrajectorySpec(spec.mode(), spec.maxObstructionBlocks(), (spec.spawnBearingDegrees() + delta + 360.0D) % 360.0D, spec.spawnDistance(),
                spec.searchRadius(), spec.minElevationDegrees(), spec.bearingSteps(), spec.radiusSteps(), spec.relativeToThrower()));
    }

    private void stepDistance(double delta) {
        updateTrajectory(spec -> new StratagemTrajectorySpec(spec.mode(), spec.maxObstructionBlocks(), spec.spawnBearingDegrees(), Mth.clamp(spec.spawnDistance() + delta, 0.0D, 512.0D),
                spec.searchRadius(), spec.minElevationDegrees(), spec.bearingSteps(), spec.radiusSteps(), spec.relativeToThrower()));
    }

    private void stepSearchRadius(double delta) {
        updateTrajectory(spec -> new StratagemTrajectorySpec(spec.mode(), spec.maxObstructionBlocks(), spec.spawnBearingDegrees(), spec.spawnDistance(),
                Mth.clamp(spec.searchRadius() + delta, 0.0D, 512.0D), spec.minElevationDegrees(), spec.bearingSteps(), spec.radiusSteps(), spec.relativeToThrower()));
    }

    private void stepMinElevation(double delta) {
        updateTrajectory(spec -> new StratagemTrajectorySpec(spec.mode(), spec.maxObstructionBlocks(), spec.spawnBearingDegrees(), spec.spawnDistance(),
                spec.searchRadius(), Mth.clamp(spec.minElevationDegrees() + delta, 1.0D, 89.0D), spec.bearingSteps(), spec.radiusSteps(), spec.relativeToThrower()));
    }

    private void stepObstruction(int delta) {
        updateTrajectory(spec -> new StratagemTrajectorySpec(spec.mode(), Mth.clamp(spec.maxObstructionBlocks() + delta, 0, 512), spec.spawnBearingDegrees(), spec.spawnDistance(),
                spec.searchRadius(), spec.minElevationDegrees(), spec.bearingSteps(), spec.radiusSteps(), spec.relativeToThrower()));
    }

    private void stepSpawnHeight(int delta) {
        updateLaunch(spec -> new StratagemLaunchSpec(Mth.clamp(spec.spawnHeight() + delta, 1, 512), spec.spawnScatter(), spec.power(), spec.spread()));
    }

    private void stepPower(float delta) {
        updateLaunch(spec -> new StratagemLaunchSpec(spec.spawnHeight(), spec.spawnScatter(), Mth.clamp(spec.power() + delta, 0.5F, 128.0F), spec.spread()));
    }

    private void stepSpread(float delta) {
        updateLaunch(spec -> new StratagemLaunchSpec(spec.spawnHeight(), spec.spawnScatter(), spec.power(), Mth.clamp(spec.spread() + delta, 0.0F, 32.0F)));
    }

    private void stepSpawnScatter(double delta) {
        updateLaunch(spec -> new StratagemLaunchSpec(spec.spawnHeight(), Mth.clamp(spec.spawnScatter() + delta, 0.0D, 512.0D), spec.power(), spec.spread()));
    }

    // ---------------------------------------------------------------- 工具

    private Layout layout() {
        int top = 30;
        int bottom = this.height - MARGIN - BOTTOM_BAR;
        int leftX = MARGIN;
        int rightX = this.width - MARGIN - RIGHT_WIDTH;
        int centerX = leftX + LEFT_WIDTH + 8;
        int centerWidth = Math.max(160, rightX - centerX - 8);
        return new Layout(top, bottom, leftX, LEFT_WIDTH, centerX, centerWidth, rightX);
    }

    private Rect timelineBounds(Layout layout) {
        return new Rect(layout.centerX() + 8, layout.top() + 20, layout.centerWidth() - 16, TIMELINE_HEIGHT);
    }

    private Rect planeBounds(Layout layout) {
        int x = layout.centerX() + 8;
        int y = layout.top() + 20 + TIMELINE_HEIGHT + 22;
        int width = layout.centerWidth() - 16;
        int size = Math.min(width, Math.max(80, layout.bottom() - COMPONENT_STRIP_HEIGHT - 8 - y));
        return new Rect(x + (width - size) / 2, y, size, size);
    }

    private int timelineDuration() {
        return Math.max(20, StratagemFireSchedule.totalDurationTicks(new StratagemFirePlan(volleys)) + 20);
    }

    private int planeX(Rect plane, double offsetX) {
        return plane.x() + plane.width() / 2 + (int)Math.round(offsetX / PLANE_RANGE * (plane.width() / 2.0D - 8.0D));
    }

    private int planeY(Rect plane, double offsetZ) {
        return plane.y() + plane.height() / 2 + (int)Math.round(offsetZ / PLANE_RANGE * (plane.height() / 2.0D - 8.0D));
    }

    private boolean commandConflicts() {
        ResourceLocation selfId = resolveEditorId();
        return commandConflictId(selfId != null ? selfId : id, command) != null;
    }

    private ResourceLocation commandConflictId(ResourceLocation selfId, List<StratagemCommand> candidate) {
        if (candidate.isEmpty()) {
            return null;
        }
        for (StratagemDefinitionSummary other : StratagemClientState.definitions()) {
            if (other.id().equals(selfId)) {
                continue;
            }
            if (isPrefix(candidate, other.command()) || isPrefix(other.command(), candidate)) {
                return other.id();
            }
        }
        return null;
    }

    private static boolean isPrefix(List<StratagemCommand> possiblePrefix, List<StratagemCommand> fullCommand) {
        if (possiblePrefix.size() > fullCommand.size()) {
            return false;
        }
        for (int i = 0; i < possiblePrefix.size(); i++) {
            if (possiblePrefix.get(i) != fullCommand.get(i)) {
                return false;
            }
        }
        return true;
    }

    private String commandText() {
        if (command.isEmpty()) {
            return "-";
        }
        StringBuilder builder = new StringBuilder();
        for (StratagemCommand direction : command) {
            builder.append(switch (direction) {
                case UP -> "↑";
                case DOWN -> "↓";
                case LEFT -> "←";
                case RIGHT -> "→";
            });
        }
        return builder.toString();
    }

    private String enabledText(boolean value) {
        return Component.translatable(value ? "screen.cbc_stratagems.editor.yes" : "screen.cbc_stratagems.editor.no").getString();
    }

    private String targetingName(StratagemTargetingType type) {
        return Component.translatable("screen.cbc_stratagems.editor.targeting." + type.getSerializedName()).getString();
    }

    private String trajectoryName(StratagemTrajectoryMode mode) {
        return Component.translatable("screen.cbc_stratagems.editor.trajectory." + mode.getSerializedName()).getString();
    }

    private String shortId(ResourceLocation id) {
        String text = id.toString();
        return text.length() <= 16 ? text : "…" + text.substring(text.length() - 15);
    }

    private String formatTicks(long ticks) {
        return ticks + "t / " + formatDecimal(ticks / 20.0D) + "s";
    }

    private String formatDecimal(double value) {
        if (Math.abs(value - Math.rint(value)) < 0.01D) {
            return Integer.toString((int)Math.rint(value));
        }
        return String.format(Locale.ROOT, "%.1f", value);
    }

    private static Optional<Integer> parseOptionalInt(String text) {
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(Integer.parseInt(text.trim()));
        } catch (NumberFormatException exception) {
            return Optional.empty();
        }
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

    private static StratagemDefinitionSummary defaultDefinition() {
        return new StratagemDefinitionSummary(
                CBCStratagems.id("custom/new_stratagem"),
                Component.translatable("stratagem.cbc_stratagems.custom"),
                CBCStratagems.id("textures/icon/orbital_precision_strike.png"),
                List.of(StratagemCommand.UP, StratagemCommand.DOWN, StratagemCommand.LEFT, StratagemCommand.RIGHT),
                1200L,
                100,
                new StratagemFirePlan(List.of(defaultVolley()))
        );
    }

    private static StratagemFireEntry defaultVolley() {
        StratagemProjectileStackSpec projectile = new StratagemProjectileStackSpec(
                DEFAULT_PROJECTILE,
                1,
                Optional.of(new StratagemProjectileStackSpec.FuzeSpec(DEFAULT_FUZE, Optional.empty(), Optional.empty())),
                Optional.empty(),
                Optional.empty()
        );
        return new StratagemFireEntry(
                projectile,
                0,
                1,
                0,
                1,
                0,
                StratagemTargetingSpec.DEFAULT,
                StratagemTrajectorySpec.DEFAULT,
                StratagemLaunchSpec.DEFAULT
        );
    }

    // ---------------------------------------------------------------- 内部类型

    private enum DropdownTarget {
        PROJECTILE,
        FUZE,
        TRACER,
        FLUID
    }

    private record DropdownEntry(Optional<ItemStack> icon, String label, ResourceLocation value) {
        private static DropdownEntry none() {
            return new DropdownEntry(Optional.empty(), Component.translatable("screen.cbc_stratagems.editor.select_none").getString(), null);
        }
    }

    private record Layout(int top, int bottom, int leftX, int leftWidth, int centerX, int centerWidth, int rightX) {
    }

    private record Rect(int x, int y, int width, int height) {
        private boolean contains(double mouseX, double mouseY) {
            return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
        }

        private int tickAt(double mouseX, int duration) {
            return Mth.clamp((int)Math.round((mouseX - x - 6.0D) / Math.max(1.0D, width - 12.0D) * duration), 0, duration);
        }
    }

    /**
     * 数据驱动的参数行：几何只依赖构造时的 x/y/width 与当前字体，渲染与命中测试共用同一套计算。
     */
    private record Row(int x, int y, int width, Component label, String value, Runnable minus, Runnable plus, int kind) {
        private static final int STEPPER = 0;
        private static final int HEADER = 1;
        private static final int HINT = 2;
        private static final int SELECT = 3;
        private static final int BUTTON_WIDTH = 12;
        private static final int SELECT_WIDTH = 88;

        private static Row header(int x, int y, int width, Component title) {
            return new Row(x, y, width, title, null, null, null, HEADER);
        }

        private static Row stepper(int x, int y, int width, Component label, String value, Runnable minus, Runnable plus) {
            return new Row(x, y, width, label, value, minus, plus, STEPPER);
        }

        private static Row hint(int x, int y, int width, Component text) {
            return new Row(x, y, width, text, null, null, null, HINT);
        }

        private static Row select(int x, int y, int width, Component label, String value, Runnable onClick) {
            return new Row(x, y, width, label, value, onClick, null, SELECT);
        }

        private void render(GuiGraphics graphics, Font font, ScreenTheme theme, int mouseX, int mouseY) {
            if (kind == HEADER) {
                graphics.drawString(font, label, x, y + 4, theme.accent(), false);
                return;
            }
            if (kind == HINT) {
                graphics.drawString(font, label, x, y + 4, theme.muted(), false);
                return;
            }
            graphics.drawString(font, label, x, y + 4, theme.muted(), false);
            if (kind == SELECT) {
                int selectX = x + width - SELECT_WIDTH;
                boolean hovered = mouseX >= selectX && mouseX < x + width && mouseY >= y + 2 && mouseY < y + 14;
                graphics.fill(selectX, y + 2, x + width, y + 14, hovered ? theme.selected() : theme.panelLight());
                String clipped = font.plainSubstrByWidth(value, SELECT_WIDTH - 10);
                graphics.drawCenteredString(font, clipped, selectX + SELECT_WIDTH / 2, y + 4, theme.text());
                return;
            }
            int plusX = plusX(font);
            int minusX = minusX(font);
            boolean minusHovered = inRegion(mouseX, mouseY, minusX);
            boolean plusHovered = inRegion(mouseX, mouseY, plusX);
            graphics.fill(minusX, y + 2, minusX + BUTTON_WIDTH, y + 14, minusHovered ? theme.selected() : theme.panelLight());
            graphics.fill(plusX, y + 2, plusX + BUTTON_WIDTH, y + 14, plusHovered ? theme.selected() : theme.panelLight());
            graphics.drawCenteredString(font, "-", minusX + BUTTON_WIDTH / 2, y + 4, theme.text());
            graphics.drawCenteredString(font, "+", plusX + BUTTON_WIDTH / 2, y + 4, theme.text());
            graphics.drawCenteredString(font, value, minusX + BUTTON_WIDTH + (plusX - minusX - BUTTON_WIDTH) / 2, y + 4, theme.text());
        }

        private boolean click(double mouseX, double mouseY, Font font) {
            if (kind == SELECT) {
                if (mouseX >= x + width - SELECT_WIDTH && mouseX < x + width && mouseY >= y + 2 && mouseY < y + 14) {
                    minus.run();
                    return true;
                }
                return false;
            }
            if (kind != STEPPER || mouseY < y + 2 || mouseY >= y + 14) {
                return false;
            }
            if (inRegion(mouseX, mouseY, minusX(font))) {
                minus.run();
                return true;
            }
            if (inRegion(mouseX, mouseY, plusX(font))) {
                plus.run();
                return true;
            }
            return false;
        }

        private int plusX(Font font) {
            return x + width - BUTTON_WIDTH;
        }

        private int minusX(Font font) {
            return plusX(font) - 2 - font.width(value) - 6 - BUTTON_WIDTH;
        }

        private boolean inRegion(double mouseX, double mouseY, int regionX) {
            return mouseX >= regionX && mouseX < regionX + BUTTON_WIDTH && mouseY >= y + 2 && mouseY < y + 14;
        }
    }
}
