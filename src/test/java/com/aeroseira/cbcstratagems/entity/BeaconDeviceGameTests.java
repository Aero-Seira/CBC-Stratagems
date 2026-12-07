package com.aeroseira.cbcstratagems.entity;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.item.StratagemDeviceMode;
import com.aeroseira.cbcstratagems.registry.ModAttachments;
import com.aeroseira.cbcstratagems.registry.ModDataComponents;
import com.aeroseira.cbcstratagems.registry.ModItems;
import com.aeroseira.cbcstratagems.stratagem.StratagemEnvironment;
import com.aeroseira.cbcstratagems.stratagem.StratagemRegistry;
import com.aeroseira.cbcstratagems.stratagem.input.StratagemInputManager;
import com.aeroseira.cbcstratagems.AudioObserver;
import com.aeroseira.cbcstratagems.network.ClientboundStratagemUiSoundPacket;
import net.minecraft.server.level.ServerPlayer;
import com.mojang.authlib.GameProfile;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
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

    @GameTest(template = EMPTY, batch = "private_audio", skyAccess = true)
    public static void ownerOnlyBeaconAndStatusSounds(GameTestHelper test) throws ReflectiveOperationException {
        var level = test.getLevel();
        var pos = openPosition(test);
        var owner = player(level, pos);
        var bystander = player(level, pos);
        // Only register the UUID lookup for the marker. A GameTest mock login has no negotiated mod channels.
        var field = net.minecraft.server.players.PlayerList.class.getDeclaredField("playersByUUID");
        field.setAccessible(true);
        @SuppressWarnings("unchecked")
        var online = (java.util.Map<UUID, ServerPlayer>) field.get(level.getServer().getPlayerList());
        online.put(owner.getUUID(), owner);
        level.players().add(owner);
        level.players().add(bystander);
        var broadcasts = new java.util.ArrayList<ResourceLocation>();
        Consumer<net.neoforged.neoforge.event.PlayLevelSoundEvent.AtPosition> record = event ->
                broadcasts.add(event.getSound().value().getLocation());
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.PlayLevelSoundEvent.AtPosition.class, record);
        var received = new java.util.ArrayList<ClientboundStratagemUiSoundPacket>();
        var other = new java.util.ArrayList<ClientboundStratagemUiSoundPacket>();
        var originalBlock = level.getBlockState(pos);
        try {
            AudioObserver.capture(owner, payload -> {
                if (payload instanceof ClientboundStratagemUiSoundPacket cue) received.add(cue);
            });
            AudioObserver.capture(bystander, payload -> {
                if (payload instanceof ClientboundStratagemUiSoundPacket cue) other.add(cue);
            });
            owner.getData(ModAttachments.PLAYER_STRATAGEM_DATA).unlock(ID);
            var stack = arm(owner, ID);
            stack.use(level, owner, HAND);
            owner.releaseUsingItem();
            var beacon = level.getEntitiesOfClass(StratagemBeaconProjectile.class, owner.getBoundingBox().inflate(5),
                    orb -> orb.getOwner() == owner).getFirst();
            var thrown = new ClientboundStratagemUiSoundPacket(CBCStratagems.id("beacon_throw"), .8F);
            var landed = new ClientboundStratagemUiSoundPacket(CBCStratagems.id("beacon_land"), 1F);
            test.assertTrue(received.equals(List.of(thrown)), "throw cues " + received);
            level.setBlockAndUpdate(pos, Blocks.AMETHYST_BLOCK.defaultBlockState());
            for (int countdown : new int[]{28, 27}) {
                if (countdown == 27) beacon = new StratagemBeaconProjectile(level, owner, ID);
                received.clear();
                broadcasts.clear();
                beacon.onHit(new BlockHitResult(pos.getCenter(), Direction.NORTH, pos, false));
                test.assertTrue(received.isEmpty() && broadcasts.isEmpty(), "bounce sounded on amethyst");
                beacon.onHit(new BlockHitResult(pos.getCenter(), Direction.UP, pos, false));
                var marker = level.getEntitiesOfClass(StratagemMarkerEntity.class, owner.getBoundingBox().inflate(5),
                        entity -> !entity.isRemoved() && entity.belongsTo(owner.getUUID())).getFirst();
                var data = marker.saveWithoutId(new net.minecraft.nbt.CompoundTag());
                data.putInt("total_countdown_ticks", countdown);
                marker.load(data);
                marker.tick();
                marker.discard();
                test.assertTrue(received.equals(List.of(landed)) && broadcasts.isEmpty(),
                        "landing at " + countdown + " ticks: " + received + " world " + broadcasts);
            }
            received.clear();
            var nether = level.getServer().getLevel(Level.NETHER);
            var denied = new StratagemMarkerEntity(com.aeroseira.cbcstratagems.registry.ModEntityTypes.STRATAGEM_MARKER.get(), nether);
            denied.configure(ID, owner.getUUID(), pos.getCenter(), 0);
            denied.tick();
            test.assertTrue(received.equals(List.of(
                    new ClientboundStratagemUiSoundPacket(CBCStratagems.id("strike_denied"), .8F))), "owner cues " + received);
            test.assertTrue(received.stream().noneMatch(cue -> broadcasts.contains(cue.sound())), "world broadcasts " + broadcasts);
            test.assertTrue(other.isEmpty(), "bystander received " + other);
        } finally {
            level.setBlockAndUpdate(pos, originalBlock);
            online.remove(owner.getUUID());
            level.players().remove(bystander);
            level.players().remove(owner);
            NeoForge.EVENT_BUS.unregister(record);
        }
        test.succeed();
    }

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

        // GameTest advances ticks faster than wall time. Wait for the roof's actual
        // asynchronous light update, including when a prior terrain test filled the queue.
        var level = test.getLevel();
        var roof = pos.above(10);
        var original = level.getBlockState(roof);
        level.setBlockAndUpdate(roof, Blocks.STONE.defaultBlockState());
        try {
            var lighting = level.getChunkSource().getLightEngine();
            var updated = lighting.waitForPendingTasks(roof.getX() >> 4, roof.getZ() >> 4);
            level.getServer().managedBlock(() -> {
                lighting.tryScheduleUpdate();
                return updated.isDone();
            });
            updated.join();
            test.assertTrue(StratagemEnvironment.isBelowSurface(level, pos), "underground fixture has updated skylight");
            reject(test, player, ID);
        } finally {
            level.setBlockAndUpdate(roof, original);
        }
        test.succeed();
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
        // Exercise vanilla inbound slot handling and capture outgoing throw cues on the headless connection.
        var sounds = new java.util.ArrayList<ClientboundStratagemUiSoundPacket>();
        AudioObserver.capture(player, payload -> {
            if (payload instanceof ClientboundStratagemUiSoundPacket cue) sounds.add(cue);
        });
        var listener = player.connection;
        listener.handleSetCarriedItem(new ServerboundSetCarriedItemPacket(1));
        player.releaseUsingItem();
        test.assertTrue(!player.isUsingItem() && player.getMainHandItem().getUseAnimation() == UseAnim.NONE, "new slot idle");
        test.assertTrue(device.getUseAnimation() == UseAnim.BOW && beacons(player).isEmpty(), "stowed orb retained without throwing");
        listener.handleSetCarriedItem(new ServerboundSetCarriedItemPacket(0));
        startCharge(test, player);
        player.releaseUsingItem();
        assertReset(test, player, device);
        var thrown = beacons(player);
        test.assertTrue(thrown.size() == 1 && sounds.equals(List.of(
                new ClientboundStratagemUiSoundPacket(CBCStratagems.id("beacon_throw"), .8f))),
                "stowed orb can be drawn again with a single throw cue");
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

    private static ItemStack arm(ServerPlayer player, ResourceLocation id) {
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
