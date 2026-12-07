package com.aeroseira.cbcstratagems;

import com.aeroseira.cbcstratagems.client.StratagemInputClient;
import com.aeroseira.cbcstratagems.client.StratagemMarkerOverlay;
import com.aeroseira.cbcstratagems.client.StratagemMarkerRenderer;
import com.aeroseira.cbcstratagems.client.ui.StratagemUiTheme;
import com.aeroseira.cbcstratagems.client.vfx.StrikeImpactVfx;
import com.aeroseira.cbcstratagems.compat.cbc.CbcStrikeShellsClient;
import com.aeroseira.cbcstratagems.item.StratagemDeviceItem;
import com.aeroseira.cbcstratagems.registry.ModEntityTypes;
import com.aeroseira.cbcstratagems.registry.ModItems;
import com.aeroseira.cbcstratagems.registry.ModKeyMappings;
import com.aeroseira.cbcstratagems.client.StratagemBeaconRenderer;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.NeoForge;

public final class CBCStratagemsClient {
    private CBCStratagemsClient() {
    }

    public static void register(IEventBus modEventBus, ModContainer container) {
        container.registerExtensionPoint(IConfigScreenFactory.class, (IConfigScreenFactory) ConfigurationScreen::new);
        CbcStrikeShellsClient.register(modEventBus);
        StrikeImpactVfx.register(modEventBus);
        modEventBus.addListener(ModKeyMappings::register);
        modEventBus.addListener(CBCStratagemsClient::registerEntityRenderers);
        modEventBus.addListener(StratagemUiTheme::registerReloadListener);
        modEventBus.addListener(CBCStratagemsClient::registerItemProperties);
        NeoForge.EVENT_BUS.addListener(StratagemInputClient::onClientTickPre);
        NeoForge.EVENT_BUS.addListener(StratagemInputClient::onClientTick);
        NeoForge.EVENT_BUS.addListener(com.aeroseira.cbcstratagems.client.StratagemNotificationAudio::tick);
        NeoForge.EVENT_BUS.addListener(com.aeroseira.cbcstratagems.client.StratagemNotificationAudio::markerLeft);
        NeoForge.EVENT_BUS.addListener(StratagemInputClient::onInteractionKeyMapping);
        NeoForge.EVENT_BUS.addListener(StratagemInputClient::onMouseScroll);
        NeoForge.EVENT_BUS.addListener(StratagemInputClient::onMovementInput);
        NeoForge.EVENT_BUS.addListener(StratagemInputClient::onRenderGui);
        NeoForge.EVENT_BUS.addListener(StratagemMarkerOverlay::project);
        NeoForge.EVENT_BUS.addListener(StratagemMarkerOverlay::onRenderGui);
        NeoForge.EVENT_BUS.addListener(StratagemInputClient::onLoggingOut);
    }

    private static void registerItemProperties(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            var device = ModItems.STRATAGEM_DEVICE.get();
            ItemProperties.register(device, CBCStratagems.id("beacon"),
                    (stack, level, entity, seed) -> StratagemDeviceItem.isBeacon(stack) ? 1.0F : 0.0F);
            ItemProperties.register(device, CBCStratagems.id("pulling"),
                    (stack, level, entity, seed) -> isCharging(stack, entity) ? 1.0F : 0.0F);
            ItemProperties.register(device, CBCStratagems.id("pull"), (stack, level, entity, seed) ->
                    isCharging(stack, entity) ? Mth.clamp((float) entity.getTicksUsingItem() / BowItem.MAX_DRAW_DURATION, 0.0F, 1.0F) : 0.0F);
        });
    }

    private static boolean isCharging(ItemStack stack, LivingEntity entity) {
        return entity != null && entity.isUsingItem() && entity.getUseItem() == stack && StratagemDeviceItem.isBeacon(stack);
    }

    private static void registerEntityRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ModEntityTypes.STRATAGEM_BEACON.get(), StratagemBeaconRenderer::new);
        event.registerEntityRenderer(ModEntityTypes.STRATAGEM_MARKER.get(), StratagemMarkerRenderer::new);
    }
}
