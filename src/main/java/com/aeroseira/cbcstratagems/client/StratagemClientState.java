package com.aeroseira.cbcstratagems.client;

import com.aeroseira.cbcstratagems.network.ClientboundStratagemImportResultPacket;
import com.aeroseira.cbcstratagems.network.ClientboundStratagemInputStatePacket;
import com.aeroseira.cbcstratagems.network.ClientboundStratagemSaveResultPacket;
import com.aeroseira.cbcstratagems.player.PlayerStratagemCooldown;
import com.aeroseira.cbcstratagems.stratagem.StratagemCommand;
import com.aeroseira.cbcstratagems.stratagem.StratagemDefinitionSummary;
import com.aeroseira.cbcstratagems.stratagem.StratagemTerminalEntry;
import com.aeroseira.cbcstratagems.stratagem.input.StratagemInputFeedback;
import com.aeroseira.cbcstratagems.stratagem.input.StratagemInputStatus;
import java.util.Collection;
import java.util.Comparator;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTabs;

public final class StratagemClientState {
    private static final int INPUT_FEEDBACK_TICKS = 40;
    private static final int INPUT_MESSAGE_TICKS = 30;

    private static volatile Map<ResourceLocation, StratagemDefinitionSummary> definitions = Map.of();
    private static volatile Set<ResourceLocation> unlockedStratagems = Set.of();
    private static volatile boolean allUnlocked;
    private static List<StratagemDefinitionSummary> unlockedDefinitions = List.of();
    private static int longestUnlockedCommand;
    private static volatile Map<ResourceLocation, Long> cooldowns = Map.of();
    private static volatile StratagemInputStatus inputStatus = StratagemInputStatus.INACTIVE;
    private static volatile List<StratagemCommand> currentInput = List.of();
    private static volatile Optional<ResourceLocation> selectedStratagem = Optional.empty();
    private static volatile Component inputMessage = Component.empty();
    private static volatile StratagemInputFeedback inputFeedback = StratagemInputFeedback.NONE;
    private static volatile List<StratagemTerminalEntry> lastTerminalEntries;
    private static volatile boolean lastTerminalCanCustomize;
    private static int inputFeedbackTicks;
    private static int inputMessageTicks;

    private StratagemClientState() {
    }

    static void clearPlayerData() {
        lastTerminalEntries = null;
        lastTerminalCanCustomize = false;
        replaceDefinitions(List.of());
        replacePlayerData(List.of(), List.of(), false, false);
    }

    public static void replaceCatalog(List<StratagemTerminalEntry> entries) {
        replaceDefinitions(entries.stream().filter(entry -> !entry.disabled())
                .map(StratagemTerminalEntry::definition).toList());
        if (lastTerminalEntries != null) {
            lastTerminalEntries = List.copyOf(entries);
            if (Minecraft.getInstance().screen instanceof StratagemTerminalScreen terminal) {
                terminal.replaceEntries(lastTerminalEntries);
            }
        }
    }

    public static void replaceDefinitions(List<StratagemDefinitionSummary> newDefinitions) {
        Map<ResourceLocation, StratagemDefinitionSummary> next = new LinkedHashMap<>();
        for (StratagemDefinitionSummary definition : newDefinitions) {
            next.put(definition.id(), definition);
        }
        if (!definitions.keySet().equals(next.keySet())) {
            // Let the creative screen rebuild its selected tab and search trees on its next tick/open.
            CreativeModeTabs.CACHED_PARAMETERS = null;
        }
        definitions = Collections.unmodifiableMap(next);
        refreshUnlockedDefinitions();
    }

    public static void replacePlayerData(List<ResourceLocation> unlocked, List<PlayerStratagemCooldown> newCooldowns,
            boolean noCooldown, boolean allUnlocked) {
        Set<ResourceLocation> nextUnlocked = new LinkedHashSet<>();
        for (ResourceLocation stratagemId : unlocked) {
            nextUnlocked.add(stratagemId);
        }

        Map<ResourceLocation, Long> nextCooldowns = new LinkedHashMap<>();
        for (PlayerStratagemCooldown cooldown : newCooldowns) {
            nextCooldowns.put(cooldown.stratagemId(), cooldown.endTime());
        }

        StratagemClientState.allUnlocked = allUnlocked;
        unlockedStratagems = Collections.unmodifiableSet(nextUnlocked);
        refreshUnlockedDefinitions();
        cooldowns = noCooldown ? Map.of() : Collections.unmodifiableMap(nextCooldowns);
        if (noCooldown && inputFeedback == StratagemInputFeedback.COOLDOWN) {
            clearTransientInputFeedback();
        }
    }

    public static void replaceInputState(ClientboundStratagemInputStatePacket packet) {
        inputStatus = packet.status();
        currentInput = List.copyOf(packet.input());
        selectedStratagem = packet.selectedStratagem();
        inputMessage = packet.message();
        inputFeedback = packet.feedback();
        inputFeedbackTicks = packet.status() == StratagemInputStatus.FAILED
                ? INPUT_FEEDBACK_TICKS
                : 0;
        inputMessageTicks = packet.status() == StratagemInputStatus.ACTIVE
                && (packet.feedback() == StratagemInputFeedback.ERROR || packet.feedback() == StratagemInputFeedback.COOLDOWN)
                ? INPUT_MESSAGE_TICKS
                : 0;
    }

