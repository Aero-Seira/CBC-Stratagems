package com.aeroseira.cbcstratagems.client;

import com.aeroseira.cbcstratagems.network.ServerboundStratagemTerminalActionPacket;
import com.aeroseira.cbcstratagems.stratagem.StratagemTerminalAction;
import com.aeroseira.cbcstratagems.stratagem.StratagemTerminalEntry;
import java.util.List;
import java.util.Optional;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;

public final class StratagemTerminalScreen extends Screen {
    private static final int BACKGROUND = 0xE80A0C0F;
    private static final int PANEL = 0xE016191F;
    private static final int PANEL_LIGHT = 0xE0212530;
    private static final int SELECTED = 0xFF303A49;
    private static final int HOVERED = 0xCC252B35;
    private static final int TEXT = 0xFFE8E8E8;
    private static final int MUTED = 0xFF9DA5B2;
    private static final int ACCENT = 0xFFFFD04D;
    private static final int DISABLED = 0xFF777D86;
    private static final int MARGIN = 18;
    private static final int NAV_WIDTH = 136;
    private static final int LIST_WIDTH = 230;
    private static final int ACTION_WIDTH = 88;
    private static final int ACTION_HEIGHT = 20;
    private static final int ACTION_GAP = 4;
    private static final int ROW_HEIGHT = 30;
    private static final int DETAILS_HEIGHT = 92;

    private final List<StratagemTerminalEntry> entries;
    private final boolean canCustomize;
    private ResourceLocation selectedId;
    private int listScroll;

