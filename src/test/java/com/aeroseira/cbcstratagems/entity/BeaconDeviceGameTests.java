package com.aeroseira.cbcstratagems.entity;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.item.StratagemDeviceMode;
import com.aeroseira.cbcstratagems.registry.ModAttachments;
import com.aeroseira.cbcstratagems.registry.ModDataComponents;
import com.aeroseira.cbcstratagems.registry.ModItems;
import com.aeroseira.cbcstratagems.stratagem.StratagemEnvironment;
import com.aeroseira.cbcstratagems.stratagem.StratagemRegistry;
import com.aeroseira.cbcstratagems.stratagem.input.StratagemInputManager;
import com.mojang.authlib.GameProfile;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("minecraft")
@PrefixGameTestTemplate(false)
public class BeaconDeviceGameTests {
    private static final String EMPTY = "bastion/mobs/empty";
    private static final ResourceLocation ID = CBCStratagems.id("debug_test");
    private static final InteractionHand HAND = InteractionHand.MAIN_HAND;

    @GameTest(template = EMPTY)
    public static void chargeControlsReleaseSpeed(GameTestHelper test) {
        var player = player(test.getLevel(), openPosition(test));
        player.getData(ModAttachments.PLAYER_STRATAGEM_DATA).unlock(ID);
        player.setItemInHand(InteractionHand.OFF_HAND, ModItems.STRATAGEM_LICENSE.toStack());
        int[] ticks = {0, 10, 20, 40};
        double[] expected = {0.60, 1.1625, 1.95, 1.95};
        double previous = 0;
        for (int i = 0; i < ticks.length; i++) {
            ItemStack device = arm(player, ID);
            startCharge(test, player);
            for (int tick = 0; tick < ticks[i]; tick++) {
                player.doTick();
            }
            test.assertTrue(player.getTicksUsingItem() == ticks[i], "held for " + ticks[i] + " ticks");
            player.releaseUsingItem();
            assertReset(test, player, device);
            var thrown = beacons(player);
            test.assertTrue(thrown.size() == 1, "one projectile on release at " + ticks[i]);
            var orb = thrown.getFirst();
            double speed = orb.getDeltaMovement().length();
            test.assertTrue(Math.abs(speed - expected[i]) < 0.06, "speed at " + ticks[i] + " ticks: " + speed);
            test.assertTrue(i == 3 || speed > previous, "quick < mid < full");
            test.assertTrue(orb.getItem().getUseAnimation() == UseAnim.BOW
                    && ID.equals(orb.getItem().get(ModDataComponents.SELECTED_STRATAGEM)), "in-flight armed orb");
            previous = speed;
            orb.discard();
        }
        test.succeed();
    }

    @GameTest(template = EMPTY)
    public static void rejectedReleaseDisarms(GameTestHelper test) {
        BlockPos pos = openPosition(test);
        var player = player(test.getLevel(), pos);
        reject(test, player, null);
        reject(test, player, CBCStratagems.id("unknown"));
        reject(test, player, ID); // Known but still locked.
        var data = player.getData(ModAttachments.PLAYER_STRATAGEM_DATA);
        data.unlock(ID);
        data.startCooldown(ID, test.getLevel().getGameTime() + 200);
        reject(test, player, ID);
        data.clearCooldowns();

        var nether = player(test.getLevel().getServer().getLevel(Level.NETHER), pos);
        nether.getData(ModAttachments.PLAYER_STRATAGEM_DATA).unlock(ID);
        reject(test, nether, ID);

        // The flat GameTest world is only a few blocks deep. Give its skylight engine time to update.
        var roof = pos.above(10);
        var original = test.getLevel().getBlockState(roof);
        test.getLevel().setBlockAndUpdate(roof, Blocks.STONE.defaultBlockState());
        test.startSequence().thenWaitUntil(() -> test.assertTrue(
                StratagemEnvironment.isBelowSurface(test.getLevel(), pos), "underground fixture has updated skylight"))
                .thenExecute(() -> {
                    try {
                        reject(test, player, ID);
                    } finally {
                        test.getLevel().setBlockAndUpdate(roof, original);
                    }
                }).thenSucceed();
    }

    @GameTest(template = EMPTY)
    public static void canceledSpawnDisarms(GameTestHelper test) {
        var player = player(test.getLevel(), openPosition(test));
        player.getData(ModAttachments.PLAYER_STRATAGEM_DATA).unlock(ID);
        var attempted = new AtomicBoolean();
        Consumer<EntityJoinLevelEvent> veto = event -> {
            if (event.getEntity() instanceof StratagemBeaconProjectile orb && orb.getOwner() == player) {
                attempted.set(true);
                event.setCanceled(true);
            }
        };
        NeoForge.EVENT_BUS.addListener(EntityJoinLevelEvent.class, veto);
        try {
            reject(test, player, ID);
            test.assertTrue(attempted.get(), "valid release reached the spawn hook");
        } finally {
            NeoForge.EVENT_BUS.unregister(veto);
        }
        test.succeed();
    }

