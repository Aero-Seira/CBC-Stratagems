package com.aeroseira.cbcstratagems.compat.cbc;

import rbasamoyai.createbigcannons.munitions.autocannon.AutocannonProjectileRenderer;
import dev.engine_room.flywheel.lib.visualization.SimpleBlockEntityVisualizer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import rbasamoyai.createbigcannons.munitions.big_cannon.BigCannonProjectileRenderer;

public final class CbcStrikeShellsClient {
    private CbcStrikeShellsClient() {}

    public static void register(IEventBus bus) {
        StrikeShellFuzeRenderer.registerPartials();
        bus.addListener(CbcStrikeShellsClient::registerRenderers);
        bus.addListener(CbcStrikeShellsClient::setupVisuals);
    }

    private static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(CbcStrikeShells.STRAFE_ENTITY.get(), AutocannonProjectileRenderer::new);
        event.registerEntityRenderer(CbcStrikeShells.HE_120MM_ENTITY.get(), BigCannonProjectileRenderer::new);
        CbcStrikeShells.SHELLS.forEach(shell -> event.registerEntityRenderer(shell.entity.get(), BigCannonProjectileRenderer::new));
        event.registerBlockEntityRenderer(CbcStrikeShells.FUZED_SHELL.get(), StrikeShellFuzeRenderer::new);
    }

    private static void setupVisuals(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            SimpleBlockEntityVisualizer.builder(CbcStrikeShells.FUZED_SHELL.get()).factory(StrikeShellFuzeRenderer.Visual::new).apply();
        });
    }
}