    public StratagemTerminalScreen(List<StratagemTerminalEntry> entries, boolean canCustomize) {
        super(Component.translatable("screen.cbc_stratagems.terminal.title"));
        this.entries = List.copyOf(entries);
        this.canCustomize = canCustomize;
        if (!this.entries.isEmpty()) {
            this.selectedId = this.entries.getFirst().id();
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, this.width, this.height, BACKGROUND);
        graphics.drawString(this.font, this.title, MARGIN, 10, TEXT, false);
        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.terminal.close_hint"), this.width - 104, 10, MUTED, false);

        Layout layout = layout();
        int top = layout.top();
        int bottom = layout.bottom();
        int navX = layout.navX();
        int listX = layout.listX();
        int right = layout.right();

        graphics.fill(navX, top, navX + NAV_WIDTH, bottom, PANEL);
        graphics.fill(listX, top, listX + layout.listWidth(), layout.listBottom(), PANEL);
        if (layout.detailsHeight() > 0) {
            graphics.fill(listX, layout.detailsTop(), listX + layout.listWidth(), bottom, PANEL);
        }
        graphics.fill(layout.actionX() - 6, top, right, bottom, PANEL);

        renderNavigation(graphics, navX, top, NAV_WIDTH);
        renderList(graphics, listX, top, layout.listWidth(), layout.listHeight(), mouseX, mouseY);
        if (layout.detailsHeight() > 0) {
            renderDetails(graphics, selectedEntry(), listX, layout.detailsTop(), layout.listWidth(), layout.detailsHeight(), layout.listWidth() - 24);
        }
        renderActions(graphics, layout, mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        Layout layout = layout();
        int top = layout.top();
        int listX = layout.listX();
        int contentTop = top + 24;
        if (button == 0 && mouseX >= listX && mouseX < listX + layout.listWidth() && mouseY >= contentTop && mouseY < layout.listBottom()) {
            int index = ((int)mouseY - contentTop + listScroll) / ROW_HEIGHT;
            if (index >= 0 && index < entries.size()) {
                selectedId = entries.get(index).id();
                return true;
            }
        }

        if (button == 0) {
            StratagemTerminalAction action = actionAt(layout, mouseX, mouseY);
            if (action != null && actionEnabled(action)) {
                handleAction(action);
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        Layout layout = layout();
        int top = layout.top();
        int listX = layout.listX();
        if (mouseX >= listX && mouseX < listX + layout.listWidth() && mouseY >= top && mouseY < layout.listBottom()) {
            int contentHeight = Math.max(0, layout.listHeight() - 24);
            listScroll = Mth.clamp(listScroll - (int)(scrollY * ROW_HEIGHT), 0, Math.max(0, entries.size() * ROW_HEIGHT - contentHeight));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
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

    private void renderNavigation(GuiGraphics graphics, int x, int y, int width) {
        graphics.fill(x + 6, y + 8, x + width - 6, y + 32, PANEL_LIGHT);
        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.terminal.customization"), x + 12, y + 16, ACCENT, false);
        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.terminal.unlocked_reserved"), x + 12, y + 42, DISABLED, false);
        graphics.drawString(this.font, canCustomize
                ? Component.translatable("screen.cbc_stratagems.terminal.permission.enabled")
                : Component.translatable("screen.cbc_stratagems.terminal.permission.denied"), x + 12, y + 70, canCustomize ? TEXT : DISABLED, false);
    }

    private void renderList(GuiGraphics graphics, int x, int y, int width, int height, int mouseX, int mouseY) {
        graphics.drawString(this.font, Component.translatable("screen.cbc_stratagems.terminal.server_entries", entries.size()), x + 8, y + 8, MUTED, false);
        int contentTop = y + 24;
        int contentHeight = height - 24;
        listScroll = Mth.clamp(listScroll, 0, Math.max(0, entries.size() * ROW_HEIGHT - contentHeight));
        graphics.enableScissor(x, contentTop, x + width, y + height);
        for (int i = 0; i < entries.size(); i++) {
            StratagemTerminalEntry entry = entries.get(i);
            int rowY = contentTop + i * ROW_HEIGHT - listScroll;
            if (rowY > y + height || rowY + ROW_HEIGHT < contentTop) {
                continue;
            }

            boolean selected = entry.id().equals(selectedId);
            boolean hovered = mouseX >= x && mouseX < x + width && mouseY >= rowY && mouseY < rowY + ROW_HEIGHT;
            if (selected) {
                graphics.fill(x + 4, rowY + 2, x + width - 4, rowY + ROW_HEIGHT - 2, SELECTED);
            } else if (hovered) {
                graphics.fill(x + 4, rowY + 2, x + width - 4, rowY + ROW_HEIGHT - 2, HOVERED);
            }
            graphics.blit(entry.icon(), x + 10, rowY + 7, 16, 16, 0.0F, 0.0F, 32, 32, 32, 32);
            drawClipped(graphics, entry.name(), x + 32, rowY + 5, width - 40, entry.disabled() ? DISABLED : TEXT);
            drawClipped(graphics, entry.custom()
                    ? Component.translatable("screen.cbc_stratagems.terminal.custom")
                    : Component.translatable("screen.cbc_stratagems.terminal.builtin"), x + 32, rowY + 17, width - 40, MUTED);
        }
        graphics.disableScissor();

        if (entries.isEmpty()) {
            graphics.drawCenteredString(this.font, Component.translatable("screen.cbc_stratagems.terminal.empty"), x + width / 2, y + height / 2, MUTED);
        }
    }

    private void renderDetails(GuiGraphics graphics, StratagemTerminalEntry entry, int x, int y, int width, int height, int textWidth) {
        if (entry == null) {
            drawClipped(graphics, Component.translatable("screen.cbc_stratagems.terminal.empty"), x + 12, y + 12, textWidth, MUTED);
            return;
        }

        int flowX = x + Math.max(210, width / 2);
        int selectedWidth = Math.max(120, flowX - x - 18);
        int flowWidth = Math.max(0, width - (flowX - x) - 12);

        graphics.blit(entry.icon(), x + 12, y + 14, 24, 24, 0.0F, 0.0F, 32, 32, 32, 32);
        drawClipped(graphics, entry.name(), x + 44, y + 12, selectedWidth - 32, TEXT);
        drawClipped(graphics, Component.literal(entry.id().toString()), x + 44, y + 24, selectedWidth - 32, MUTED);
        drawClipped(graphics, entry.custom()
                ? Component.translatable("screen.cbc_stratagems.terminal.custom")
                : Component.translatable("screen.cbc_stratagems.terminal.builtin"), x + 44, y + 36, selectedWidth - 32, entry.custom() ? ACCENT : MUTED);

        if (flowWidth >= 120) {
            drawClipped(graphics, Component.translatable("screen.cbc_stratagems.terminal.flow.title"), flowX, y + 12, flowWidth, ACCENT);
            drawClipped(graphics, Component.translatable("screen.cbc_stratagems.terminal.flow.ammo"), flowX, y + 26, flowWidth, TEXT);
            drawClipped(graphics, Component.translatable("screen.cbc_stratagems.terminal.flow.type"), flowX, y + 38, flowWidth, TEXT);
            drawClipped(graphics, Component.translatable("screen.cbc_stratagems.terminal.flow.arrange"), flowX, y + 50, flowWidth, TEXT);
            drawClipped(graphics, Component.translatable("screen.cbc_stratagems.terminal.flow.reserved"), flowX, y + 66, flowWidth, MUTED);
        }
    }

    private void renderActions(GuiGraphics graphics, Layout layout, int mouseX, int mouseY) {
        StratagemTerminalAction[] actions = StratagemTerminalAction.values();
        for (int i = 0; i < actions.length; i++) {
            StratagemTerminalAction action = actions[i];
            int x = layout.actionX();
            int y = actionY(layout, i);
            boolean enabled = actionEnabled(action);
            boolean hovered = enabled
                    && mouseX >= x
                    && mouseX < x + layout.actionWidth()
                    && mouseY >= y
                    && mouseY < y + ACTION_HEIGHT;

            int fill = enabled ? (hovered ? SELECTED : 0xFF262C36) : 0xFF1A1D23;
            int border = enabled ? (hovered ? ACCENT : 0xFF404957) : 0xFF2A2E36;
            int text = enabled ? TEXT : DISABLED;
            graphics.fill(x, y, x + layout.actionWidth(), y + ACTION_HEIGHT, border);
            graphics.fill(x + 1, y + 1, x + layout.actionWidth() - 1, y + ACTION_HEIGHT - 1, fill);

            Component label = actionLabel(action);
            int labelX = x + (layout.actionWidth() - this.font.width(label)) / 2;
            graphics.drawString(this.font, label, labelX, y + 6, text, false);
        }
    }

    private StratagemTerminalAction actionAt(Layout layout, double mouseX, double mouseY) {
        StratagemTerminalAction[] actions = StratagemTerminalAction.values();
        for (int i = 0; i < actions.length; i++) {
            int x = layout.actionX();
            int y = actionY(layout, i);
            if (mouseX >= x
                    && mouseX < x + layout.actionWidth()
                    && mouseY >= y
                    && mouseY < y + ACTION_HEIGHT) {
                return actions[i];
            }
        }
        return null;
    }

    private int actionY(Layout layout, int index) {
        return layout.top() + 38 + index * (ACTION_HEIGHT + ACTION_GAP);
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
        int navX = MARGIN;
        int listX = navX + NAV_WIDTH + 8;
        int right = this.width - MARGIN;
        int actionWidth = Math.min(ACTION_WIDTH, Math.max(68, (right - listX) / 5));
        int actionX = right - actionWidth - 12;
        int listWidth = Math.max(150, actionX - listX - 10);
        int detailsHeight = bottom - top >= 260 ? DETAILS_HEIGHT : 0;
        int detailsTop = detailsHeight > 0 ? bottom - detailsHeight : bottom;
        int listBottom = detailsHeight > 0 ? detailsTop - 8 : bottom;
        int listHeight = Math.max(80, listBottom - top);
        return new Layout(top, bottom, navX, listX, listWidth, right, actionX, actionWidth, listBottom, listHeight, detailsTop, detailsHeight);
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

    private record Layout(
            int top,
            int bottom,
            int navX,
            int listX,
            int listWidth,
            int right,
            int actionX,
            int actionWidth,
            int listBottom,
            int listHeight,
            int detailsTop,
            int detailsHeight
    ) {
    }
}
