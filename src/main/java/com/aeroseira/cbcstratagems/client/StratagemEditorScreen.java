package com.aeroseira.cbcstratagems.client;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.client.ui.StratagemScreen;
import com.aeroseira.cbcstratagems.client.ui.StratagemUiTheme.ScreenTheme;
import com.aeroseira.cbcstratagems.compat.cbc.CbcProjectileCatalog;
import com.aeroseira.cbcstratagems.network.ClientboundStratagemSaveResultPacket;
import com.aeroseira.cbcstratagems.network.ServerboundSaveCustomStratagemPacket;
import com.aeroseira.cbcstratagems.stratagem.StratagemCommand;
import com.aeroseira.cbcstratagems.stratagem.StratagemDefinition;
import com.aeroseira.cbcstratagems.stratagem.StratagemDefinitionSummary;
import com.aeroseira.cbcstratagems.stratagem.StratagemFireEntry;
import com.aeroseira.cbcstratagems.stratagem.StratagemFirePlan;
import com.aeroseira.cbcstratagems.stratagem.StratagemFireSchedule;
import com.aeroseira.cbcstratagems.stratagem.StratagemImpactEffect;
import com.aeroseira.cbcstratagems.stratagem.StratagemLaunchSpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemMotionMode;
import com.aeroseira.cbcstratagems.stratagem.StratagemOriginLock;
import com.aeroseira.cbcstratagems.stratagem.StratagemProjectileStackSpec.FluidSpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemProjectileStackSpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemTargetDistribution;
import com.aeroseira.cbcstratagems.stratagem.StratagemTargetingSpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemTargetingType;
import com.aeroseira.cbcstratagems.stratagem.StratagemTerminalEntry;
import com.aeroseira.cbcstratagems.stratagem.StratagemTrajectoryMode;
import com.aeroseira.cbcstratagems.stratagem.StratagemTrajectorySpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemTransfer;
import com.aeroseira.cbcstratagems.stratagem.StratagemValidator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * 战备编辑器：左列基础信息，中央时间轴 + 落点坐标系 + 炮弹组件，
 * 右列选中齐射的参数行，底部保存/齐射管理/返回与错误回显。
 * 编辑直接作用于统一时间线模型的齐射列表，不做摊平或类型覆盖。
 */
public final class StratagemEditorScreen extends StratagemScreen {
    private static final int LEFT_WIDTH = 176;
    private static final int RIGHT_WIDTH = 176;
    private static final int ROW_HEIGHT = 16;
    private static final int TIMELINE_HEIGHT = 64;
    private static final int COMPONENT_STRIP_HEIGHT = 68;
    private static final int BOTTOM_BAR = 26;
    private static final double MIN_PLANE_RANGE = 64.0D;
    private static final int MAX_COMMAND_LENGTH = 16;
    private static final int MAX_START_TICKS = 6000;
    private static final ResourceLocation FALLBACK_ICON = CBCStratagems.id("textures/item/stratagem_device.png");
    private static final ResourceLocation DEFAULT_PROJECTILE = ResourceLocation.fromNamespaceAndPath("createbigcannons", "he_shell");
    private static final ResourceLocation DEFAULT_FUZE = ResourceLocation.fromNamespaceAndPath("createbigcannons", "impact_fuze");

    private static final List<ResourceLocation> FIRE_SOUND_PRESETS = List.of(
            CBCStratagems.id("eagle_flyby"), CBCStratagems.id("orbital_fire"), CBCStratagems.id("railcannon_fire"),
            ResourceLocation.parse("createbigcannons:fire_big_cannon"), ResourceLocation.parse("createbigcannons:fire_autocannon"),
            ResourceLocation.parse("createbigcannons:fire_machine_gun"), ResourceLocation.parse("createbigcannons:fire_drop_mortar"));

    private final ResourceLocation id;
    private final boolean overwrite;
    private final Component originalName;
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
    private float layoutScale;
    private int rightScroll;
    private int maxRightScroll;
    private EditBox inlineBox;
    private EditorNumericField inlineField;
    private final EditorNumericField pathSpeedField = EditorNumericField.pathSpeed(
            () -> selectedVolley().targeting().pathSpeed(), speed -> updateTargeting(spec -> spec.withPathSpeed(speed)));
    private StratagemFireEntry previewVolley;
    private List<Vec3> pathPreview = List.of();
    private boolean editingRight;
    private double dragPlaneRange;
    private boolean draggingStartPoint;
    private boolean suppressBoxEvents;
    private boolean draggingTimeline;
    private boolean draggingPlane;
    private ResourceLocation fuzeId;
    private ResourceLocation tracerId;
    private ResourceLocation fluidId;
    private ResourceLocation potionId;
    private String bottleType;
    private boolean dropdownOpen;
    private DropdownTarget dropdownTarget;
    private final List<DropdownEntry> dropdownAll = new ArrayList<>();
    private final List<DropdownEntry> dropdownEntries = new ArrayList<>();
    private int dropdownScroll;
    private SimpleSoundInstance soundPreview;
    private int previewTicks;

    private EditBox nameBox;
    private EditBox iconBox;
    private Button iconSelector;
    private EditBox idBox;
    private EditBox fuzeTimerBox;
    private EditBox fuzeDistanceBox;
    private EditBox fluidAmountBox;
    private EditBox dropdownFilterBox;
    private Rect fuzeSelectorRect;
    private Rect tracerSelectorRect;
    private Rect fluidSelectorRect;
    private Rect potionSelectorRect;
    private Rect bottleSelectorRect;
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
        this.originalName = definition.name();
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

    public static StratagemEditorScreen fromImported(StratagemDefinition definition, String idText, boolean disabled) {
        var screen = new StratagemEditorScreen(definition.summary(), disabled, false);
        screen.idText = idText;
        screen.dirty = true;
        return screen;
    }

    public static StratagemEditorScreen edit(StratagemTerminalEntry entry) {
        return new StratagemEditorScreen(entry.definition(), entry.disabled(), true);
    }

    // ---------------------------------------------------------------- 初始化

