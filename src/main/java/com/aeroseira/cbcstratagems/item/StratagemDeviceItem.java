package com.aeroseira.cbcstratagems.item;

import com.aeroseira.cbcstratagems.entity.StratagemBeaconProjectile;
import com.aeroseira.cbcstratagems.player.PlayerStratagemDataManager;
import com.aeroseira.cbcstratagems.registry.ModDataComponents;
import com.aeroseira.cbcstratagems.registry.ModItems;
import com.aeroseira.cbcstratagems.registry.ModSoundEvents;
import com.aeroseira.cbcstratagems.stratagem.StratagemEnvironment;
import com.aeroseira.cbcstratagems.stratagem.StratagemRegistry;
import com.aeroseira.cbcstratagems.stratagem.input.StratagemInputManager;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;

public class StratagemDeviceItem extends Item {
    public StratagemDeviceItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand usedHand) {
        ItemStack deviceStack = player.getItemInHand(usedHand);
        if (usedHand != InteractionHand.MAIN_HAND) {
            return InteractionResultHolder.pass(deviceStack);
        }

        if (isBeacon(deviceStack)) {
            player.startUsingItem(usedHand);
            return InteractionResultHolder.consume(deviceStack);
        }

        ItemStack offhandStack = player.getOffhandItem();
        if (!offhandStack.is(ModItems.STRATAGEM_LICENSE.get())) {
            if (player instanceof ServerPlayer serverPlayer) {
                StratagemInputManager.start(serverPlayer);
            }
            return InteractionResultHolder.consume(deviceStack);
        }

        if (!level.isClientSide() && player instanceof ServerPlayer serverPlayer) {
            unlockFromLicense(serverPlayer, offhandStack);
        }

        return InteractionResultHolder.sidedSuccess(deviceStack, level.isClientSide());
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        StratagemDeviceMode mode = stack.getOrDefault(ModDataComponents.DEVICE_MODE, StratagemDeviceMode.CALLER);
        tooltip.add(Component.translatable("tooltip.cbc_stratagems.device." + mode.getSerializedName())
                .withStyle(mode == StratagemDeviceMode.BEACON ? ChatFormatting.RED : ChatFormatting.GOLD));
        ResourceLocation selected = stack.get(ModDataComponents.SELECTED_STRATAGEM);
        if (mode == StratagemDeviceMode.BEACON && selected != null) {
            Component name = StratagemLicenseItem.tooltipDefinition(selected).map(definition -> definition.name())
                    .orElseGet(() -> Component.literal(selected.toString()));
            tooltip.add(Component.translatable("tooltip.cbc_stratagems.device.armed", name));
        }
        tooltip.add(Component.translatable("tooltip.cbc_stratagems.device." + mode.getSerializedName() + "_hint",
                Component.keybind("key.use")).withStyle(ChatFormatting.GRAY));
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return 72000;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return isBeacon(stack) ? UseAnim.BOW : UseAnim.NONE;
    }

    public static boolean isBeacon(ItemStack stack) {
        return stack.getOrDefault(ModDataComponents.DEVICE_MODE, StratagemDeviceMode.CALLER) == StratagemDeviceMode.BEACON;
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity entity, int timeLeft) {
        if (!(entity instanceof ServerPlayer player)) {
            return;
        }
        if (!isBeacon(stack)) {
            StratagemInputManager.cancel(player);
            return;
        }

        int chargeTicks = Mth.clamp(getUseDuration(stack, player) - timeLeft, 0, BowItem.MAX_DRAW_DURATION);
        float speed = Mth.lerp(BowItem.getPowerForTime(chargeTicks), 0.60F, 1.95F);
        ItemStack orb = stack.copyWithCount(1);
        stack.set(ModDataComponents.DEVICE_MODE, StratagemDeviceMode.CALLER);
        stack.remove(ModDataComponents.SELECTED_STRATAGEM);
        throwBeacon(player, orb, speed);
    }

    private static void throwBeacon(ServerPlayer player, ItemStack orb, float speed) {
        ResourceLocation stratagemId = orb.get(ModDataComponents.SELECTED_STRATAGEM);
        if (stratagemId == null) {
            player.displayClientMessage(Component.translatable("message.cbc_stratagems.beacon.missing_stratagem"), true);
            return;
        }

        StratagemRegistry.get(stratagemId).ifPresentOrElse(definition -> {
            if (StratagemEnvironment.blocksCallerInput(player.serverLevel(), player.blockPosition())) {
                player.displayClientMessage(Component.translatable("message.cbc_stratagems.input.no_sky"), true);
                return;
            }
            if (!PlayerStratagemDataManager.isUnlocked(player, stratagemId)) {
                player.displayClientMessage(Component.translatable("message.cbc_stratagems.input.locked", definition.name()), true);
                return;
            }
            long gameTime = player.serverLevel().getGameTime();
            long cooldownEnd = PlayerStratagemDataManager.getCooldownEnd(player, stratagemId);
            if (cooldownEnd > gameTime) {
                player.displayClientMessage(Component.translatable("message.cbc_stratagems.input.cooldown", (cooldownEnd - gameTime + 19L) / 20L), true);
                return;
            }

            StratagemBeaconProjectile beacon = new StratagemBeaconProjectile(player.level(), player, stratagemId);
            beacon.setItem(orb);
            beacon.shootFromRotation(player, player.getXRot(), player.getYRot(), 0.0F, speed, 1.0F);
            if (player.serverLevel().addFreshEntity(beacon)) {
                player.serverLevel().playSound(null, player.getX(), player.getY(), player.getZ(), ModSoundEvents.BEACON_THROW.get(), SoundSource.PLAYERS, 0.8F, 1.0F);
            }
        }, () -> {
            player.displayClientMessage(Component.translatable("message.cbc_stratagems.beacon.unknown_stratagem", stratagemId.toString()), true);
        });
    }

    private static void unlockFromLicense(ServerPlayer player, ItemStack licenseStack) {
        ResourceLocation stratagemId = licenseStack.get(ModDataComponents.LICENSE_STRATAGEM);
        if (stratagemId == null) {
            player.displayClientMessage(Component.translatable("message.cbc_stratagems.license.missing_stratagem"), true);
            return;
        }

        StratagemRegistry.get(stratagemId).ifPresentOrElse(definition -> {
            if (!PlayerStratagemDataManager.unlock(player, stratagemId)) {
                player.displayClientMessage(Component.translatable("message.cbc_stratagems.license.already_unlocked", definition.name()), true);
                return;
            }

            if (!player.getAbilities().instabuild) {
                licenseStack.shrink(1);
            }
            player.displayClientMessage(Component.translatable("message.cbc_stratagems.license.unlocked", definition.name()), true);
        }, () -> player.displayClientMessage(
                Component.translatable("message.cbc_stratagems.license.unknown_stratagem", stratagemId.toString()),
                true
        ));
    }
}
