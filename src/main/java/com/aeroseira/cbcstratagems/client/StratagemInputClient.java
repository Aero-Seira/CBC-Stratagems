package com.aeroseira.cbcstratagems.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.aeroseira.cbcstratagems.item.StratagemDeviceItem;
import com.aeroseira.cbcstratagems.network.ServerboundStratagemInputControlPacket;
import com.aeroseira.cbcstratagems.network.ServerboundStratagemInputPacket;
import com.aeroseira.cbcstratagems.registry.ModItems;
import com.aeroseira.cbcstratagems.registry.ModSoundEvents;
import com.aeroseira.cbcstratagems.network.ClientboundStratagemInputStatePacket;
import com.aeroseira.cbcstratagems.stratagem.StratagemCommand;
import com.aeroseira.cbcstratagems.stratagem.input.StratagemInputFeedback;
import com.aeroseira.cbcstratagems.stratagem.input.StratagemInputStatus;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.network.PacketDistributor;

public final class StratagemInputClient {
    private static final StratagemInputOverlay OVERLAY = new StratagemInputOverlay();
    private static boolean controlActive;
    private static boolean completedUntilRelease;
    private static boolean inputBlockedUntilRelease;
    private static int heldSlot = -1;
    private static boolean rawUpDown;
    private static boolean rawDownDown;
    private static boolean rawLeftDown;
    private static boolean rawRightDown;
    private static boolean wasUpDown;
    private static boolean wasDownDown;
    private static boolean wasLeftDown;
    private static boolean wasRightDown;
    private static int inputSequence;

    private StratagemInputClient() {
    }

    public static void onClientTickPre(ClientTickEvent.Pre event) {
        Minecraft minecraft = Minecraft.getInstance();
        captureRawMovementKeys(minecraft);
        updateInputLifecycle(minecraft);
        if (StratagemClientState.isInputActive()) {
            suppressMovementKeys(minecraft);
        }
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        StratagemClientState.tickInputFeedback();
        updateInputLifecycle(minecraft);

        if (minecraft.player == null || minecraft.screen != null || !StratagemClientState.isInputActive()) {
            restoreMovementKeys(minecraft);
            rememberKeyStates(minecraft);
            return;
        }
        if (StratagemClientState.isInputBlocked()) {
            rememberKeyStates(minecraft);
            return;
        }

        sendOnRisingEdge(StratagemCommand.UP, rawUpDown, wasUpDown);
        sendOnRisingEdge(StratagemCommand.DOWN, rawDownDown, wasDownDown);
        sendOnRisingEdge(StratagemCommand.LEFT, rawLeftDown, wasLeftDown);
        sendOnRisingEdge(StratagemCommand.RIGHT, rawRightDown, wasRightDown);
        rememberKeyStates(minecraft);
    }

    private static void updateInputLifecycle(Minecraft minecraft) {
        if (minecraft.player == null || !minecraft.options.keyUse.isDown()) {
            closeInput(minecraft.player != null);
            completedUntilRelease = false;
            inputBlockedUntilRelease = false;
            heldSlot = -1;
            return;
        }

        int slot = minecraft.player.getInventory().selected;
        if (heldSlot >= 0 && heldSlot != slot) {
            inputBlockedUntilRelease = true;
            if (minecraft.player.getUseItem().is(ModItems.STRATAGEM_DEVICE.get())) {
                minecraft.player.stopUsingItem();
            }
            closeInput(true);
            return;
        }
        if (minecraft.screen != null || !isStratagemDeviceHeld(minecraft)) {
            if (heldSlot >= 0) {
                inputBlockedUntilRelease = true;
            }
            closeInput(true);
            return;
        }
        heldSlot = slot;
        if (StratagemDeviceItem.isBeacon(minecraft.player.getMainHandItem())) {
            // The authoritative completion packet carries the accepted final prefix length.
            return;
        }
        if (!isCallerDeviceHeld(minecraft)) {
            closeInput(true);
            return;
        }
        if (completedUntilRelease || inputBlockedUntilRelease) {
            return;
        }
        if (!controlActive) {
            controlActive = true;
            OVERLAY.reset();
            play(ModSoundEvents.UI_OPEN.get());
            if (isLocalCallerBlocked(minecraft)) {
                play(ModSoundEvents.INPUT_FAILED.get());
                StratagemClientState.beginLocalBlockedInput(Component.translatable("message.cbc_stratagems.input.no_sky"));
            } else {
                StratagemClientState.beginLocalInput();
            }
            inputSequence = 0;
            PacketDistributor.sendToServer(new ServerboundStratagemInputControlPacket(true));
        }

        if (controlActive && !StratagemClientState.isInputActive()) {
            StratagemClientState.beginLocalInput();
            inputSequence = 0;
            PacketDistributor.sendToServer(new ServerboundStratagemInputControlPacket(true));
        }
    }

