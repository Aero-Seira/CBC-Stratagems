package com.aeroseira.cbcstratagems.player;

import com.aeroseira.cbcstratagems.network.ClientboundPlayerStratagemDataPacket;
import com.aeroseira.cbcstratagems.registry.ModAttachments;
import com.aeroseira.cbcstratagems.registry.ModConfigs;
import com.aeroseira.cbcstratagems.stratagem.StratagemRegistry;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

public final class PlayerStratagemDataManager {
    private PlayerStratagemDataManager() {
    }

    public static void register(IEventBus modBus) {
        modBus.addListener(PlayerStratagemDataManager::onConfigReload);
        NeoForge.EVENT_BUS.addListener(PlayerStratagemDataManager::onPlayerLoggedIn);
        NeoForge.EVENT_BUS.addListener(PlayerStratagemDataManager::onPlayerRespawn);
        NeoForge.EVENT_BUS.addListener(PlayerStratagemDataManager::onPlayerChangedDimension);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, PlayerStratagemDataManager::onChangeGameMode);
        NeoForge.EVENT_BUS.addListener(PlayerStratagemDataManager::onDatapackSync);
    }

    public static boolean isUnlocked(ServerPlayer player, ResourceLocation stratagemId) {
        return (ModConfigs.hasAllUnlocked(player.getAbilities().instabuild) && StratagemRegistry.contains(stratagemId))
                || data(player).isUnlocked(stratagemId);
    }

    public static boolean unlock(ServerPlayer player, ResourceLocation stratagemId) {
        return unlock(player, List.of(stratagemId)) > 0;
    }

    public static int unlock(ServerPlayer player, Collection<ResourceLocation> ids) {
        PlayerStratagemData data = data(player);
        int added = 0;
        for (ResourceLocation id : ids) {
            if (data.unlock(id)) {
                added++;
            }
        }
        if (added > 0) {
            sync(player);
        }
        return added;
    }

    public static long getCooldownEnd(ServerPlayer player, ResourceLocation stratagemId) {
        return ModConfigs.hasNoCooldown(player.getAbilities().instabuild) ? 0L : data(player).getCooldownEnd(stratagemId);
    }

    public static void applyCooldown(ServerPlayer player, ResourceLocation stratagemId, long baseTicks) {
        if (ModConfigs.hasNoCooldown(player.getAbilities().instabuild)) {
            return;
        }
        long ticks = Math.round(baseTicks * ModConfigs.COOLDOWN_MULTIPLIER.get());
        if (ticks > 0) {
            data(player).startCooldown(stratagemId, player.level().getGameTime() + ticks);
            sync(player);
        }
    }

    public static void resetCooldowns(ServerPlayer player) {
        data(player).clearCooldowns();
        sync(player);
    }

    public static void sync(ServerPlayer player) {
        sync(player, player.getAbilities().instabuild);
    }

    private static void sync(ServerPlayer player, boolean creative) {
        if (player.connection == null) return;
        PlayerStratagemData playerData = data(player);
        List<ResourceLocation> unlocked = playerData.unlockedStratagems()
                .stream()
                .sorted(ResourceLocation::compareNamespaced)
                .toList();
        List<PlayerStratagemCooldown> cooldowns = playerData.cooldowns()
                .entrySet()
                .stream()
                .sorted(Comparator.comparing(entry -> entry.getKey(), ResourceLocation::compareNamespaced))
                .map(entry -> new PlayerStratagemCooldown(entry.getKey(), entry.getValue()))
                .toList();

        PacketDistributor.sendToPlayer(player, new ClientboundPlayerStratagemDataPacket(unlocked, cooldowns,
                ModConfigs.hasNoCooldown(creative), ModConfigs.hasAllUnlocked(creative)));
    }

    private static void onConfigReload(ModConfigEvent.Reloading event) {
        var server = ServerLifecycleHooks.getCurrentServer();
        if (event.getConfig().getSpec() == ModConfigs.SERVER_SPEC && server != null) {
            server.execute(() -> server.getPlayerList().getPlayers().forEach(PlayerStratagemDataManager::sync));
        }
    }

    private static PlayerStratagemData data(ServerPlayer player) {
        return player.getData(ModAttachments.PLAYER_STRATAGEM_DATA);
    }

    private static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            sync(player);
        }
    }

    private static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            sync(player);
        }
    }

    private static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            sync(player);
        }
    }

    private static void onChangeGameMode(PlayerEvent.PlayerChangeGameModeEvent event) {
        if (!event.isCanceled() && event.getEntity() instanceof ServerPlayer player) {
            // Abilities still reflect the old mode during this event.
            sync(player, event.getNewGameMode().isCreative());
        }
    }

    private static void onDatapackSync(OnDatapackSyncEvent event) {
        event.getRelevantPlayers().forEach(PlayerStratagemDataManager::sync);
    }
}