    @GameTest(template = EMPTY)
    public static void callerReleaseAndCompletion(GameTestHelper test) {
        var player = player(test.getLevel(), openPosition(test));
        player.getData(ModAttachments.PLAYER_STRATAGEM_DATA).unlock(ID);
        ItemStack device = ModItems.STRATAGEM_DEVICE.toStack();
        player.setItemInHand(HAND, device);
        var code = StratagemRegistry.get(ID).orElseThrow().command();
        device.use(player.level(), player, HAND);
        test.assertTrue(!player.isUsingItem() && device.getUseAnimation() == UseAnim.NONE, "caller opens without charging");
        device.releaseUsing(player.level(), player, 0);
        for (int i = 0; i < code.size(); i++) {
            StratagemInputManager.handleInput(player, code.get(i), i);
        }
        test.assertTrue(!device.has(ModDataComponents.SELECTED_STRATAGEM) && beacons(player).isEmpty(), "release canceled caller session");
        device.use(player.level(), player, HAND);
        for (int i = 0; i < code.size(); i++) {
            StratagemInputManager.handleInput(player, code.get(i), i);
        }
        test.assertTrue(ID.equals(device.get(ModDataComponents.SELECTED_STRATAGEM)), "new caller session armed the orb");
        test.assertTrue(!StratagemInputManager.start(player), "armed devices reject caller control packets");
        player.releaseUsingItem(); // The original caller press has no active vanilla use to release.
        test.assertTrue(device.getUseAnimation() == UseAnim.BOW && beacons(player).isEmpty(), "completion did not throw");
        test.succeed();
    }

    @GameTest(template = EMPTY)
    public static void switchingSlotsCancelsCharge(GameTestHelper test) {
        var player = player(test.getLevel(), openPosition(test));
        player.getData(ModAttachments.PLAYER_STRATAGEM_DATA).unlock(ID);
        ItemStack device = arm(player, ID);
        player.getInventory().setItem(1, ModItems.STRATAGEM_DEVICE.toStack());
        startCharge(test, player);
        // FakePlayer's listener ignores slot packets. Exercise the vanilla listener on its dummy connection.
        var listener = new ServerGamePacketListenerImpl(player.getServer(), player.connection.getConnection(), player,
                CommonListenerCookie.createInitial(player.getGameProfile(), false));
        listener.handleSetCarriedItem(new ServerboundSetCarriedItemPacket(1));
        player.releaseUsingItem();
        test.assertTrue(!player.isUsingItem() && player.getMainHandItem().getUseAnimation() == UseAnim.NONE, "new slot idle");
        test.assertTrue(device.getUseAnimation() == UseAnim.BOW && beacons(player).isEmpty(), "stowed orb retained without throwing");
        listener.handleSetCarriedItem(new ServerboundSetCarriedItemPacket(0));
        startCharge(test, player);
        player.releaseUsingItem();
        assertReset(test, player, device);
        var thrown = beacons(player);
        test.assertTrue(thrown.size() == 1, "stowed orb can be drawn again");
        thrown.getFirst().discard();
        test.succeed();
    }

    private static BlockPos openPosition(GameTestHelper test) {
        var origin = test.absolutePos(BlockPos.ZERO);
        // Other GameTest structures can extend above a nominally empty fixture.
        return test.getLevel().getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, origin)
                .above(3);
    }

    private static FakePlayer player(ServerLevel level, BlockPos pos) {
        var player = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "BeaconTester"));
        player.setNoGravity(true);
        player.setPos(Vec3.atBottomCenterOf(pos));
        return player;
    }

    private static ItemStack arm(FakePlayer player, ResourceLocation id) {
        ItemStack device = ModItems.STRATAGEM_DEVICE.toStack();
        device.set(ModDataComponents.DEVICE_MODE, StratagemDeviceMode.BEACON);
        if (id != null) {
            device.set(ModDataComponents.SELECTED_STRATAGEM, id);
        }
        player.setItemInHand(HAND, device);
        return device;
    }

    private static void startCharge(GameTestHelper test, FakePlayer player) {
        ItemStack device = player.getMainHandItem();
        player.gameMode.useItem(player, player.level(), device, HAND);
        test.assertTrue(player.isUsingItem() && player.getUseItem() == device && device.getUseAnimation() == UseAnim.BOW,
                "right-click starts the bow draw");
        test.assertTrue(beacons(player).isEmpty(), "no projectile before release");
    }

    private static void reject(GameTestHelper test, FakePlayer player, ResourceLocation id) {
        ItemStack device = arm(player, id);
        startCharge(test, player);
        player.releaseUsingItem();
        assertReset(test, player, device);
        test.assertTrue(beacons(player).isEmpty(), "denied release spawned no beacon for " + id);
    }

    private static void assertReset(GameTestHelper test, FakePlayer player, ItemStack device) {
        test.assertTrue(!player.isUsingItem() && player.getMainHandItem() == device
                && device.get(ModDataComponents.DEVICE_MODE) == StratagemDeviceMode.CALLER
                && !device.has(ModDataComponents.SELECTED_STRATAGEM), "released device reset in place");
    }

    private static List<StratagemBeaconProjectile> beacons(FakePlayer player) {
        return player.serverLevel().getEntitiesOfClass(StratagemBeaconProjectile.class,
                player.getBoundingBox().inflate(4), orb -> orb.getOwner() == player);
    }
}