    public static void onInteractionKeyMapping(InputEvent.InteractionKeyMappingTriggered event) {
        if (!event.isUseItem() || event.getHand() != InteractionHand.MAIN_HAND) {
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.screen != null) {
            return;
        }

        if (!isStratagemDeviceHeld(minecraft)) {
            return;
        }
        if (heldSlot < 0) {
            heldSlot = minecraft.player.getInventory().selected;
        }
        if (heldSlot != minecraft.player.getInventory().selected || completedUntilRelease || inputBlockedUntilRelease
                || controlActive || isCallerDeviceHeld(minecraft)) {
            event.setSwingHand(false);
            event.setCanceled(true);
        }
    }

    public static void onMovementInput(MovementInputUpdateEvent event) {
        if (!StratagemClientState.isInputActive()) {
            return;
        }

        event.getInput().up = false;
        event.getInput().down = false;
        event.getInput().left = false;
        event.getInput().right = false;
        event.getInput().forwardImpulse = 0.0F;
        event.getInput().leftImpulse = 0.0F;
    }

    public static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
        if (canShowOverlay(Minecraft.getInstance())
                && OVERLAY.scroll(event.getScrollDeltaY())) {
            event.setCanceled(true);
        }
    }

    public static void onRenderGui(RenderGuiEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level != null && !minecraft.options.hideGui && canShowOverlay(minecraft)) {
            OVERLAY.render(event.getGuiGraphics(), minecraft.font, minecraft.level.getGameTime());
        }
    }

    private static boolean canShowOverlay(Minecraft minecraft) {
        return controlActive && minecraft.screen == null && isCallerDeviceHeld(minecraft)
                && heldSlot == minecraft.player.getInventory().selected && StratagemClientState.shouldRenderInputOverlay();
    }

    public static void receiveInputState(ClientboundStratagemInputStatePacket packet) {
        if (!controlActive) {
            return;
        }
        if (packet.status() == StratagemInputStatus.COMPLETE) {
            playStep(packet.input().size());
            finishInput();
            return;
        }
        boolean alreadyBlocked = StratagemClientState.isInputBlocked();
        StratagemClientState.replaceInputState(packet);
        if (packet.status() == StratagemInputStatus.FAILED) {
            inputBlockedUntilRelease = true;
        }
        if (packet.status() == StratagemInputStatus.FAILED || packet.feedback() == StratagemInputFeedback.ERROR
                || packet.feedback() == StratagemInputFeedback.COOLDOWN
                || packet.feedback() == StratagemInputFeedback.BLOCKED && !alreadyBlocked) {
            play(ModSoundEvents.INPUT_FAILED.get());
        } else if (packet.status() == StratagemInputStatus.ACTIVE && packet.feedback() == StratagemInputFeedback.NONE) {
            playStep(packet.input().size());
        }
    }

    private static void playStep(int size) {
        if (size > 0) play(ModSoundEvents.INPUT_STEPS.get(Math.min(size, 8) - 1).get());
    }

    private static void play(SoundEvent sound) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(sound, 1.0F));
    }

    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        closeInput(false);
        StratagemClientState.replaceDefinitions(List.of());
        StratagemClientState.replacePlayerData(List.of(), List.of(), false);
        completedUntilRelease = false;
        inputBlockedUntilRelease = false;
        heldSlot = -1;
        wasUpDown = false;
        wasDownDown = false;
        wasLeftDown = false;
        wasRightDown = false;
        inputSequence = 0;
    }

    private static void closeInput(boolean notifyServer) {
        if (!controlActive) {
            return;
        }
        if (notifyServer) {
            PacketDistributor.sendToServer(new ServerboundStratagemInputControlPacket(false));
            play(ModSoundEvents.UI_CLOSE.get());
        }
        controlActive = false;
        StratagemClientState.clearInputState();
    }

    private static void finishInput() {
        completedUntilRelease = true;
        closeInput(false);
        play(ModSoundEvents.INPUT_COMPLETE.get());
    }

    private static void sendOnRisingEdge(StratagemCommand command, boolean isDown, boolean wasDown) {
        if (isDown && !wasDown) {
            StratagemClientState.clearTransientInputFeedback();
            PacketDistributor.sendToServer(new ServerboundStratagemInputPacket(command, inputSequence++));
        }
    }

    private static void rememberKeyStates(Minecraft minecraft) {
        if (minecraft.options == null) {
            wasUpDown = false;
            wasDownDown = false;
            wasLeftDown = false;
            wasRightDown = false;
            return;
        }

        wasUpDown = rawUpDown;
        wasDownDown = rawDownDown;
        wasLeftDown = rawLeftDown;
        wasRightDown = rawRightDown;
    }

    private static void captureRawMovementKeys(Minecraft minecraft) {
        if (minecraft.options == null || minecraft.getWindow() == null) {
            rawUpDown = false;
            rawDownDown = false;
            rawLeftDown = false;
            rawRightDown = false;
            return;
        }

        long window = minecraft.getWindow().getWindow();
        rawUpDown = isPhysicallyDown(window, minecraft.options.keyUp);
        rawDownDown = isPhysicallyDown(window, minecraft.options.keyDown);
        rawLeftDown = isPhysicallyDown(window, minecraft.options.keyLeft);
        rawRightDown = isPhysicallyDown(window, minecraft.options.keyRight);
    }

    private static boolean isPhysicallyDown(long window, KeyMapping keyMapping) {
        InputConstants.Key key = keyMapping.getKey();
        return switch (key.getType()) {
            case KEYSYM -> key.getValue() != InputConstants.UNKNOWN.getValue() && InputConstants.isKeyDown(window, key.getValue());
            case MOUSE -> keyMapping.isDown();
            case SCANCODE -> keyMapping.isDown();
        };
    }

    private static void suppressMovementKeys(Minecraft minecraft) {
        if (minecraft.options == null) {
            return;
        }

        minecraft.options.keyUp.setDown(false);
        minecraft.options.keyDown.setDown(false);
        minecraft.options.keyLeft.setDown(false);
        minecraft.options.keyRight.setDown(false);
    }

    private static void restoreMovementKeys(Minecraft minecraft) {
        if (minecraft.options == null) {
            return;
        }

        minecraft.options.keyUp.setDown(rawUpDown);
        minecraft.options.keyDown.setDown(rawDownDown);
        minecraft.options.keyLeft.setDown(rawLeftDown);
        minecraft.options.keyRight.setDown(rawRightDown);
    }

    private static boolean isCallerDeviceHeld(Minecraft minecraft) {
        if (minecraft.player == null) {
            return false;
        }
        ItemStack mainHand = minecraft.player.getMainHandItem();
        if (!mainHand.is(ModItems.STRATAGEM_DEVICE.get())) {
            return false;
        }
        if (minecraft.player.getOffhandItem().is(ModItems.STRATAGEM_LICENSE.get())) {
            return false;
        }
        return !StratagemDeviceItem.isBeacon(mainHand);
    }

    private static boolean isStratagemDeviceHeld(Minecraft minecraft) {
        return minecraft.player != null && minecraft.player.getMainHandItem().is(ModItems.STRATAGEM_DEVICE.get());
    }

    private static boolean isLocalCallerBlocked(Minecraft minecraft) {
        if (minecraft.player == null) {
            return false;
        }

        if (minecraft.player.level().dimensionType().hasCeiling()) {
            return true;
        }

        int surfaceY = minecraft.player.level().getHeight(
                Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                minecraft.player.blockPosition().getX(),
                minecraft.player.blockPosition().getZ()
        );
        return !minecraft.player.level().canSeeSky(minecraft.player.blockPosition())
                && surfaceY - minecraft.player.blockPosition().getY() > 8;
    }
}
