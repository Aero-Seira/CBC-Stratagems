package com.aeroseira.cbcstratagems.client;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.client.ui.StratagemScreen;
import com.aeroseira.cbcstratagems.network.ClientboundStratagemImportResultPacket;
import com.aeroseira.cbcstratagems.network.ServerboundImportCustomStratagemsPacket;
import com.aeroseira.cbcstratagems.network.ServerboundSaveCustomStratagemPacket;
import com.aeroseira.cbcstratagems.stratagem.StratagemCommand;
import com.aeroseira.cbcstratagems.stratagem.StratagemDefinition;
import com.aeroseira.cbcstratagems.stratagem.StratagemFireSchedule;
import com.aeroseira.cbcstratagems.stratagem.StratagemTransfer;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;

public final class StratagemImportScreen extends StratagemScreen {
    private static final int TOP = 30;
    private static final int FILE_TOP = TOP + 46;
    private static final int ROW = 14;
    private static final int PREVIEW_TOP = TOP + 88;
    private List<Path> files = List.of();
    private Path selected;
    private String raw, target = "";
    private Component sourceError, summary;
    private StratagemDefinition definition;
    private List<Component> validation = List.of();
    private final List<Component> feedback = new ArrayList<>();
    private final ArrayDeque<ServerboundSaveCustomStratagemPacket> queue = new ArrayDeque<>();
    private boolean overwrite, disabled, pending, discovered;
    private int fileScroll, previewScroll, previewHeight, imported, failed;
    private ResourceLocation firstImported;
    private EditBox idBox;
    private Button single, all, editor, back;
    private final List<Button> sourceButtons = new ArrayList<>();

    public StratagemImportScreen() {
        super(label("title"));
    }