    public static void openTerminal(List<StratagemTerminalEntry> entries, boolean canCustomize) {
        lastTerminalEntries = List.copyOf(entries);
        lastTerminalCanCustomize = canCustomize;
        if (Minecraft.getInstance().screen instanceof StratagemImportScreen) return;
        Minecraft.getInstance().setScreen(new StratagemTerminalScreen(entries, canCustomize));
    }

    public static Optional<List<StratagemTerminalEntry>> lastTerminalEntries() {
        return Optional.ofNullable(lastTerminalEntries);
    }

    public static boolean lastTerminalCanCustomize() {
        return lastTerminalCanCustomize;
    }

    public static void handleImportResult(ClientboundStratagemImportResultPacket packet) {
        if (Minecraft.getInstance().screen instanceof StratagemImportScreen screen) screen.onImportResult(packet);
    }

    public static void handleSaveResult(ClientboundStratagemSaveResultPacket packet) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen instanceof StratagemEditorScreen editor) {
            editor.onSaveResult(packet);
            return;
        }
        if (!packet.success() && minecraft.player != null) {
            minecraft.player.displayClientMessage(packet.errors().isEmpty()
                    ? Component.translatable("message.cbc_stratagems.terminal.action_failed")
                    : packet.errors().getFirst(), true);
        }
    }

    public static void beginLocalInput() {
        inputStatus = StratagemInputStatus.ACTIVE;
        currentInput = List.of();
        selectedStratagem = Optional.empty();
        inputMessage = Component.empty();
        inputFeedback = StratagemInputFeedback.NONE;
        inputFeedbackTicks = 0;
        inputMessageTicks = 0;
    }

    public static void beginLocalBlockedInput(Component message) {
        inputStatus = StratagemInputStatus.ACTIVE;
        currentInput = List.of();
        selectedStratagem = Optional.empty();
        inputMessage = message;
        inputFeedback = StratagemInputFeedback.BLOCKED;
        inputFeedbackTicks = 0;
        inputMessageTicks = 0;
    }

    public static void clearInputState() {
        inputStatus = StratagemInputStatus.INACTIVE;
        currentInput = List.of();
        selectedStratagem = Optional.empty();
        inputMessage = Component.empty();
        inputFeedback = StratagemInputFeedback.NONE;
        inputFeedbackTicks = 0;
        inputMessageTicks = 0;
    }

    public static void tickInputFeedback() {
        if (inputFeedbackTicks > 0) {
            inputFeedbackTicks--;
        }
        if (inputMessageTicks > 0 && --inputMessageTicks == 0 && inputStatus == StratagemInputStatus.ACTIVE) {
            inputMessage = Component.empty();
            inputFeedback = StratagemInputFeedback.NONE;
            currentInput = List.of();
        }
    }

    public static void clearTransientInputFeedback() {
        if (inputFeedback != StratagemInputFeedback.NONE) {
            currentInput = List.of();
        }
        inputMessage = Component.empty();
        inputFeedback = StratagemInputFeedback.NONE;
        inputMessageTicks = 0;
    }

    public static Collection<StratagemDefinitionSummary> definitions() {
        return definitions.values();
    }

    public static Optional<StratagemDefinitionSummary> get(ResourceLocation id) {
        return Optional.ofNullable(definitions.get(id));
    }

    public static boolean isUnlocked(ResourceLocation id) {
        return definitions.containsKey(id) && (allUnlocked || unlockedStratagems.contains(id));
    }

    private static void refreshUnlockedDefinitions() {
        unlockedDefinitions = definitions.values().stream().filter(entry -> allUnlocked || unlockedStratagems.contains(entry.id()))
                .sorted(Comparator.comparing(StratagemDefinitionSummary::id, ResourceLocation::compareNamespaced)).toList();
        longestUnlockedCommand = unlockedDefinitions.stream().mapToInt(entry -> entry.command().size()).max().orElse(1);
    }

    public static int longestUnlockedCommand() {
        return longestUnlockedCommand;
    }

    public static List<StratagemDefinitionSummary> unlockedDefinitions() {
        return unlockedDefinitions;
    }

    static Map<ResourceLocation, Long> cooldowns() { return cooldowns; }

    public static long cooldownEnd(ResourceLocation id) {
        return definitions.containsKey(id) ? cooldowns.getOrDefault(id, 0L) : 0L;
    }

    public static boolean isInputActive() {
        return inputStatus == StratagemInputStatus.ACTIVE;
    }

    public static boolean isInputBlocked() {
        return isInputActive() && inputFeedback == StratagemInputFeedback.BLOCKED;
    }

    public static boolean shouldRenderInputOverlay() {
        return isInputActive() || inputFeedbackTicks > 0;
    }

    public static StratagemInputStatus inputStatus() {
        return inputStatus;
    }

    public static List<StratagemCommand> currentInput() {
        return currentInput;
    }

    public static Optional<ResourceLocation> selectedStratagem() {
        return selectedStratagem;
    }

    public static Component inputMessage() {
        return inputMessage;
    }

    public static StratagemInputFeedback inputFeedback() {
        return inputFeedback;
    }
}
