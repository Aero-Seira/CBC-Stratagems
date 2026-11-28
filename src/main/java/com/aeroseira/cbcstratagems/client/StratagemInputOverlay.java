package com.aeroseira.cbcstratagems.client;

import com.aeroseira.cbcstratagems.client.ui.InputOverlayTheme;
import com.aeroseira.cbcstratagems.client.ui.StratagemUiTheme;
import com.aeroseira.cbcstratagems.stratagem.StratagemCommand;
import com.aeroseira.cbcstratagems.stratagem.StratagemDefinitionSummary;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;

final class StratagemInputOverlay {
    private int firstRow;
    private int maxScroll;
    private double wheelRemainder;
    private List<StratagemCommand> lastInput = List.of();

    void reset() {
        firstRow = 0;
        maxScroll = 0;
        wheelRemainder = 0;
        lastInput = List.of();
    }

    boolean scroll(double delta) {
        if (maxScroll == 0 || delta == 0) {
            return false;
        }
        wheelRemainder += delta;
        int steps = (int) wheelRemainder;
        firstRow = Mth.clamp(firstRow - steps, 0, maxScroll);
        wheelRemainder -= steps;
        return true;
    }

    void render(GuiGraphics graphics, Font font, long now) {
        InputOverlayTheme theme = StratagemUiTheme.input();
        List<StratagemDefinitionSummary> entries = StratagemClientState.unlockedDefinitions();
        List<StratagemCommand> input = StratagemClientState.currentInput();
        int pad = theme.padding();
        int width = Math.min(theme.width(), graphics.guiWidth() - 2 * pad);
        int x = Math.min(theme.x(), graphics.guiWidth() - width - pad);
        int icon = Math.min(theme.iconSize(), width / 3);
        int contentWidth = width - icon - theme.gap() - 2 * pad;
        int perLine = Math.max(1, (contentWidth + theme.arrowGap()) / (theme.arrowSize() + theme.arrowGap()));
        int arrowLines = Math.ceilDiv(StratagemClientState.longestUnlockedCommand(), perLine);
        int textHeight = 2 * font.lineHeight + 2 + arrowLines * (theme.arrowSize() + 1);
        int rowHeight = 2 * pad + Math.max(icon, textHeight);
        int stride = rowHeight + theme.rowGap();
        int barHeight = font.lineHeight + 2 * pad;
        Component message = StratagemClientState.inputMessage();
        List<FormattedCharSequence> lines = message.getString().isEmpty() ? List.of() : font.split(message, width - 2 * pad - 2);
        int messageHeight = lines.isEmpty() ? 0 : lines.size() * font.lineHeight + 2 * pad;
        int y = Mth.clamp(theme.y(), pad, Math.max(pad, graphics.guiHeight() - pad - barHeight - messageHeight - stride));
        int available = graphics.guiHeight() - y - barHeight - messageHeight - pad;
        int visible = Math.min(entries.size(), Math.min(theme.maxRows(), Math.max(1, available / stride)));
        maxScroll = entries.size() - visible;
        firstRow = Mth.clamp(firstRow, 0, maxScroll);
        if (!lastInput.equals(input) && !input.isEmpty()) {
            revealMatch(entries, input, visible);
        }
        lastInput = input;

        graphics.fill(x, y, x + width, y + barHeight, theme.header());
        graphics.fill(x, y, x + 2, y + barHeight, theme.accent());
        graphics.fill(x, y, x + width, y + 1, theme.accent());
        String count = maxScroll == 0 ? String.valueOf(entries.size())
                : "↕ " + (firstRow + 1) + "–" + (firstRow + visible) + " / " + entries.size();
        graphics.drawString(font, count, x + width - pad - font.width(count), y + pad, theme.accent(), false);
        drawLabel(graphics, font, Component.translatable("overlay.cbc_stratagems.input.active"), x + pad + 2,
                y + pad, width - font.width(count) - 3 * pad - 2, theme.text());
        y += barHeight;

        if (!lines.isEmpty()) {
            int color = theme.danger();
            graphics.fill(x, y, x + width, y + messageHeight, theme.errorBackground());
            graphics.fill(x, y, x + 2, y + messageHeight, color);
            for (int i = 0; i < lines.size(); i++) {
                graphics.drawString(font, lines.get(i), x + pad + 1, y + pad + i * font.lineHeight, color, false);
            }
            y += messageHeight;
        }
        if (entries.isEmpty()) {
            graphics.fill(x, y, x + width, y + barHeight, theme.background());
            drawLabel(graphics, font, Component.translatable("overlay.cbc_stratagems.input.empty"), x + pad, y + pad,
                    width - 2 * pad, theme.muted());
        }
        for (int i = firstRow; i < firstRow + visible; i++) {
            drawRow(graphics, font, theme, entries.get(i), input, now, x, y, width, rowHeight, icon, perLine);
            y += stride;
        }
    }