    static Path directory() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("cbc_stratagems").resolve("exports");
    }

    static void openFolder() throws IOException {
        Util.getPlatform().openPath(Files.createDirectories(directory()));
    }

    private static Component label(String key, Object... args) {
        return Component.translatable("screen.cbc_stratagems.import." + key, args);
    }

    private int split() { return Math.min(width / 2 - 4, MARGIN + Math.max(102, (width - 2 * MARGIN) / 3)); }
    private int right() { return split() + 10; }
    private int bottom() { return height - 33; }

    @Override
    protected void init() {
        sourceButtons.clear();
        int left = MARGIN + 3, w = split() - left - 3;
        sourceButtons.add(button(label("clipboard"), left, TOP + 2, w, this::clipboard));
        sourceButtons.add(button(label("refresh"), left, TOP + 23, w / 2 - 1, this::refresh));
        sourceButtons.add(button(label("folder"), left + w / 2, TOP + 23, w - w / 2, () -> {
            try {
                openFolder();
            } catch (IOException | RuntimeException exception) {
                feedback.add(ioError(exception));
            }
        }));
        int x = right() + 3, rw = width - MARGIN - 3 - x;
        idBox = addRenderableWidget(new EditBox(font, x, TOP + 13, rw, 15, label("target")));
        idBox.setMaxLength(32767);
        idBox.setFilter(text -> text.chars().allMatch(StratagemEditorScreen::isValidPathChar));
        idBox.setValue(target);
        idBox.setResponder(value -> { target = value; validateSource(); });
        sourceButtons.add(addRenderableWidget(Button.builder(toggle("overwrite", overwrite), b -> {
            overwrite = !overwrite;
            b.setMessage(toggle("overwrite", overwrite));
        }).bounds(x, TOP + 43, rw, 18).build()));
        sourceButtons.add(addRenderableWidget(Button.builder(toggle("disabled", disabled), b -> {
            disabled = !disabled;
            b.setMessage(toggle("disabled", disabled));
        }).bounds(x, TOP + 64, rw, 18).build()));

        int unit = (width - 2 * MARGIN) / 5, y = bottom() + 5;
        single = button(label("single"), MARGIN, y, unit - 2, () -> start(false));
        all = button(label("all"), MARGIN + unit, y, unit - 2, () -> start(true));
        editor = button(label("editor"), MARGIN + 2 * unit, y, unit * 2 - 2,
                () -> minecraft.setScreen(StratagemEditorScreen.fromImported(definition, target, disabled)));
        back = button(label("back"), MARGIN + 4 * unit, y, width - 2 * MARGIN - 4 * unit, this::onClose);
        if (!discovered) refresh();
        updateButtons();
    }

    private Component toggle(String key, boolean value) {
        return label(key, Component.translatable("screen.cbc_stratagems.editor." + (value ? "yes" : "no")));
    }

    private Button button(Component text, int x, int y, int w, Runnable action) {
        return addRenderableWidget(Button.builder(text, b -> action.run()).bounds(x, y, w, 18).build());
    }

    private void updateButtons() {
        boolean allowed = StratagemClientState.lastTerminalCanCustomize() && !pending;
        single.active = allowed && definition != null;
        all.active = allowed && !files.isEmpty();
        editor.active = allowed && definition != null;
        back.active = !pending;
        idBox.setEditable(!pending);
        sourceButtons.forEach(b -> b.active = !pending);
    }

    private void refresh() {
        discovered = true;
        try {
            files = StratagemTransfer.listJsonFiles(directory());
            fileScroll = Mth.clamp(fileScroll, 0, maxFileScroll());
            if (selected != null || raw == null) {
                select(selected != null && files.contains(selected) ? selected : files.isEmpty() ? null : files.getFirst());
            }
        } catch (IOException | RuntimeException exception) {
            files = List.of();
            setSource(null, "", null, ioError(exception));
        }
        updateButtons();
    }

    private void select(Path file) {
        if (file == null) {
            setSource(null, "", null, null);
            return;
        }
        String name = StratagemTransfer.relativeName(directory(), file);
        try {
            setSource(file, name.substring(0, name.length() - 5), StratagemTransfer.readJson(directory(), file), null);
        } catch (IOException | RuntimeException exception) {
            setSource(file, "", null, ioError(exception));
        }
    }

    private void clipboard() {
        setSource(null, "imported_stratagem", minecraft.keyboardHandler.getClipboard(), null);
    }

    private void setSource(Path file, String id, String json, Component error) {
        selected = file;
        raw = json;
        sourceError = error;
        summary = null;
        feedback.clear();
        idBox.setValue(id);
    }

    private void validateSource() {
        definition = null;
        previewScroll = 0;
        if (sourceError != null) validation = List.of(sourceError);
        else if (raw == null) validation = List.of();
        else if (!StratagemTransfer.validPath(target)) validation = List.of(Component.translatable("screen.cbc_stratagems.editor.id_invalid"));
        else {
            var parsed = StratagemTransfer.parseJson(raw, CBCStratagems.id("custom/" + target));
            definition = parsed.definition().orElse(null);
            validation = parsed.errors();
        }
        updateButtons();
    }

    private static Component ioError(Exception exception) {
        CBCStratagems.LOGGER.warn("Stratagem transfer file operation failed", exception);
        return Component.translatable("message.cbc_stratagems.import.io", exception.getMessage());
    }

    private void start(boolean batch) {
        feedback.clear();
        queue.clear();
        imported = failed = previewScroll = 0;
        firstImported = null;
        if (batch) {
            for (Path file : files) {
                String name = StratagemTransfer.relativeName(directory(), file);
                try {
                    var parsed = StratagemTransfer.parseJson(StratagemTransfer.readJson(directory(), file), StratagemTransfer.customId(name));
                    if (parsed.definition().isPresent()) enqueue(parsed.definition().get());
                    else {
                        failed++;
                        parsed.errors().forEach(e -> feedback.add(Component.translatable("message.cbc_stratagems.import.item_error", name, e)));
                    }
                } catch (IOException | RuntimeException exception) {
                    failed++;
                    feedback.add(Component.translatable("message.cbc_stratagems.import.item_error", name, ioError(exception)));
                }
            }
        } else enqueue(definition);
        if (queue.isEmpty()) finish();
        else sendNext();
    }

    private void enqueue(StratagemDefinition entry) {
        queue.add(new ServerboundSaveCustomStratagemPacket(entry.summary(), disabled, overwrite));
    }

    private void sendNext() {
        pending = true;
        updateButtons();
        summary = label("pending");
        var items = new ArrayList<ServerboundSaveCustomStratagemPacket>();
        while (!queue.isEmpty() && items.size() < ServerboundImportCustomStratagemsPacket.MAX_ITEMS) items.add(queue.remove());
        PacketDistributor.sendToServer(new ServerboundImportCustomStratagemsPacket(items));
    }

    void onImportResult(ClientboundStratagemImportResultPacket result) {
        if (!pending) return;
        imported += result.importedCount();
        failed += result.failedCount();
        feedback.addAll(result.errors());
        if (firstImported == null && !result.importedIds().isEmpty()) firstImported = result.importedIds().getFirst();
        if (!queue.isEmpty()) sendNext();
        else finish();
    }

    private void finish() {
        pending = false;
        summary = Component.translatable("message.cbc_stratagems.import.summary", imported, failed);
        updateButtons();
        if (failed == 0 && imported > 0) onClose();
    }

    @Override
    public void onClose() {
        if (pending) return;
        var entries = StratagemClientState.lastTerminalEntries().orElse(List.of());
        boolean canCustomize = StratagemClientState.lastTerminalCanCustomize();
        minecraft.setScreen(firstImported == null ? new StratagemTerminalScreen(entries, canCustomize)
                : new StratagemTerminalScreen(entries, canCustomize, firstImported, summary));
    }

    private int maxFileScroll() { return Math.max(0, files.size() * ROW - (bottom() - FILE_TOP)); }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (!pending && button == 0 && x >= MARGIN && x < split() && y >= FILE_TOP && y < bottom()) {
            int row = ((int)y - FILE_TOP + fileScroll) / ROW;
            if (row < files.size()) select(files.get(row));
            return true;
        }
        return super.mouseClicked(x, y, button);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (x >= MARGIN && x < split() && y >= FILE_TOP && y < bottom()) {
            fileScroll = Mth.clamp(fileScroll - (int)(dy * ROW), 0, maxFileScroll());
            return true;
        }
        if (x >= right() && y >= PREVIEW_TOP && y < bottom()) {
            previewScroll = Mth.clamp(previewScroll - (int)(dy * ROW), 0, Math.max(0, previewHeight - (bottom() - PREVIEW_TOP)));
            return true;
        }
        return super.mouseScrolled(x, y, dx, dy);
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {}

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        renderChrome(g);
        var theme = theme();
        g.fill(MARGIN, TOP, split(), bottom(), theme.panel());
        g.fill(right(), TOP, width - MARGIN, bottom(), theme.panel());
        g.enableScissor(MARGIN, FILE_TOP, split(), bottom());
        if (files.isEmpty()) g.drawWordWrap(font, label("empty"), MARGIN + 4, FILE_TOP + 4, split() - MARGIN - 8, theme.muted());
        int y = FILE_TOP - fileScroll % ROW;
        for (int i = fileScroll / ROW; i < files.size() && y < bottom(); i++, y += ROW) {
            var file = files.get(i);
            if (file.equals(selected)) g.fill(MARGIN + 2, y, split() - 2, y + ROW, theme.selected());
            else if (mx >= MARGIN && mx < split() && my >= y && my < y + ROW) g.fill(MARGIN + 2, y, split() - 2, y + ROW, theme.hovered());
            g.drawString(font, StratagemTransfer.relativeName(directory(), file), MARGIN + 4, y + 3, theme.text(), false);
        }
        g.disableScissor();
        int x = right() + 4, w = width - MARGIN - x - 3;
        g.drawString(font, label("target"), x, TOP + 2, theme.muted(), false);
        g.drawString(font, font.plainSubstrByWidth("cbc_stratagems:custom/" + target, w), x, TOP + 31, theme.muted(), false);

        g.enableScissor(right(), PREVIEW_TOP, width - MARGIN, bottom());
        int start = PREVIEW_TOP - previewScroll;
        y = start;
        if (summary != null) y = paragraph(g, summary, x, y, w, theme.accent());
        for (Component error : feedback) y = paragraph(g, error, x, y, w, theme.danger());
        for (Component error : validation) y = paragraph(g, error, x, y, w, theme.danger());
        if (definition != null) {
            g.blit(definition.icon(), x, y, 16, 16, 0, 0, 32, 32, 32, 32);
            y = Math.max(y + 18, paragraph(g, definition.name(), x + 20, y + 3, w - 20, theme.text()));
            var conflict = StratagemEditorScreen.commandConflictId(definition.id(), definition.command());
            if (!disabled && conflict != null) y = paragraph(g, label("conflict", conflict.toString()), x, y, w, theme.accent());
            y = paragraph(g, Component.literal(StratagemCommand.arrows(definition.command(), " ")), x, y, w, theme.text());
            y = paragraph(g, label("timing", definition.countdownTicks(), definition.cooldownTicks()), x, y, w, theme.text());
            var plan = definition.firePlan();
            y = paragraph(g, label("plan", plan.volleys().size(), StratagemFireSchedule.totalShots(plan),
                    StratagemFireSchedule.totalDurationTicks(plan)), x, y, w, theme.text());
        }
        previewHeight = y - start;
        g.disableScissor();
        super.render(g, mx, my, partialTick);
    }

    private int paragraph(GuiGraphics g, Component value, int x, int y, int w, int color) {
        for (var line : font.split(value, w)) {
            if (y + font.lineHeight >= PREVIEW_TOP && y < bottom()) g.drawString(font, line, x, y, color, false);
            y += font.lineHeight + 1;
        }
        return y + 3;
    }
}