    @Override
    protected void init() {
        finishInlineEdit(true);
        flushSelectedBoxes();
        if (dropdownOpen) closeDropdown();
        layoutScale = Math.min(1.0F, Math.min(width / 640.0F, height / 328.0F));
        clearWidgets();
        leftRows.clear();
        rightRows.clear();
        stripBoxes.clear();
        padButtons.clear();
        Layout layout = layout();

        nameBox = addBox(layout.leftX() + 8, layout.top() + 20, layout.leftWidth() - 16, 16, Math.max(64, nameText.length()));
        nameBox.setValue(nameText);
        nameBox.setResponder(value -> {
            if (!suppressBoxEvents) {
                nameText = value;
                dirty = true;
            }
        });

        iconBox = addBox(layout.leftX() + 8, layout.top() + 56, layout.leftWidth() - 80, 16, 32767);
        iconSelector = addRenderableWidget(Button.builder(Component.translatable("screen.cbc_stratagems.editor.browse_icons"),
                        button -> openDropdown(DropdownTarget.ICON))
                .bounds(layout.leftX() + layout.leftWidth() - 48, layout.top() + 56, 40, 16).build());
        iconBox.setValue(iconText);
        iconBox.setResponder(value -> {
            if (!suppressBoxEvents) {
                iconText = value;
                dirty = true;
            }
        });

        idBox = addBox(layout.leftX() + 8, layout.top() + 92, layout.leftWidth() - 16, 16, 32767);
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

        int stripWidth = (layout.centerWidth() - 24) / 3;
        int stripX = layout.centerX() + 8;
        fuzeTimerBox = addStripBox(stripX + stripWidth, 0, stripWidth - 4);
        fuzeTimerBox.setFilter(StratagemEditorScreen::isDigitsOnly);
        fuzeDistanceBox = addStripBox(stripX + stripWidth * 2, 0, stripWidth - 4);
        fuzeDistanceBox.setFilter(StratagemEditorScreen::isDigitsOnly);
        fluidAmountBox = addStripBox(stripX + stripWidth * 2, 0, stripWidth - 4);
        fluidAmountBox.setFilter(StratagemEditorScreen::isDigitsOnly);

        dropdownFilterBox = addWidget(new EditBox(font, 0, 0, 224, 14, Component.translatable("screen.cbc_stratagems.editor.dropdown_filter")));
        dropdownFilterBox.setHint(Component.translatable("screen.cbc_stratagems.editor.dropdown_filter"));
        dropdownFilterBox.setResponder(value -> refilterDropdown());
        dropdownFilterBox.visible = false;

        int barY = layout.bottom() + 8;
        saveButton = addBarButton(layout.leftX(), barY, "save", this::save);
        addVolleyButton = addBarButton(saveButton.getRight() + 6, barY, "add_volley", this::addVolley);
        removeVolleyButton = addBarButton(addVolleyButton.getRight() + 6, barY, "remove_volley", this::removeVolley);
        backButton = addBarButton(removeVolleyButton.getRight() + 6, barY, "back", this::requestExit);

        int confirmWidth = 220;
        int confirmX = (contentWidth() - confirmWidth) / 2;
        int confirmY = contentHeight() / 2 - 8;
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

    private int componentStripTop(Layout layout) {
        return layout.bottom() - COMPONENT_STRIP_HEIGHT - (CbcProjectileCatalog.isPotionFluid(fluidId) ? 24 : 0);
    }

    private void positionComponentStrip() {
        Layout layout = layout();
        int x = layout.centerX() + 8;
        int y = componentStripTop(layout) + 24;
        int col = (layout.centerWidth() - 24) / 3;
        fuzeSelectorRect = new Rect(x, y, col - 4, 14);
        fuzeTimerBox.setY(y);
        fuzeDistanceBox.setY(y);
        tracerSelectorRect = new Rect(x, y + 24, col - 4, 14);
        fluidSelectorRect = new Rect(x + col, y + 24, col - 4, 14);
        fluidAmountBox.setY(y + 24);
        potionSelectorRect = new Rect(x, y + 48, 2 * col - 4, 14);
        bottleSelectorRect = new Rect(x + 2 * col, y + 48, col - 4, 14);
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

    private Button addBarButton(int x, int y, String key, Runnable action) {
        Component label = Component.translatable("screen.cbc_stratagems.editor." + key);
        return addRenderableWidget(Button.builder(label, button -> action.run())
                .bounds(x, y, Math.max(68, font.width(label) + 10), 18).build());
    }

    private void addPadButton(int x, int y, String label, Runnable action) {
        padButtons.add(addRenderableWidget(Button.builder(Component.literal(label), pressed -> action.run())
                .bounds(x, y, 20, 16)
                .build()));
    }

    // ---------------------------------------------------------------- 事件

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        mouseX /= layoutScale;
        mouseY /= layoutScale;
        if (inlineBox != null) {
            if (inlineBox.isMouseOver(mouseX, mouseY) && (!editingRight || inRightViewport(mouseX, mouseY))) {
                inlineBox.mouseClicked(mouseX, mouseY, button);
                return true;
            }
            finishInlineEdit(true);
        }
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
            if (dropdownOpen) setFocused(dropdownFilterBox);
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

        if (CbcProjectileCatalog.isPotionFluid(fluidId)) {
            if (potionSelectorRect.contains(mouseX, mouseY)) {
                openDropdown(DropdownTarget.POTION);
                return true;
            }
            if (bottleSelectorRect.contains(mouseX, mouseY)) {
                int index = FluidSpec.BOTTLE_TYPES.indexOf(bottleType == null ? FluidSpec.DEFAULT_BOTTLE_TYPE : bottleType);
                bottleType = FluidSpec.BOTTLE_TYPES.get((index + 1) % FluidSpec.BOTTLE_TYPES.size());
                flushSelectedBoxes();
                dirty = true;
                return true;
            }
        }

        for (Row row : leftRows) {
            if (row.click(mouseX, mouseY, this, false)) {
                return true;
            }
        }
        for (Row row : rightRows) {
            if (inRightViewport(mouseX, mouseY) && row.click(mouseX, mouseY + rightScroll, this, true)) {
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
            dragPlaneRange = planeRange();
            var target = selectedVolley().targeting();
            double startDistance = Math.hypot(mouseX - planeX(plane, target.startOffsetX()), mouseY - planeY(plane, target.startOffsetZ()));
            double endDistance = Math.hypot(mouseX - planeX(plane, target.endOffsetX()), mouseY - planeY(plane, target.endOffsetZ()));
            draggingStartPoint = startDistance <= endDistance;
            draggingPlane = true;
            updatePlaneDrag(mouseX, mouseY, plane);
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        mouseX /= layoutScale;
        mouseY /= layoutScale;
        if (!confirmingExit && button == 0 && draggingTimeline) {
            updateTimelineDrag(mouseX, timelineBounds(layout()));
            return true;
        }
        if (!confirmingExit && button == 0 && draggingPlane) {
            updatePlaneDrag(mouseX, mouseY, planeBounds(layout()));
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX / layoutScale, dragY / layoutScale);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        mouseX /= layoutScale;
        mouseY /= layoutScale;
        if (button == 0) {
            draggingTimeline = false;
            draggingPlane = false;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        mouseX /= layoutScale;
        mouseY /= layoutScale;
        if (dropdownOpen) {
            Rect bounds = dropdownBounds();
            int rowHeight = 18;
            int listHeight = bounds.height() - 34;
            dropdownScroll = Mth.clamp(dropdownScroll - (int)(scrollY * rowHeight), 0, Math.max(0, dropdownEntries.size() * rowHeight - listHeight));
            return true;
        }
        if (!confirmingExit && inRightViewport(mouseX, mouseY)) {
            finishInlineEdit(true);
            rightScroll = Mth.clamp(rightScroll - (int)(scrollY * ROW_HEIGHT * 2), 0, maxRightScroll);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (inlineBox != null) {
            switch (keyCode) {
                case GLFW.GLFW_KEY_ESCAPE -> finishInlineEdit(false);
                case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER, GLFW.GLFW_KEY_TAB -> finishInlineEdit(true);
                default -> inlineBox.keyPressed(keyCode, scanCode, modifiers);
            }
            return true;
        }
        if (dropdownOpen) {
            if (keyCode == 256) {
                closeDropdown();
                return true;
            }
            dropdownFilterBox.keyPressed(keyCode, scanCode, modifiers);
            return true;
        }
        if (confirmingExit && keyCode == 256) {
            confirmingExit = false;
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private boolean inRightViewport(double x, double y) {
        Layout layout = layout();
        return x >= layout.rightX() && x < layout.rightX() + RIGHT_WIDTH
                && y >= layout.top() + 4 && y < layout.bottom() - 4;
    }

    private void beginInlineEdit(Row row, boolean right) {
        Rect bounds = row.valueBounds(font);
        inlineField = row.number();
        editingRight = right;
        inlineBox = addWidget(new EditBox(font, bounds.x(), bounds.y() - (right ? rightScroll : 0), bounds.width(), bounds.height(), row.label()));
        inlineBox.setMaxLength(400);
        inlineBox.setFilter(inlineField::accepts);
        inlineBox.setValue(inlineField.raw());
        if (inlineField.clear() != null) inlineBox.setHint(Component.translatable("screen.cbc_stratagems.editor.default"));
        if (inlineField == pathSpeedField) {
            StratagemFireEntry volley = selectedVolley();
            var previewField = EditorNumericField.pathSpeed(() -> volley.targeting().pathSpeed(),
                    speed -> updatePathPreview(volley, volley.targeting().withPathSpeed(speed)));
            inlineBox.setResponder(draft -> {
                previewVolley = null;
                previewField.commit(draft);
            });
        }
        setFocused(inlineBox);
        inlineBox.setHighlightPos(0);
    }

    private void finishInlineEdit(boolean commit) {
        if (inlineBox == null) return;
        if (inlineField == pathSpeedField) previewVolley = null;
        if (commit) inlineField.commit(inlineBox.getValue());
        setFocused(null);
        removeWidget(inlineBox);
        inlineBox = null;
        inlineField = null;
    }

    @Override
    public void onClose() {
        finishInlineEdit(true);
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
                : result.errors();
    }

    // ---------------------------------------------------------------- 渲染

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        mouseX = Mth.floor(mouseX / layoutScale);
        mouseY = Mth.floor(mouseY / layoutScale);
        graphics.pose().pushPose();
        graphics.pose().scale(layoutScale, layoutScale, 1.0F);
        updateWidgetVisibility();
        renderChrome(graphics, contentWidth(), contentHeight());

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
        graphics.pose().translate(0, 0, 250);
        if (inlineBox != null && !dropdownOpen && !confirmingExit) {
            if (editingRight) scissor(graphics, layout.rightX(), layout.top() + 4, layout.rightX() + RIGHT_WIDTH, layout.bottom() - 4);
            inlineBox.render(graphics, mouseX, mouseY, partialTick);
            if (editingRight) graphics.disableScissor();
        }

        if (!dropdownOpen && !confirmingExit && inlineBox == null && mouseY >= layout.top() + 4 && mouseY < layout.bottom() - 4) {
            for (Row row : rightRows) {
                if (mouseX >= row.x && mouseX < row.x + row.width && mouseY + rightScroll >= row.y
                        && mouseY + rightScroll < row.y + ROW_HEIGHT && row.label.getContents() instanceof
                        net.minecraft.network.chat.contents.TranslatableContents text && text.getKey().endsWith("_sound_offset_ticks")) {
                    graphics.renderTooltip(font, Component.translatable(text.getKey() + ".tooltip"), mouseX, mouseY);
                    break;
                }
            }
        }

        if (dropdownOpen) {
            renderDropdown(graphics, theme, mouseX, mouseY, partialTick);
        }

        if (confirmingExit) {
            renderConfirmOverlay(graphics, theme);
            discardButton.render(graphics, mouseX, mouseY, partialTick);
            continueButton.render(graphics, mouseX, mouseY, partialTick);
        }
        graphics.pose().popPose();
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
        graphics.blit(icon != null ? icon : FALLBACK_ICON, iconSelector.getX() - 20, layout.top() + 56, 16, 16, 0.0F, 0.0F, 32, 32, 32, 32);

        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.id"), x, layout.top() + 80, theme.accent(), false);
        graphics.drawString(this.font, Component.literal("cbc_stratagems:custom/"), x, layout.top() + 110, theme.disabled(), false);

        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.command"), x, layout.top() + 128, theme.accent(), false);
        graphics.drawString(this.font, StratagemCommand.arrows(command, ""), x, layout.top() + 140, command.isEmpty() ? theme.disabled() : theme.text(), false);
        if (!disabled && commandConflicts()) {
            graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.command_conflict"), x, layout.top() + 152, theme.danger(), false);
        }

        leftRows.clear();
        int rowY = layout.top() + 188;
        leftRows.add(Row.numeric(x, rowY, width, "cooldown", formatTicks(cooldownTicks),
                EditorNumericField.integer(0, 72000, 20, () -> cooldownTicks, this::setCooldown)));
        rowY += ROW_HEIGHT;
        leftRows.add(Row.numeric(x, rowY, width, "countdown", formatTicks(countdownTicks),
                EditorNumericField.integer(0, 72000, 20, () -> countdownTicks, this::setCountdown)));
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

        int stripTop = componentStripTop(layout);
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
        if (CbcProjectileCatalog.isPotionFluid(fluidId)) {
            graphics.drawString(font, Component.translatable("screen.cbc_stratagems.editor.field.potion"), potionSelectorRect.x(), labelY + 48, theme.muted(), false);
            graphics.drawString(font, Component.translatable("screen.cbc_stratagems.editor.field.bottle_type"), bottleSelectorRect.x(), labelY + 48, theme.muted(), false);
            renderSelector(graphics, potionSelectorRect, PotionLabels.name(potionId), theme, mouseX, mouseY, potionId == null);
            renderSelector(graphics, bottleSelectorRect, PotionLabels.bottle(bottleType), theme, mouseX, mouseY, false);
        }
    }

    private void renderSelector(GuiGraphics graphics, Rect rect, ResourceLocation value, ScreenTheme theme, int mouseX, int mouseY) {
        Component label = value == null ? Component.translatable("screen.cbc_stratagems.editor.select_none") : Component.literal(shortId(value));
        renderSelector(graphics, rect, label, theme, mouseX, mouseY, value == null);
    }

    private void renderSelector(GuiGraphics graphics, Rect rect, Component label, ScreenTheme theme, int mouseX, int mouseY, boolean empty) {
        boolean hovered = rect.contains(mouseX, mouseY);
        graphics.fill(rect.x(), rect.y(), rect.x() + rect.width(), rect.y() + rect.height(), hovered ? theme.selected() : theme.panelLight());
        drawClipped(graphics, label, rect.x() + 4, rect.y() + 3, rect.width() - 8, empty ? theme.disabled() : theme.text());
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
        Component durationText = Component.translatable("screen.cbc_stratagems.editor.duration", formatTicks(duration));
        graphics.drawString(this.font, durationText, timeline.x() + 6, timeline.y() + timeline.height() - 12, theme.muted(), false);
        int hintOffset = Math.max(14 + font.width(durationText), timeline.width() / 2);
        drawClipped(graphics, Component.translatable("screen.cbc_stratagems.editor.timeline_hint"), timeline.x() + hintOffset,
                timeline.y() + timeline.height() - 12, timeline.width() - hintOffset - 4, theme.muted());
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
                drawClipped(graphics, Component.translatable("screen.cbc_stratagems.editor.plane_none"), plane.x() + 6, plane.y() + plane.height() - 12, plane.width() - 12, theme.muted());
            }
            case RANDOM_AREA -> {
                drawCircle(graphics, centerX, centerY, plane, targeting.radius(), theme.accent());
                drawClipped(graphics, Component.translatable("screen.cbc_stratagems.editor.plane_hint"), plane.x() + 6, plane.y() + plane.height() - 12, plane.width() - 12, theme.muted());
            }
            case AUTO_LOCK -> {
                drawCircle(graphics, centerX, centerY, plane, targeting.lockRadius(), theme.accent());
                drawClipped(graphics, Component.translatable("screen.cbc_stratagems.editor.plane_hint"), plane.x() + 6, plane.y() + plane.height() - 12, plane.width() - 12, theme.muted());
            }
            case VECTOR_PATH -> {
                int startX = planeX(plane, targeting.startOffsetX());
                int startY = planeY(plane, targeting.startOffsetZ());
                int endX = planeX(plane, targeting.endOffsetX());
                int endY = planeY(plane, targeting.endOffsetZ());
                drawLine(graphics, startX, startY, endX, endY, theme.muted());
                graphics.fill(startX - 2, startY - 2, startX + 3, startY + 3, theme.accent());
                graphics.fill(endX - 2, endY - 2, endX + 3, endY + 3, theme.text());
                if (previewVolley != selectedVolley()) updatePathPreview(selectedVolley(), targeting);
                for (Vec3 offset : pathPreview) {
                    int x = planeX(plane, offset.x);
                    int y = planeY(plane, offset.z);
                    graphics.fill(x - 1, y - 1, x + 2, y + 2, theme.accent());
                }
                drawClipped(graphics, Component.translatable("screen.cbc_stratagems.editor.plane_hint"), plane.x() + 6, plane.y() + plane.height() - 12, plane.width() - 12, theme.muted());
            }
        }
        if (targeting.relativeToThrower()) {
            graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.editor.plane_forward"),
                    plane.x() + 6, plane.y() + 4, theme.accent(), true);
        }
    }

    private void updatePathPreview(StratagemFireEntry volley, StratagemTargetingSpec targeting) {
        previewVolley = volley;
        pathPreview = StratagemFireSchedule.schedule(new StratagemFirePlan(List.of(volley))).stream()
                .map(shot -> targeting.vectorPathOffset(shot.shotIndex(), shot.shotCount(), shot.elapsedVolleyTicks()))
                .distinct()
                .toList();
    }

    private void drawCircle(GuiGraphics graphics, int centerX, int centerY, Rect plane, double radius, int color) {
        double pixelRadius = radius / planeRange() * (plane.width() / 2.0D - 8.0D);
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
        int rowY = layout.top() + 8;

        rightRows.add(Row.header(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.section.projectile")));
        rowY += ROW_HEIGHT;
        rightRows.add(Row.select(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.field.id"), shortId(volley.projectileStack().id()),
                () -> openDropdown(DropdownTarget.PROJECTILE)));
        rowY += ROW_HEIGHT;
        rightRows.add(Row.numeric(x, rowY, width, "field.count",
                EditorNumericField.integer(1, maxCount(volley.projectileStack().id()), 1, () -> selectedVolley().projectileStack().count(), this::setProjectileCount)));
        rowY += ROW_HEIGHT;

        rightRows.add(Row.header(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.section.timing")));
        rowY += ROW_HEIGHT;
        rightRows.add(Row.numeric(x, rowY, width, "field.start", volley.startTicks() + "t",
                EditorNumericField.integer(0, MAX_START_TICKS, 10, () -> selectedVolley().startTicks(), this::setStart)));
        rowY += ROW_HEIGHT;
        rightRows.add(Row.numeric(x, rowY, width, "field.shots",
                EditorNumericField.integer(1, 256, 1, () -> selectedVolley().shots(), this::setShots)));
        rowY += ROW_HEIGHT;
        var interval = EditorNumericField.decimal(0, 6000, 0.25, () -> selectedVolley().shotIntervalTicks(), this::setInterval);
        rightRows.add(Row.numeric(x, rowY, width, "field.interval", interval.raw() + "t", interval));
        rowY += ROW_HEIGHT;
        rightRows.add(Row.numeric(x, rowY, width, "field.repeat",
                EditorNumericField.integer(1, 64, 1, () -> selectedVolley().repeat(), this::setRepeat)));
        rowY += ROW_HEIGHT;
        rightRows.add(Row.numeric(x, rowY, width, "field.repeat_interval", volley.repeatIntervalTicks() + "t",
                EditorNumericField.integer(0, 6000, 20, () -> selectedVolley().repeatIntervalTicks(), this::setRepeatInterval)));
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
                rightRows.add(Row.numeric(x, rowY, width, "field.radius",
                        EditorNumericField.decimal(0, 512, 2, () -> selectedVolley().targeting().radius(), this::setRadius)));
                rowY += ROW_HEIGHT;
            }
            case AUTO_LOCK -> {
                rightRows.add(Row.numeric(x, rowY, width, "field.lock_radius",
                        EditorNumericField.decimal(1, 512, 2, () -> selectedVolley().targeting().lockRadius(), this::setLockRadius)));
                rowY += ROW_HEIGHT;
                rightRows.add(Row.stepper(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.field.hostile_only"), enabledText(targeting.hostileOnly()),
                        this::toggleHostile, this::toggleHostile));
                rowY += ROW_HEIGHT;
            }
            case VECTOR_PATH -> {
                rightRows.add(Row.numeric(x, rowY, width, "field.start_x",
                        EditorNumericField.decimal(-512, 512, 1, () -> selectedVolley().targeting().startOffsetX(), this::setStartOffsetX)));
                rowY += ROW_HEIGHT;
                rightRows.add(Row.numeric(x, rowY, width, "field.start_z",
                        EditorNumericField.decimal(-512, 512, 1, () -> selectedVolley().targeting().startOffsetZ(), this::setStartOffsetZ)));
                rowY += ROW_HEIGHT;
                rightRows.add(Row.numeric(x, rowY, width, "field.end_x",
                        EditorNumericField.decimal(-512, 512, 1, () -> selectedVolley().targeting().endOffsetX(), this::setEndOffsetX)));
                rowY += ROW_HEIGHT;
                rightRows.add(Row.numeric(x, rowY, width, "field.end_z",
                        EditorNumericField.decimal(-512, 512, 1, () -> selectedVolley().targeting().endOffsetZ(), this::setEndOffsetZ)));
                rowY += ROW_HEIGHT;
                rightRows.add(Row.numeric(x, rowY, width, "field.path_speed",
                        EditorNumericField.formatPathSpeed(targeting.pathSpeed()).getString(), pathSpeedField));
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
            rightRows.add(Row.numeric(x, rowY, width, "field.bearing",
                    EditorNumericField.bearing(() -> selectedVolley().trajectory().spawnBearingDegrees(), this::setBearing)));
            rowY += ROW_HEIGHT;
            rightRows.add(Row.numeric(x, rowY, width, "field.distance",
                    EditorNumericField.decimal(0, 512, 4, () -> selectedVolley().trajectory().spawnDistance(), this::setDistance)));
            rowY += ROW_HEIGHT;
        } else {
            rightRows.add(Row.numeric(x, rowY, width, "field.search_radius",
                    EditorNumericField.decimal(0, 512, 4, () -> selectedVolley().trajectory().searchRadius(), this::setSearchRadius)));
            rowY += ROW_HEIGHT;
            rightRows.add(Row.numeric(x, rowY, width, "field.min_elevation",
                    EditorNumericField.decimal(1, 89, 5, () -> selectedVolley().trajectory().minElevationDegrees(), this::setMinElevation)));
            rowY += ROW_HEIGHT;
            rightRows.add(Row.numeric(x, rowY, width, "field.bearing_steps",
                    EditorNumericField.integer(1, 64, 1, () -> selectedVolley().trajectory().bearingSteps(), this::setBearingSteps)));
            rowY += ROW_HEIGHT;
            rightRows.add(Row.numeric(x, rowY, width, "field.radius_steps",
                    EditorNumericField.integer(1, 16, 1, () -> selectedVolley().trajectory().radiusSteps(), this::setRadiusSteps)));
            rowY += ROW_HEIGHT;
        }
        rightRows.add(Row.numeric(x, rowY, width, "field.max_obstruction",
                EditorNumericField.integer(0, 512, 1, () -> selectedVolley().trajectory().maxObstructionBlocks(), this::setObstruction)));
        rowY += ROW_HEIGHT;

        rightRows.add(Row.header(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.section.launch")));
        rowY += ROW_HEIGHT;
        StratagemLaunchSpec launch = volley.launch();
        rightRows.add(Row.numeric(x, rowY, width, "field.spawn_height",
                EditorNumericField.integer(1, 512, 8, () -> selectedVolley().launch().spawnHeight(), this::setSpawnHeight)));
        rowY += ROW_HEIGHT;
        rightRows.add(Row.numeric(x, rowY, width, "field.power",
                EditorNumericField.decimal(0.5, 128, 0.5, () -> selectedVolley().launch().power(), this::setPower)));
        rowY += ROW_HEIGHT;
        rightRows.add(Row.numeric(x, rowY, width, "field.spread",
                EditorNumericField.decimal(0, 32, 0.05, () -> selectedVolley().launch().spread(), this::setSpread)));
        rowY += ROW_HEIGHT;
        rightRows.add(Row.numeric(x, rowY, width, "field.spawn_scatter",
                EditorNumericField.decimal(0, 512, 1, () -> selectedVolley().launch().spawnScatter(), this::setSpawnScatter)));
        rowY += ROW_HEIGHT;

        rightRows.add(Row.stepper(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.field.motion_mode"),
                Component.translatable("screen.cbc_stratagems.editor.motion_mode." + launch.motionMode().getSerializedName()).getString(),
                this::toggleMotion, this::toggleMotion));
        rowY += ROW_HEIGHT;
        rightRows.add(Row.stepper(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.field.smoke_trail"),
                enabledText(launch.smokeTrail()), this::toggleSmoke, this::toggleSmoke));
        rowY += ROW_HEIGHT;
        rightRows.add(Row.stepper(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.field.no_ricochet"),
                enabledText(launch.noRicochet()), this::toggleRicochet, this::toggleRicochet));
        rowY += ROW_HEIGHT;
        rightRows.add(Row.stepper(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.field.impact_effect"),
                Component.translatable("screen.cbc_stratagems.editor.impact_effect." + launch.impactEffect().getSerializedName()).getString(),
                () -> cycleImpact(-1), () -> cycleImpact(1)));
        rowY += ROW_HEIGHT;

        rightRows.add(Row.numeric(x, rowY, width, "field.durability_mass", EditorNumericField.ballisticOverride(launch::durabilityMass,
                value -> updateLaunch(s -> s.withBallistics(value, s.penetration(), s.toughness())))));
        rowY += ROW_HEIGHT;
        rightRows.add(Row.numeric(x, rowY, width, "field.penetration", EditorNumericField.ballisticOverride(launch::penetration,
                value -> updateLaunch(s -> s.withBallistics(s.durabilityMass(), value, s.toughness())))));
        rowY += ROW_HEIGHT;
        rightRows.add(Row.numeric(x, rowY, width, "field.toughness", EditorNumericField.ballisticOverride(launch::toughness,
                value -> updateLaunch(s -> s.withBallistics(s.durabilityMass(), s.penetration(), value)))));
        rowY += ROW_HEIGHT;
        rightRows.add(Row.stepper(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.field.origin_lock"),
                Component.translatable("screen.cbc_stratagems.editor.origin_lock." + launch.originLock().getSerializedName()).getString(),
                () -> cycleOriginLock(-1), () -> cycleOriginLock(1)));
        rowY += ROW_HEIGHT;
        rightRows.add(Row.select(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.field.fire_sound"),
                launch.fireSound().map(StratagemEditorScreen::soundLabel).orElseGet(() -> Component.translatable("screen.cbc_stratagems.editor.select_none").getString()),
                () -> openDropdown(DropdownTarget.FIRE_SOUND)));
        rowY += ROW_HEIGHT;
        rightRows.add(Row.numeric(x, rowY, width, "field.fire_sound_offset_ticks",
                EditorNumericField.integer(StratagemLaunchSpec.MIN_SOUND_OFFSET, StratagemLaunchSpec.MAX_SOUND_OFFSET,
                        1, launch::fireSoundOffsetTicks, value -> updateLaunch(s -> s.withSoundOffsets(value, s.incomingSoundOffsetTicks())))));
        rowY += ROW_HEIGHT;
        rightRows.add(Row.select(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.field.incoming_sound"),
                launch.incomingSound().map(StratagemEditorScreen::soundLabel).orElseGet(() -> Component.translatable("screen.cbc_stratagems.editor.select_none").getString()),
                () -> openDropdown(DropdownTarget.INCOMING_SOUND)));
        rowY += ROW_HEIGHT;
        rightRows.add(Row.numeric(x, rowY, width, "field.incoming_sound_offset_ticks",
                EditorNumericField.optionalInteger(StratagemLaunchSpec.MIN_SOUND_OFFSET, StratagemLaunchSpec.MAX_SOUND_OFFSET,
                        launch.resolvedIncomingOffsetTicks(), launch::incomingSoundOffsetTicks, value -> updateLaunch(s -> s.withSoundOffsets(s.fireSoundOffsetTicks(), value)))));
        rowY += ROW_HEIGHT;
        rightRows.add(Row.select(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.field.impact_sound"),
                launch.impactSound().map(StratagemEditorScreen::soundLabel).orElseGet(() -> Component.translatable("screen.cbc_stratagems.editor.select_none").getString()),
                () -> openDropdown(DropdownTarget.IMPACT_SOUND)));
        rowY += ROW_HEIGHT;
        rightRows.add(Row.select(x, rowY, width, Component.translatable("screen.cbc_stratagems.editor.field.explosion_sound"),
                launch.explosionSound().map(StratagemEditorScreen::soundLabel).orElseGet(() -> Component.translatable("screen.cbc_stratagems.editor.select_none").getString()),
                () -> openDropdown(DropdownTarget.EXPLOSION_SOUND)));
        rowY += ROW_HEIGHT;

        int contentTop = layout.top() + 4;
        int contentBottom = layout.bottom() - 4;
        maxRightScroll = Math.max(0, rowY - contentBottom);
        rightScroll = Math.min(rightScroll, maxRightScroll);
        scissor(graphics, layout.rightX(), contentTop, layout.rightX() + RIGHT_WIDTH, contentBottom);
        graphics.pose().pushPose();
        graphics.pose().translate(0, -rightScroll, 0);
        for (Row row : rightRows) {
            row.render(graphics, this.font, theme, mouseX, mouseY + rightScroll);
        }
        graphics.pose().popPose();
        graphics.disableScissor();
    }

    private void renderBottomBar(GuiGraphics graphics, Layout layout, ScreenTheme theme) {
        int errorX = backButton.getRight() + 8;
        int y = layout.bottom() + 8;
        int maxWidth = contentWidth() - MARGIN - errorX;
        for (int i = 0; i < Math.min(2, saveErrors.size()); i++) {
            drawClipped(graphics, saveErrors.get(i), errorX, y + 2 + i * 10, maxWidth, theme.danger());
        }
    }

    private void renderConfirmOverlay(GuiGraphics graphics, ScreenTheme theme) {
        graphics.fill(0, 0, contentWidth(), contentHeight(), 0xC0000000);
        int panelWidth = 220;
        int panelX = (contentWidth() - panelWidth) / 2;
        int panelY = contentHeight() / 2 - 24;
        graphics.fill(panelX, panelY, panelX + panelWidth, panelY + 56, theme.panel());
        graphics.drawCenteredString(this.font, Component.translatable("screen.cbc_stratagems.editor.confirm_exit"), contentWidth() / 2, panelY + 8, theme.text());
    }

    // ---------------------------------------------------------------- 交互行为

    private void updateWidgetVisibility() {
        if (nameBox == null) {
            return;
        }
        boolean mainVisible = !confirmingExit;
        nameBox.visible = mainVisible;
        iconBox.visible = mainVisible;
        iconSelector.visible = mainVisible;
        idBox.visible = mainVisible;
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
        volleys.add(selected.withTiming(Math.min(MAX_START_TICKS, selected.startTicks() + 20), selected.shots(), selected.shotIntervalTicks(), selected.repeat(), selected.repeatIntervalTicks()));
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
        double offsetX = Mth.clamp((mouseX - (plane.x() + plane.width() / 2.0D)) / (plane.width() / 2.0D - 8.0D) * dragPlaneRange, -dragPlaneRange, dragPlaneRange);
        double offsetZ = Mth.clamp((mouseY - (plane.y() + plane.height() / 2.0D)) / (plane.height() / 2.0D - 8.0D) * dragPlaneRange, -dragPlaneRange, dragPlaneRange);
        StratagemTargetingSpec targeting = selectedVolley().targeting();
        switch (targeting.type()) {
            case RANDOM_AREA -> updateTargeting(spec -> withRadius(spec, Math.hypot(offsetX, offsetZ)));
            case AUTO_LOCK -> updateTargeting(spec -> withLockRadius(spec, Math.hypot(offsetX, offsetZ)));
            case VECTOR_PATH -> updateTargeting(spec -> draggingStartPoint
                    ? withOffsets(spec, offsetX, offsetZ, spec.endOffsetX(), spec.endOffsetZ())
                    : withOffsets(spec, spec.startOffsetX(), spec.startOffsetZ(), offsetX, offsetZ));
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
        errors.addAll(StratagemValidator.validateDefinitionMessages(summary.definition()));
        ResourceLocation conflict = commandConflictId(summary.id(), summary.command());
        if (!disabled && conflict != null) {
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
                nameText.equals(originalName.getString()) ? originalName : nameText.isBlank() ? Component.translatable("stratagem.cbc_stratagems.custom") : Component.literal(nameText),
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
        return StratagemTransfer.validPath(idText) ? CBCStratagems.id("custom/" + idText) : null;
    }

    private boolean idTaken(ResourceLocation candidate) {
        if (StratagemClientState.get(candidate).isPresent()) {
            return true;
        }
        return StratagemClientState.lastTerminalEntries()
                .map(entries -> entries.stream().anyMatch(entry -> entry.id().equals(candidate)))
                .orElse(false);
    }

    static boolean isValidPathChar(int character) {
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
        potionId = spec.fluid().flatMap(FluidSpec::potion).orElse(null);
        bottleType = spec.fluid().flatMap(FluidSpec::bottleType).orElse(null);
        positionComponentStrip();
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
                : Optional.of(new FluidSpec(fluidId, fluidAmount.get(), Optional.ofNullable(potionId), Optional.ofNullable(bottleType)));

        StratagemFireEntry entry = selectedVolley();
        StratagemProjectileStackSpec updated = new StratagemProjectileStackSpec(
                entry.projectileStack().id(), entry.projectileStack().count(), fuze, tracer, fluid);
        volleys.set(selectedVolley, new StratagemFireEntry(
                updated, entry.startTicks(), entry.shots(), entry.shotIntervalTicks(), entry.repeat(), entry.repeatIntervalTicks(),
                entry.targeting(), entry.trajectory(), entry.launch()));
    }

    // ---------------------------------------------------------------- 字段步进

    private void setCooldown(int value) {
        cooldownTicks = value;
        dirty = true;
    }

    private void setCountdown(int value) {
        countdownTicks = value;
        dirty = true;
    }

    // ---------------------------------------------------------------- 下拉选择器

    private void openDropdown(DropdownTarget target) {
        dropdownTarget = target;
        dropdownAll.clear();
        switch (target) {
            case ICON -> minecraft.getResourceManager().listResources("textures/icon", id -> id.getPath().endsWith(".png"))
                    .keySet().stream().sorted(ResourceLocation::compareNamespaced)
                    .forEach(id -> dropdownAll.add(new DropdownEntry(Optional.empty(), id.toString(), id)));
            case FIRE_SOUND, INCOMING_SOUND, IMPACT_SOUND, EXPLOSION_SOUND -> {
                dropdownAll.add(DropdownEntry.none());
                var presets = switch (target) {
                    case INCOMING_SOUND -> List.of("orbital_incoming", "orbital_airburst_incoming", "eagle_flyby", "eagle_engine").stream().map(CBCStratagems::id).toList();
                    case IMPACT_SOUND -> List.of("eagle_500kg_impact", "hellbomb_impact", "hellpod_impact", "eagle_smoke_impact", "eagle_gas_impact", "orbital_ems_impact").stream().map(CBCStratagems::id).toList();
                    case EXPLOSION_SOUND -> List.of("impact_120mm", "impact_heavy", "impact_super_heavy", "impact_cluster",
                            "impact_cluster_bomblet", "impact_airburst", "impact_railcannon", "impact_fission", "impact_fusion",
                            "impact_heavy_synth", "impact_super_heavy_silo", "impact_airburst_legacy", "impact_cluster_bomblet_legacy").stream().map(CBCStratagems::id).toList();
                    default -> FIRE_SOUND_PRESETS;
                };
                presets.forEach(id -> dropdownAll.add(DropdownEntry.sound(id)));
                BuiltInRegistries.SOUND_EVENT.keySet().stream().filter(id -> !presets.contains(id))
                        .sorted(ResourceLocation::compareNamespaced).forEach(id -> dropdownAll.add(DropdownEntry.sound(id)));
            }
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
                CbcProjectileCatalog.tracerItemIds().stream()
                        .forEach(itemId -> dropdownAll.add(new DropdownEntry(itemIcon(itemId), itemId.toString(), itemId)));
            }
            case FLUID -> {
                dropdownAll.add(DropdownEntry.none());
                CbcProjectileCatalog.fluidIds().stream()
                        .forEach(fluidId -> dropdownAll.add(new DropdownEntry(Optional.empty(), fluidId.toString(), fluidId)));
            }
            case POTION -> {
                dropdownAll.add(DropdownEntry.none());
                for (var id : CbcProjectileCatalog.potionIds()) {
                    dropdownAll.add(new DropdownEntry(Optional.empty(), PotionLabels.name(id).getString() + " (" + id + ")", id));
                }
            }
        }
        dropdownOpen = true;
        Rect bounds = dropdownBounds();
        dropdownFilterBox.setX(bounds.x() + 8);
        dropdownFilterBox.setY(bounds.y() + 8);
        dropdownFilterBox.visible = true;
        dropdownFilterBox.setMaxLength(target.isSound() ? 32767 : 48);
        dropdownFilterBox.setHint(Component.translatable(target.isSound()
                ? "screen.cbc_stratagems.editor.sound_filter" : "screen.cbc_stratagems.editor.dropdown_filter"));
        dropdownFilterBox.setValue("");
        setFocused(dropdownFilterBox);
        refilterDropdown();
    }

    private void closeDropdown() {
        dropdownOpen = false;
        dropdownFilterBox.visible = false;
        setFocused(null);
    }

    private void refilterDropdown() {
        String query = dropdownFilterBox.getValue().trim();
        String filter = query.toLowerCase(Locale.ROOT);
        dropdownEntries.clear();
        for (DropdownEntry entry : dropdownAll) {
            if (filter.isEmpty() || entry.label().toLowerCase(Locale.ROOT).contains(filter)) {
                dropdownEntries.add(entry);
            }
        }
        if (dropdownTarget != null && dropdownTarget.isSound() && !query.isEmpty()) {
            StratagemLaunchSpec.parseFireSoundId(query).result()
                    .filter(id -> dropdownEntries.stream().noneMatch(entry -> id.equals(entry.value())))
                    .ifPresent(id -> {
                        String label = Component.translatable("screen.cbc_stratagems.editor.use_sound_id", id.toString()).getString();
                        var custom = new DropdownEntry(Optional.empty(), label, id);
                        if (query.contains(":")) dropdownEntries.addFirst(custom);
                        else dropdownEntries.add(custom);
                    });
        }
        dropdownScroll = 0;
    }

    private Rect dropdownBounds() {
        int width = 240;
        int height = Math.min(200, contentHeight() - 50);
        return new Rect((contentWidth() - width) / 2, (contentHeight() - height) / 2, width, height);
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
            case FIRE_SOUND, INCOMING_SOUND, IMPACT_SOUND, EXPLOSION_SOUND -> {
                var value = Optional.ofNullable(entry.value());
                updateLaunch(s -> switch (dropdownTarget) {
                    case FIRE_SOUND -> s.withFireSound(value);
                    case INCOMING_SOUND -> s.withIncomingSound(value);
                    case IMPACT_SOUND -> s.withImpactSound(value);
                    case EXPLOSION_SOUND -> s.withExplosionSound(value);
                    default -> throw new IllegalStateException();
                });
                stopSoundPreview();
                if (entry.value() != null) {
                    var sound = BuiltInRegistries.SOUND_EVENT.getOptional(entry.value())
                            .orElseGet(() -> SoundEvent.createVariableRangeEvent(entry.value()));
                    soundPreview = SimpleSoundInstance.forUI(sound, 1.0F);
                    minecraft.getSoundManager().play(soundPreview);
                    // The longest built-in launch cue is the 2.2-second Eagle pass.
                    boolean builtInLaunch = CBCStratagems.MOD_ID.equals(entry.value().getNamespace())
                            && FIRE_SOUND_PRESETS.contains(entry.value());
                    previewTicks = builtInLaunch ? 45 : 20;
                }
            }
            case ICON -> iconBox.setValue(entry.value().toString());
            case PROJECTILE -> updateProjectile(spec -> new StratagemProjectileStackSpec(entry.value(), Mth.clamp(spec.count(), 1, maxCount(entry.value())), spec.fuze(), spec.tracer(), spec.fluid()));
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
                boolean wasPotion = CbcProjectileCatalog.isPotionFluid(fluidId);
                fluidId = entry.value();
                if (!CbcProjectileCatalog.isPotionFluid(fluidId)) {
                    potionId = null;
                    bottleType = null;
                } else if (!wasPotion) {
                    potionId = ResourceLocation.withDefaultNamespace("poison");
                    if (fluidAmountBox.getValue().isBlank()) {
                        fluidAmountBox.setValue(Integer.toString(Math.min(1000, CbcProjectileCatalog.fluidShellCapacity())));
                    }
                }
                positionComponentStrip();
                flushSelectedBoxes();
                dirty = true;
            }
            case POTION -> {
                potionId = entry.value();
                flushSelectedBoxes();
                dirty = true;
            }
        }
        closeDropdown();
    }

    @Override
    public void tick() {
        super.tick();
        if (soundPreview != null && --previewTicks == 0) stopSoundPreview();
    }

    @Override
    public void removed() {
        stopSoundPreview();
        super.removed();
    }

    private void stopSoundPreview() {
        if (soundPreview != null) {
            minecraft.getSoundManager().stop(soundPreview);
            soundPreview = null;
        }
    }

    private void renderDropdown(GuiGraphics graphics, ScreenTheme theme, int mouseX, int mouseY, float partialTick) {
        Rect bounds = dropdownBounds();
        graphics.fill(0, 0, contentWidth(), contentHeight(), 0xC0000000);
        graphics.fill(bounds.x(), bounds.y(), bounds.x() + bounds.width(), bounds.y() + bounds.height(), theme.panel());

        int rowHeight = 18;
        int listTop = bounds.y() + 26;
        int listBottom = bounds.y() + bounds.height() - 8;
        dropdownScroll = Mth.clamp(dropdownScroll, 0, Math.max(0, dropdownEntries.size() * rowHeight - (listBottom - listTop)));

        scissor(graphics, bounds.x(), listTop, bounds.x() + bounds.width(), listBottom);
        int rowY = listTop - dropdownScroll;
        for (DropdownEntry entry : dropdownEntries) {
            if (rowY + rowHeight >= listTop && rowY <= listBottom) {
                boolean hovered = mouseX >= bounds.x() && mouseX < bounds.x() + bounds.width() && mouseY >= rowY && mouseY < rowY + rowHeight;
                if (hovered) {
                    graphics.fill(bounds.x() + 4, rowY, bounds.x() + bounds.width() - 4, rowY + rowHeight, theme.hovered());
                }
                int textX = bounds.x() + 10;
                if (dropdownTarget == DropdownTarget.ICON) {
                    graphics.blit(entry.value(), bounds.x() + 8, rowY + 1, 0, 0, 16, 16, 16, 16);
                    textX = bounds.x() + 28;
                } else if (entry.icon().isPresent()) {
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

    private static int maxCount(ResourceLocation itemId) {
        return BuiltInRegistries.ITEM.getOptional(itemId).map(Item::getDefaultMaxStackSize).orElse(64);
    }

    private void setProjectileCount(int value) {
        updateProjectile(spec -> new StratagemProjectileStackSpec(spec.id(), value, spec.fuze(), spec.tracer(), spec.fluid()));
    }

    private void setStart(int value) {
        updateSelected(entry -> entry.withTiming(value, entry.shots(), entry.shotIntervalTicks(), entry.repeat(), entry.repeatIntervalTicks()));
    }

    private void setShots(int value) {
        updateSelected(entry -> entry.withTiming(entry.startTicks(), value, entry.shotIntervalTicks(), entry.repeat(), entry.repeatIntervalTicks()));
    }

    private void setInterval(double value) {
        updateSelected(entry -> entry.withTiming(entry.startTicks(), entry.shots(), value, entry.repeat(), entry.repeatIntervalTicks()));
    }

    private void setRepeat(int value) {
        updateSelected(entry -> entry.withTiming(entry.startTicks(), entry.shots(), entry.shotIntervalTicks(), value, entry.repeatIntervalTicks()));
    }

    private void setRepeatInterval(int value) {
        updateSelected(entry -> entry.withTiming(entry.startTicks(), entry.shots(), entry.shotIntervalTicks(), entry.repeat(), value));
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
                spec.hostileOnly(), spec.relativeToThrower(), spec.pathSpeed()
        ));
    }

    private void setRadius(double value) {
        updateTargeting(spec -> withRadius(spec, value));
    }

    private static StratagemTargetingSpec withRadius(StratagemTargetingSpec spec, double radius) {
        return new StratagemTargetingSpec(spec.type(), spec.mode(), spec.distribution(), Mth.clamp(radius, 0.0D, 512.0D),
                spec.startOffsetX(), spec.startOffsetZ(), spec.endOffsetX(), spec.endOffsetZ(), spec.lockRadius(), spec.hostileOnly(), spec.relativeToThrower(), spec.pathSpeed());
    }

    private void setLockRadius(double value) {
        updateTargeting(spec -> withLockRadius(spec, value));
    }

    private static StratagemTargetingSpec withLockRadius(StratagemTargetingSpec spec, double lockRadius) {
        return new StratagemTargetingSpec(spec.type(), spec.mode(), spec.distribution(), spec.radius(),
                spec.startOffsetX(), spec.startOffsetZ(), spec.endOffsetX(), spec.endOffsetZ(), Mth.clamp(lockRadius, 1.0D, 512.0D), spec.hostileOnly(), spec.relativeToThrower(), spec.pathSpeed());
    }

    private void setStartOffsetX(double value) {
        updateTargeting(spec -> withOffsets(spec, value, spec.startOffsetZ(), spec.endOffsetX(), spec.endOffsetZ()));
    }

    private void setStartOffsetZ(double value) {
        updateTargeting(spec -> withOffsets(spec, spec.startOffsetX(), value, spec.endOffsetX(), spec.endOffsetZ()));
    }

    private void setEndOffsetX(double value) {
        updateTargeting(spec -> withOffsets(spec, spec.startOffsetX(), spec.startOffsetZ(), value, spec.endOffsetZ()));
    }

    private void setEndOffsetZ(double value) {
        updateTargeting(spec -> withOffsets(spec, spec.startOffsetX(), spec.startOffsetZ(), spec.endOffsetX(), value));
    }

    private static StratagemTargetingSpec withOffsets(StratagemTargetingSpec spec, double startX, double startZ, double endX, double endZ) {
        return new StratagemTargetingSpec(spec.type(), spec.mode(), spec.distribution(), spec.radius(),
                startX, startZ, endX, endZ, spec.lockRadius(), spec.hostileOnly(), spec.relativeToThrower(), spec.pathSpeed());
    }

    private void toggleHostile() {
        updateTargeting(spec -> new StratagemTargetingSpec(spec.type(), spec.mode(), spec.distribution(), spec.radius(),
                spec.startOffsetX(), spec.startOffsetZ(), spec.endOffsetX(), spec.endOffsetZ(), spec.lockRadius(), !spec.hostileOnly(), spec.relativeToThrower(), spec.pathSpeed()));
    }

    private void toggleRelativeTargeting() {
        updateTargeting(spec -> new StratagemTargetingSpec(spec.type(), spec.mode(), spec.distribution(), spec.radius(),
                spec.startOffsetX(), spec.startOffsetZ(), spec.endOffsetX(), spec.endOffsetZ(), spec.lockRadius(), spec.hostileOnly(), !spec.relativeToThrower(), spec.pathSpeed()));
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

    private void setBearing(double value) {
        updateTrajectory(spec -> new StratagemTrajectorySpec(spec.mode(), spec.maxObstructionBlocks(), value, spec.spawnDistance(),
                spec.searchRadius(), spec.minElevationDegrees(), spec.bearingSteps(), spec.radiusSteps(), spec.relativeToThrower()));
    }

    private void setDistance(double value) {
        updateTrajectory(spec -> new StratagemTrajectorySpec(spec.mode(), spec.maxObstructionBlocks(), spec.spawnBearingDegrees(), value,
                spec.searchRadius(), spec.minElevationDegrees(), spec.bearingSteps(), spec.radiusSteps(), spec.relativeToThrower()));
    }

    private void setSearchRadius(double value) {
        updateTrajectory(spec -> new StratagemTrajectorySpec(spec.mode(), spec.maxObstructionBlocks(), spec.spawnBearingDegrees(), spec.spawnDistance(),
                value, spec.minElevationDegrees(), spec.bearingSteps(), spec.radiusSteps(), spec.relativeToThrower()));
    }

    private void setMinElevation(double value) {
        updateTrajectory(spec -> new StratagemTrajectorySpec(spec.mode(), spec.maxObstructionBlocks(), spec.spawnBearingDegrees(), spec.spawnDistance(),
                spec.searchRadius(), value, spec.bearingSteps(), spec.radiusSteps(), spec.relativeToThrower()));
    }

    private void setBearingSteps(int value) {
        updateTrajectory(spec -> new StratagemTrajectorySpec(spec.mode(), spec.maxObstructionBlocks(), spec.spawnBearingDegrees(), spec.spawnDistance(),
                spec.searchRadius(), spec.minElevationDegrees(), value, spec.radiusSteps(), spec.relativeToThrower()));
    }

    private void setRadiusSteps(int value) {
        updateTrajectory(spec -> new StratagemTrajectorySpec(spec.mode(), spec.maxObstructionBlocks(), spec.spawnBearingDegrees(), spec.spawnDistance(),
                spec.searchRadius(), spec.minElevationDegrees(), spec.bearingSteps(), value, spec.relativeToThrower()));
    }

    private void setObstruction(int value) {
        updateTrajectory(spec -> new StratagemTrajectorySpec(spec.mode(), value, spec.spawnBearingDegrees(), spec.spawnDistance(),
                spec.searchRadius(), spec.minElevationDegrees(), spec.bearingSteps(), spec.radiusSteps(), spec.relativeToThrower()));
    }

    private void toggleMotion() {
        updateLaunch(s -> s.withModifiers(s.motionMode() == StratagemMotionMode.BALLISTIC ? StratagemMotionMode.GLIDE : StratagemMotionMode.BALLISTIC,
                s.smokeTrail(), s.noRicochet(), s.impactEffect()));
    }

    private void toggleSmoke() {
        updateLaunch(s -> s.withModifiers(s.motionMode(), !s.smokeTrail(), s.noRicochet(), s.impactEffect()));
    }

    private void toggleRicochet() {
        updateLaunch(s -> s.withModifiers(s.motionMode(), s.smokeTrail(), !s.noRicochet(), s.impactEffect()));
    }

    private void cycleOriginLock(int direction) {
        var locks = StratagemOriginLock.values();
        updateLaunch(s -> s.withOriginLock(locks[Math.floorMod(s.originLock().ordinal() + direction, locks.length)]));
    }

    private void cycleImpact(int direction) {
        StratagemImpactEffect[] effects = StratagemImpactEffect.values();
        updateLaunch(s -> s.withModifiers(s.motionMode(), s.smokeTrail(), s.noRicochet(),
                effects[Math.floorMod(s.impactEffect().ordinal() + direction, effects.length)]));
    }

    private void setSpawnHeight(int value) {
        updateLaunch(spec -> spec.withLaunchParameters(value, spec.spawnScatter(), spec.power(), spec.spread()));
    }

    private void setPower(double value) {
        updateLaunch(spec -> spec.withLaunchParameters(spec.spawnHeight(), spec.spawnScatter(), (float) value, spec.spread()));
    }

    private void setSpread(double value) {
        updateLaunch(spec -> spec.withLaunchParameters(spec.spawnHeight(), spec.spawnScatter(), spec.power(), (float) value));
    }

    private void setSpawnScatter(double value) {
        updateLaunch(spec -> spec.withLaunchParameters(spec.spawnHeight(), value, spec.power(), spec.spread()));
    }

    // ---------------------------------------------------------------- 工具

    private int contentWidth() {
        return Math.round(width / layoutScale);
    }

    private int contentHeight() {
        return Math.round(height / layoutScale);
    }

    // In 1.21.1 GuiGraphics scissor coordinates are independent of its pose stack.
    private void scissor(GuiGraphics graphics, int x, int y, int right, int bottom) {
        graphics.enableScissor(Math.round(x * layoutScale), Math.round(y * layoutScale),
                Math.round(right * layoutScale), Math.round(bottom * layoutScale));
    }

    private Layout layout() {
        int top = 30;
        int bottom = contentHeight() - MARGIN - BOTTOM_BAR;
        int leftX = MARGIN;
        int rightX = contentWidth() - MARGIN - RIGHT_WIDTH;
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
        int size = Math.min(width, componentStripTop(layout) - 8 - y);
        return new Rect(x + (width - size) / 2, y, size, size);
    }

    private int timelineDuration() {
        return Math.max(20, StratagemFireSchedule.totalDurationTicks(new StratagemFirePlan(volleys)) + 20);
    }

    private double planeRange() {
        if (draggingPlane) return dragPlaneRange;
        var target = selectedVolley().targeting();
        double extent = switch (target.type()) {
            case VECTOR_PATH -> Math.max(Math.max(Math.abs(target.startOffsetX()), Math.abs(target.startOffsetZ())),
                    Math.max(Math.abs(target.endOffsetX()), Math.abs(target.endOffsetZ())));
            case RANDOM_AREA -> target.radius();
            case AUTO_LOCK -> target.lockRadius();
            case PRECISE -> 0;
        };
        return Math.max(MIN_PLANE_RANGE, extent);
    }

    private int planeX(Rect plane, double offsetX) {
        return plane.x() + plane.width() / 2 + (int)Math.round(offsetX / planeRange() * (plane.width() / 2.0D - 8.0D));
    }

    private int planeY(Rect plane, double offsetZ) {
        return plane.y() + plane.height() / 2 + (int)Math.round(offsetZ / planeRange() * (plane.height() / 2.0D - 8.0D));
    }

    private boolean commandConflicts() {
        ResourceLocation selfId = resolveEditorId();
        return commandConflictId(selfId != null ? selfId : id, command) != null;
    }

    static ResourceLocation commandConflictId(ResourceLocation selfId, List<StratagemCommand> candidate) {
        if (candidate.isEmpty()) {
            return null;
        }
        for (StratagemDefinitionSummary other : StratagemClientState.definitions()) {
            if (other.id().equals(selfId)) {
                continue;
            }
            if (StratagemValidator.commandsConflict(candidate, other.command())) {
                return other.id();
            }
        }
        return null;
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

    private static String soundLabel(ResourceLocation id) {
        String key = id.toLanguageKey("subtitles");
        return net.minecraft.client.resources.language.I18n.exists(key)
                ? Component.translatable(key).getString() : id.toString();
    }

    private String shortId(ResourceLocation id) {
        String text = id.toString();
        return text.length() <= 16 ? text : "…" + text.substring(text.length() - 15);
    }

    private String formatTicks(long ticks) {
        return ticks + "t / " + EditorNumericField.formatDecimal(ticks / 20.0D) + "s";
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
        ICON,
        PROJECTILE,
        FUZE,
        TRACER,
        FLUID,
        POTION,
        FIRE_SOUND, INCOMING_SOUND, IMPACT_SOUND, EXPLOSION_SOUND;

        boolean isSound() { return this == FIRE_SOUND || this == INCOMING_SOUND || this == IMPACT_SOUND || this == EXPLOSION_SOUND; }
    }

    private record DropdownEntry(Optional<ItemStack> icon, String label, ResourceLocation value) {
        private static DropdownEntry sound(ResourceLocation id) {
            String label = soundLabel(id);
            return new DropdownEntry(Optional.empty(), label.equals(id.toString()) ? label : label + " (" + id + ")", id);
        }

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
    private record Row(int x, int y, int width, Component label, String value, Runnable minus, Runnable plus, int kind, EditorNumericField number) {
        private static final int STEPPER = 0;
        private static final int HEADER = 1;
        private static final int HINT = 2;
        private static final int SELECT = 3;
        private static final int BUTTON_WIDTH = 12;
        private static final int SELECT_WIDTH = 88;

        private static Row numeric(int x, int y, int width, String key, EditorNumericField number) {
            Number value = number.read().get();
            String display = value == null ? Component.translatable("screen.cbc_stratagems.editor.default").getString()
                    : EditorNumericField.formatDecimal(value.doubleValue());
            return numeric(x, y, width, key, display, number);
        }

        private static Row numeric(int x, int y, int width, String key, String value, EditorNumericField number) {
            return new Row(x, y, width, Component.translatable("screen.cbc_stratagems.editor." + key), value,
                    () -> number.step(-1), () -> number.step(1), STEPPER, number);
        }

        private static Row header(int x, int y, int width, Component title) {
            return new Row(x, y, width, title, null, null, null, HEADER, null);
        }

        private static Row stepper(int x, int y, int width, Component label, String value, Runnable minus, Runnable plus) {
            return new Row(x, y, width, label, value, minus, plus, STEPPER, null);
        }

        private static Row hint(int x, int y, int width, Component text) {
            return new Row(x, y, width, text, null, null, null, HINT, null);
        }

        private static Row select(int x, int y, int width, Component label, String value, Runnable onClick) {
            return new Row(x, y, width, label, value, onClick, null, SELECT, null);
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
            int labelWidth = (kind == SELECT ? x + width - SELECT_WIDTH : minusX(font)) - x - 2;
            graphics.drawString(font, font.plainSubstrByWidth(label.getString(), Math.max(0, labelWidth)), x, y + 4, theme.muted(), false);
            if (kind == SELECT) {
                int selectX = x + width - SELECT_WIDTH;
                boolean hovered = mouseX >= selectX && mouseX < x + width && mouseY >= y + 2 && mouseY < y + 14;
                graphics.fill(selectX, y + 2, x + width, y + 14, hovered ? theme.selected() : theme.panelLight());
                String clipped = font.plainSubstrByWidth(value, SELECT_WIDTH - 10);
                graphics.drawCenteredString(font, clipped, selectX + SELECT_WIDTH / 2, y + 4, theme.text());
                return;
            }
            int plusX = plusX();
            int minusX = minusX(font);
            boolean minusHovered = inRegion(mouseX, mouseY, minusX);
            boolean plusHovered = inRegion(mouseX, mouseY, plusX);
            graphics.fill(minusX, y + 2, minusX + BUTTON_WIDTH, y + 14, minusHovered ? theme.selected() : theme.panelLight());
            graphics.fill(plusX, y + 2, plusX + BUTTON_WIDTH, y + 14, plusHovered ? theme.selected() : theme.panelLight());
            graphics.drawCenteredString(font, "-", minusX + BUTTON_WIDTH / 2, y + 4, theme.text());
            graphics.drawCenteredString(font, "+", plusX + BUTTON_WIDTH / 2, y + 4, theme.text());
            Rect bounds = valueBounds(font);
            if (number != null) {
                graphics.fill(bounds.x(), bounds.y(), bounds.x() + bounds.width(), bounds.y() + bounds.height(),
                        bounds.contains(mouseX, mouseY) ? theme.hovered() : theme.panelLight());
            }
            graphics.drawCenteredString(font, font.plainSubstrByWidth(value, bounds.width() - 2), bounds.x() + bounds.width() / 2, y + 4, theme.text());
        }

        private Rect valueBounds(Font font) {
            int left = minusX(font) + BUTTON_WIDTH + 1;
            return new Rect(left, y + 2, plusX() - left - 1, 12);
        }

        private boolean click(double mouseX, double mouseY, StratagemEditorScreen screen, boolean right) {
            Font font = screen.font;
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
            if (number != null && valueBounds(font).contains(mouseX, mouseY)) {
                screen.beginInlineEdit(this, right);
                return true;
            }
            if (inRegion(mouseX, mouseY, minusX(font))) {
                minus.run();
                return true;
            }
            if (inRegion(mouseX, mouseY, plusX())) {
                plus.run();
                return true;
            }
            return false;
        }

        private int plusX() {
            return x + width - BUTTON_WIDTH;
        }

        private int minusX(Font font) {
            int valueWidth = number == null ? Math.min(width - 2 * BUTTON_WIDTH - 18, font.width(value) + 6)
                    : Math.clamp(font.width(value) + 6, 40, 94);
            return plusX() - 2 - valueWidth - BUTTON_WIDTH;
        }

        private boolean inRegion(double mouseX, double mouseY, int regionX) {
            return mouseX >= regionX && mouseX < regionX + BUTTON_WIDTH && mouseY >= y + 2 && mouseY < y + 14;
        }
    }
}