    private void revealMatch(List<StratagemDefinitionSummary> entries, List<StratagemCommand> input, int visible) {
        int firstMatch = -1;
        for (int i = 0; i < entries.size(); i++) {
            if (matches(entries.get(i).command(), input)) {
                if (i >= firstRow && i < firstRow + visible) {
                    return;
                }
                if (firstMatch < 0) {
                    firstMatch = i;
                }
            }
        }
        if (firstMatch >= 0) {
            firstRow = Math.min(firstMatch, maxScroll);
        }
    }

    private static boolean matches(List<StratagemCommand> code, List<StratagemCommand> input) {
        return input.size() <= code.size() && input.equals(code.subList(0, input.size()));
    }

    private static void drawRow(GuiGraphics graphics, Font font, InputOverlayTheme theme, StratagemDefinitionSummary entry,
                                List<StratagemCommand> input, long now, int x, int y, int width, int height, int icon, int perLine) {
        long remaining = Math.max(0, StratagemClientState.cooldownEnd(entry.id()) - now);
        boolean candidate = remaining == 0 && !StratagemClientState.isInputBlocked() && matches(entry.command(), input);
        int ink = candidate ? theme.text() : theme.muted();
        int pad = theme.padding();
        int bodyX = x + pad + icon + theme.gap();
        int bodyWidth = x + width - pad - bodyX;
        graphics.fill(x, y, x + width, y + height, theme.background());
        if (candidate && !input.isEmpty()) {
            graphics.fill(x, y, x + 1, y + height, theme.accent());
        }
        blit(graphics, StratagemUiTheme.icon(entry.icon(), theme.iconPlaceholder()), x + pad, y + (height - icon) / 2,
                icon, candidate ? 0xFFFFFFFF : theme.muted());
        drawLabel(graphics, font, entry.name(), bodyX, y + pad, bodyWidth, ink);
        int arrowY = y + pad + font.lineHeight + 1;
        for (int i = 0; i < entry.command().size(); i++) {
            int arrowX = bodyX + (i % perLine) * (theme.arrowSize() + theme.arrowGap());
            int lineY = arrowY + (i / perLine) * (theme.arrowSize() + 1);
            blit(graphics, theme.arrows().get(entry.command().get(i)), arrowX, lineY, theme.arrowSize(),
                    candidate && i < input.size() ? theme.accent() : ink);
        }
        Component status = remaining > 0
                ? Component.translatable("overlay.cbc_stratagems.input.cooldown", Math.ceilDiv(remaining, 20L))
                : Component.translatable("overlay.cbc_stratagems.input.ready");
        int statusY = y + height - pad - font.lineHeight;
        graphics.fill(bodyX, statusY + 2, bodyX + 2, statusY + 6, candidate ? theme.accent() : theme.muted());
        drawLabel(graphics, font, status, bodyX + 5, statusY, bodyWidth - 5, ink);
    }

    private static void drawLabel(GuiGraphics graphics, Font font, Component label, int x, int y, int width, int color) {
        String text = label.getString();
        if (font.width(text) > width) {
            text = font.plainSubstrByWidth(text, Math.max(0, width - font.width("…"))) + "…";
        }
        graphics.drawString(font, text, x, y, color, false);
    }

    private static void blit(GuiGraphics graphics, ResourceLocation texture, int x, int y, int size, int color) {
        graphics.setColor((color >> 16 & 255) / 255F, (color >> 8 & 255) / 255F, (color & 255) / 255F,
                (color >>> 24) / 255F);
        graphics.blit(texture, x, y, size, size, 0, 0, 1, 1, 1, 1);
        graphics.setColor(1, 1, 1, 1);
    }
}
