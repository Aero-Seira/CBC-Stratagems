package com.aeroseira.cbcstratagems.compat.cbc;

import static com.aeroseira.cbcstratagems.destruction.NuclearDestructionGameTests.succeedWhenIdle;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.destruction.StrikeDestructionEvent;
import com.aeroseira.cbcstratagems.destruction.StrikeDestructionManager;
import com.aeroseira.cbcstratagems.registry.ModConfigs;
import com.aeroseira.cbcstratagems.network.ClientboundStratagemImpactFxPacket;
import com.aeroseira.cbcstratagems.destruction.NuclearDestructionGameTests;
import com.aeroseira.cbcstratagems.stratagem.ProjectileAudio;
import com.aeroseira.cbcstratagems.AudioObserver;
import com.aeroseira.cbcstratagems.network.ClientboundStratagemWorldSoundPacket;
import com.aeroseira.cbcstratagems.stratagem.WorldSoundCurve;
import com.aeroseira.cbcstratagems.stratagem.StratagemLaunchSpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemProjectileStackSpec;
import com.aeroseira.cbcstratagems.stratagem.StrikeImpactVfxPreset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import rbasamoyai.createbigcannons.CBCTags;
import rbasamoyai.createbigcannons.config.CBCConfigs;
import rbasamoyai.createbigcannons.index.CBCDataComponents;
import rbasamoyai.createbigcannons.index.CBCItems;
import rbasamoyai.createbigcannons.munitions.FuzedProjectileBlockItem;
import rbasamoyai.createbigcannons.munitions.ShellExplosion;
import rbasamoyai.createbigcannons.munitions.big_cannon.FuzedBigCannonProjectile;
import rbasamoyai.createbigcannons.munitions.big_cannon.he_shell.HEShellProjectile;
import rbasamoyai.ritchiesprojectilelib.RPLTags;

@GameTestHolder("minecraft")
@PrefixGameTestTemplate(false)
public class DestructionBridgeGameTests {
    @GameTest(template = "bastion/mobs/empty", batch = "shell_audio", skyAccess = true)
    public static void delayedContactAndNativeDetonationAudio(GameTestHelper test) {
        var level = test.getLevel();
        var base = test.absolutePos(BlockPos.ZERO).above(30);
        level.setBlockAndUpdate(base, Blocks.BEDROCK.defaultBlockState());
        var at = base.above(2).getCenter();
        var impact = CBCStratagems.id("eagle_500kg_impact");
        var fuse = CBCStratagems.id("eagle_500kg_fuse");
        var blast = CBCStratagems.id("impact_railcannon");
        var spec = com.aeroseira.cbcstratagems.stratagem.StratagemLaunchSpec.DEFAULT
                .withBallistics(Optional.of(0f), Optional.of(0f), Optional.empty())
                .withImpactSound(Optional.of(impact)).withExplosionSound(Optional.of(blast));
        var shot = launch(test, timedSpec(ResourceLocation.parse("createbigcannons:he_shell")), at, null);
        ((CbcLaunchModifiers)shot).cbcStratagems$apply(spec);
        var delayed = CBCItems.DELAYED_IMPACT_FUZE.asStack();
        // Make CBC activation deterministic for this fixture while using its actual timer and ground linger.
        delayed.set(CBCDataComponents.ACTIVATED, true);
        delayed.set(CBCDataComponents.FUZE_TIMER, 24);
        shot.setFuze(delayed);
        var sounds = new java.util.LinkedHashMap<ResourceLocation, List<Long>>();
        Consumer<ClientboundStratagemWorldSoundPacket> listen = event -> {
            if (event.pos().distanceToSqr(at) < 16) {
                var id = event.sound();
                test.assertTrue(event.profile() == (id.equals(blast) ? WorldSoundCurve.HEAVY : WorldSoundCurve.IMPACT), "detonation and contact profiles");
                sounds.computeIfAbsent(id, ignored -> new ArrayList<>()).add(level.getGameTime());
            }
        };
        var observer = new AudioObserver(level, at, listen);
        test.runAfterDelay(30, () -> {
            observer.close();
            for (var id : List.of(impact, fuse, blast))
                test.assertTrue(sounds.getOrDefault(id, List.of()).size() == 1, "one " + id + " in " + sounds);
            test.assertTrue(sounds.get(fuse).getFirst() - sounds.get(impact).getFirst() == 6
                    && sounds.get(blast).getFirst() > sounds.get(fuse).getFirst(), "CBC contact, six-tick click, then detonation");
            test.succeed();
        });
    }

    @GameTest(template = "bastion/mobs/empty", skyAccess = true, batch = "hellbomb_audio", timeoutTicks = 400)
    public static void delayedHellbombDefaultAudio(GameTestHelper test) {
        var level = test.getLevel();
        var floor = test.absolutePos(BlockPos.ZERO).atY(level.getMaxBuildHeight() - 8);
        var previous = level.getBlockState(floor);
        level.setBlockAndUpdate(floor, Blocks.BEDROCK.defaultBlockState());
        var at = floor.above(2).getCenter();
        var shot = launch(test, timedSpec(CBCStratagems.id("fission_shell")), at, null);
        var fuze = CBCItems.DELAYED_IMPACT_FUZE.asStack();
        fuze.set(CBCDataComponents.ACTIVATED, true);
        fuze.set(CBCDataComponents.FUZE_TIMER, 24);
        shot.setFuze(fuze);
        long start = level.getGameTime();
        var armed = new ArrayList<Long>();
        var clicks = new ArrayList<Long>();
        Consumer<ClientboundStratagemWorldSoundPacket> listen = event -> {
            if (event.pos().distanceToSqr(at) >= 16) return;
            var sound = event.sound();
            if (sound.equals(CBCStratagems.id("hellbomb_impact"))) armed.add(level.getGameTime());
            if (sound.equals(CBCStratagems.id("eagle_500kg_fuse"))) clicks.add(level.getGameTime());
        };
        var observer = new AudioObserver(level, at, listen);
        test.runAfterDelay(30, () -> {
            observer.close();
            level.setBlockAndUpdate(floor, previous);
            test.assertTrue(armed.size() == 1 && clicks.isEmpty(), "Hellbomb contacts " + armed + ", 500kg clicks " + clicks);
            // The client selects the blast voice on wave arrival using this same detonation packet.
            var impacts = NuclearDestructionGameTests.replayImpactAt(level, floor).stream()
                    .filter(ClientboundStratagemImpactFxPacket.class::isInstance)
                    .map(ClientboundStratagemImpactFxPacket.class::cast)
                    .filter(fx -> fx.emissionTick() >= start && at.distanceToSqr(fx.x(), fx.y(), fx.z()) < 16)
                    .toList();
            test.assertTrue(shot.isRemoved() && impacts.size() == 1, "one completed Hellbomb detonation");
            var fx = impacts.getFirst();
            test.assertTrue(fx.preset() == StrikeImpactVfxPreset.FISSION && fx.emissionTick() > armed.getFirst()
                    && fx.explosionSound().isEmpty()
                    && ProjectileAudio.arrivalSound(fx.preset(), fx.explosionSound()).getLocation()
                            .equals(CBCStratagems.id("impact_fission")), "delayed default fission blast");
            succeedWhenIdle(test);
        });
    }

    @GameTest(template = "cbc_stratagems/destruction_arena", skyAccess = true, batch = "strike_weathering")
    public static void craterWeatheringHonorsRulesClaimsAndGravity(GameTestHelper test) {
        var level = test.getLevel();
        var anchor = test.absolutePos(new BlockPos(50, 30, 35));
        var origin = new BlockPos((anchor.getX() & ~15) + 15, anchor.getY(), anchor.getZ());
        var center = origin.getCenter();
        var pad = BlockPos.betweenClosed(origin.offset(-10, -10, -10), origin.offset(10, 10, 10));
        var setting = CBCConfigs.server().munitions.projectilesChangeSurroundings;
        boolean previous = setting.get();
        var unsupported = new ArrayList<BlockPos>();
        Consumer<ExplosionEvent.Detonate> claim = event -> {
            if (event.getLevel() == level && event.getExplosion().center().equals(center))
                event.getAffectedBlocks().removeIf(p -> p.getX() > origin.getX());
        };
        NeoForge.EVENT_BUS.addListener(ExplosionEvent.Detonate.class, claim);
        try {
            for (boolean enabled : List.of(false, true)) {
                setting.set(enabled);
                for (var p : pad) level.setBlock(p, Blocks.POLISHED_BASALT.defaultBlockState(),
                        Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                StrikeDestructionManager.trigger(level, center, StrikeImpactVfxPreset.HEAVY, null, null);
                test.assertTrue(level.isEmptyBlock(origin), "excavation ran with CBC setting " + enabled);
                for (var p : pad) {
                    var state = level.getBlockState(p);
                    test.assertTrue(!state.is(Blocks.CLAY), "CBC transformation repeated at " + p);
                    if (p.getX() > origin.getX() || (!enabled && !state.isAir())) {
                        test.assertTrue(state.is(Blocks.POLISHED_BASALT), "unexpected edit at " + p);
                    } else if (state.is(Blocks.GRAVEL) && level.isEmptyBlock(p.below())) {
                        test.assertTrue(level.getBlockTicks().hasScheduledTick(p, Blocks.GRAVEL), "gravel awaits gravity");
                        unsupported.add(p.immutable());
                    }
                }
            }
        } finally {
            setting.set(previous);
            NeoForge.EVENT_BUS.unregister(claim);
        }
        test.assertTrue(!unsupported.isEmpty(), "test datapack converted the exposed cavity ceiling to gravel");
        test.runAfterDelay(5, () -> {
            test.assertTrue(unsupported.stream().anyMatch(level::isEmptyBlock), "loose ceiling gravel fell");
            test.succeed();
        });
    }

    @GameTest(template = "bastion/mobs/empty", batch = "strike_shells", timeoutTicks = 300)
    public static void dedicatedShellFuzesAndPresets(GameTestHelper test) {
        var level = test.getLevel();
        var stand = test.absolutePos(BlockPos.ZERO).above(60);
        var owner = test.makeMockPlayer(GameType.CREATIVE);
        var strikes = new ArrayList<StrikeDestructionEvent>();
        Consumer<StrikeDestructionEvent> listener = strikes::add;
        NeoForge.EVENT_BUS.addListener(StrikeDestructionEvent.class, listener);
        double scale = ModConfigs.destructionRadiusMultiplier();
        try {
            ModConfigs.DESTRUCTION_RADIUS_MULTIPLIER.set(.25);
            verifyShell(test, "heavy_he_shell", StrikeImpactVfxPreset.HEAVY, stand, owner, strikes);
            verifyShell(test, "super_heavy_bomb", StrikeImpactVfxPreset.SUPER_HEAVY, stand, owner, strikes);
            verifyShell(test, "fission_shell", StrikeImpactVfxPreset.FISSION, stand, owner, strikes);
            verifyShell(test, "fusion_shell", StrikeImpactVfxPreset.FUSION, stand, owner, strikes);
            verifyShell(test, "cluster_bomb", StrikeImpactVfxPreset.CLUSTER, stand, owner, strikes);
            verifyShell(test, "airburst_shell", StrikeImpactVfxPreset.AIRBURST, stand, owner, strikes);
            verifyShell(test, "railcannon_apfsds", StrikeImpactVfxPreset.RAILCANNON, stand, owner, strikes);
        } finally {
            ModConfigs.DESTRUCTION_RADIUS_MULTIPLIER.set(scale);
            level.removeBlock(stand, false);
            NeoForge.EVENT_BUS.unregister(listener);
        }
        succeedWhenIdle(test);
    }

    @GameTest(template = "cbc_stratagems/destruction_arena", skyAccess = true, batch = "shell_first_face", timeoutTicks = 400)
    public static void dedicatedShellFirstFace(GameTestHelper test) throws ReflectiveOperationException {
        BlockImpactChecks.stoppedShellBlockCallbackAndPacket(test);
        BlockImpactChecks.fastRoundReachesImpactChunkWatcher(test);
        var level = test.getLevel();
        var wall = test.absolutePos(new BlockPos(55, 45, 36));
        var spawn = wall.above(4).getCenter();
        var strikes = new ArrayList<Vec3>();
        var intact = new ArrayList<Boolean>();
        Consumer<StrikeDestructionEvent> listener = event -> {
            strikes.add(event.center());
            intact.add(!level.isEmptyBlock(wall));
        };
        NeoForge.EVENT_BUS.addListener(StrikeDestructionEvent.class, listener);
        double scale = ModConfigs.destructionRadiusMultiplier();
        try {
            ModConfigs.DESTRUCTION_RADIUS_MULTIPLIER.set(.25);
            for (String id : List.of("super_heavy_bomb", "fission_shell", "fusion_shell", "heavy_he_shell")) {
                var spec = new StratagemProjectileStackSpec(CBCStratagems.id(id), 1,
                        Optional.empty(), Optional.empty(), Optional.empty());
                for (var material : List.of(Blocks.GLASS, Blocks.DIRT, Blocks.OAK_PLANKS, Blocks.STONE)) {
                    boolean heavy = id.equals("heavy_he_shell");
                    if (heavy && material != Blocks.GLASS) continue;
                    level.setBlockAndUpdate(wall, material.defaultBlockState());
                    var shot = launch(test, heavy ? timedSpec(spec.id()) : spec, spawn, null);
                    try {
                        strikes.clear();
                        intact.clear();
                        shot.setDeltaMovement(0, -8, 0);
                        shot.tick();
                        if (heavy) {
                            test.assertTrue(level.isEmptyBlock(wall) && shot.getY() < wall.getY() && strikes.isEmpty(),
                                    "380 mm penetrated glass before its timed fuze");
                        } else {
                            test.assertTrue(strikes.size() == 1 && intact.getFirst()
                                    && strikes.getFirst().distanceTo(wall.getCenter().add(0, .5, 0)) < .001,
                                    id + " first face of " + material + " at " + strikes);
                            if (!shot.isRemoved()) shot.tick();
                            test.assertTrue(shot.isRemoved() && strikes.size() == 1, id + " consumed on impact");
                        }
                    } finally {
                        shot.discard();
                    }
                }
                if (!id.equals("heavy_he_shell")) {
                    level.setBlockAndUpdate(wall, Blocks.GLASS.defaultBlockState());
                    var shot = launch(test, timedSpec(spec.id()), spawn, null);
                    try {
                        ((CbcLaunchModifiers) shot).cbcStratagems$apply(StratagemLaunchSpec.DEFAULT
                                .withBallistics(Optional.of(4f), Optional.of(2f), Optional.empty()));
                        shot.setDeltaMovement(0, -8, 0);
                        strikes.clear();
                        shot.tick();
                        test.assertTrue(level.isEmptyBlock(wall) && shot.getY() < wall.getY() && strikes.isEmpty(), id + " editor penetration");
                    } finally {
                        shot.discard();
                    }
                }
            }
        } finally {
            NeoForge.EVENT_BUS.unregister(listener);
            ModConfigs.DESTRUCTION_RADIUS_MULTIPLIER.set(scale);
            level.removeBlock(wall, false);
        }
        succeedWhenIdle(test);
    }

    private static void verifyShell(GameTestHelper test, String path, StrikeImpactVfxPreset preset, BlockPos stand,
            Player owner, List<StrikeDestructionEvent> strikes) {
        var level = test.getLevel();
        var id = CBCStratagems.id(path);
        var item = BuiltInRegistries.ITEM.get(id);
        var block = (StrikeShellBlock) BuiltInRegistries.BLOCK.get(id);
        var type = BuiltInRegistries.ENTITY_TYPE.get(id);
        test.assertTrue(item instanceof FuzedProjectileBlockItem && block.asItem() == item
                && CbcProjectileCatalog.projectileItemIds().contains(id), "registered Editor item " + id);
        test.assertTrue(type == block.getAssociatedEntityType() && type.is(RPLTags.PRECISE_MOTION)
                && item.getDefaultInstance().is(CBCTags.CBCItemTags.BIG_CANNON_PROJECTILES), "CBC and RPL tags " + id);

        var state = block.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.EAST);
        level.setBlockAndUpdate(stand, state);
        var be = level.getBlockEntity(stand, CbcStrikeShells.FUZED_SHELL.get()).orElseThrow();
        test.assertTrue(be.getType().isValid(state) && block.getTicker(level, state, be.getType()) != null,
                "placed fuze block entity and ticker " + id);
        var nose = new BlockHitResult(stand.getCenter().add(.5, 0, 0), Direction.EAST, stand, false);
        block.useItemOn(CBCItems.TRACER_TIP.asStack(), state, level, stand, owner, InteractionHand.MAIN_HAND, nose);
        for (var fuzeId : CbcProjectileCatalog.fuzeItemIds()) {
            var fuzeItem = BuiltInRegistries.ITEM.get(fuzeId);
            block.useItemOn(new ItemStack(fuzeItem), state, level, stand, owner, InteractionHand.MAIN_HAND, nose);
            test.assertTrue(be.getFuze().is(fuzeItem) && be.getTracer().is(CBCItems.TRACER_TIP.get()),
                    "placed shell accepts " + fuzeId + " and tracer " + id);
            be.setFuze(ItemStack.EMPTY);
        }

        boolean airburst = preset == StrikeImpactVfxPreset.HEAVY || preset == StrikeImpactVfxPreset.AIRBURST;
        ItemStack fuze = airburst ? CBCItems.PROXIMITY_FUZE.asStack() : CBCItems.TIMED_FUZE.asStack();
        if (airburst) fuze.set(CBCDataComponents.DETONATION_DISTANCE, 8);
        else fuze.set(CBCDataComponents.FUZE_TIMER, 2);
        be.setFuze(fuze);
        var drop = Block.getDrops(state, level, stand, be).getFirst();
        var load = block.getHandloadingInfo(drop, BlockPos.ZERO, Direction.EAST, level.registryAccess());
        test.assertTrue(block.canBeLoaded(load.state(), Direction.Axis.X)
                && !block.canBeLoaded(load.state(), Direction.Axis.Z), "cannon axis " + id);
        var mounted = (StrikeShellProjectile) block.getProjectile(level, List.of(load));
        test.assertTrue(mounted.getType() == type && mounted.getTracer().is(CBCItems.TRACER_TIP.get())
                && ItemStack.matches(savedFuze(mounted), fuze), "cannon transfers fuze settings and tracer " + id);
        test.assertTrue(mounted.minimumChargePower() == 1 && mounted.canSquib()
                && mounted.getDamageProperties().entityDamage() == (preset == StrikeImpactVfxPreset.RAILCANNON ? 0 : 18), "loaded projectile properties " + id);
        test.assertTrue(mounted.getRenderedBlockState().is(block)
                && mounted.getRenderedBlockState().getValue(BlockStateProperties.FACING) == Direction.NORTH, "flight model " + id);
        level.setBlockAndUpdate(stand, Blocks.BEDROCK.defaultBlockState());
        Vec3 spawn = stand.above(24).getCenter();

        // A bare kinetic round still strikes on contact. The other six require a fuze.
        int before = strikes.size();
        var bare = block.getHandloadingInfo(item.getDefaultInstance(), BlockPos.ZERO, Direction.DOWN, level.registryAccess());
        var inert = (StrikeShellProjectile) block.getProjectile(level, List.of(bare));
        inert.setPos(stand.above(3).getCenter());
        inert.shoot(0, -1, 0, 2, 0);
        for (int i = 0; i < 6 && !inert.isRemoved(); i++) inert.tick();
        test.assertTrue(savedFuze(inert).isEmpty() && strikes.size() == before + (preset == StrikeImpactVfxPreset.RAILCANNON ? 1 : 0), "bare cannon round " + id);

        // The launcher supplies the default impact fuze only on its own copy.
        var defaultShot = launch(test, new StratagemProjectileStackSpec(id, 1, Optional.empty(), Optional.empty(), Optional.empty()), spawn, owner);
        test.assertTrue(savedFuze(defaultShot).is(CBCItems.IMPACT_FUZE.get()), "default stratagem fuze " + id);
        defaultShot.discard();

        before = strikes.size();
        FuzedBigCannonProjectile fired;
        if (airburst) {
            mounted.setPos(spawn);
            mounted.setOwner(owner);
            mounted.setChargePower(1);
            mounted.shoot(0, -1, 0, 1, 0);
            level.addFreshEntity(mounted);
            fired = mounted;
        } else {
            fired = launch(test, timedSpec(id), spawn, owner);
        }
        for (int i = 0; i < 40 && !fired.isRemoved(); i++) fired.tick();
        test.assertTrue(fired.isRemoved() && strikes.size() == before + 1, "one fuze detonation and CBC removal " + id);
        var event = strikes.getLast();
        test.assertTrue(event.preset() == preset && event.owner() == owner && event.level() == level, "strike payload " + id);
        if (airburst) test.assertTrue(event.center().y > stand.getY() + 2 && event.center().y < spawn.y - 5,
                "armed proximity fuze triggered in flight above the target");
    }

    private static ItemStack savedFuze(FuzedBigCannonProjectile shot) {
        return ItemStack.parseOptional(shot.registryAccess(), shot.saveWithoutId(new CompoundTag()).getCompound("Fuze"));
    }

    private static StratagemProjectileStackSpec timedSpec(ResourceLocation id) {
        var timed = new StratagemProjectileStackSpec.FuzeSpec(BuiltInRegistries.ITEM.getKey(CBCItems.TIMED_FUZE.get()),
                Optional.of(2), Optional.empty());
        return new StratagemProjectileStackSpec(id, 1, Optional.of(timed), Optional.empty(), Optional.empty());
    }

    private static FuzedBigCannonProjectile launch(GameTestHelper test, StratagemProjectileStackSpec spec, Vec3 spawn, Entity owner) {
        var level = test.getLevel();
        test.assertTrue(CbcProjectileLauncher.launch(level, spec, spawn, spawn.add(0, -16, 0), 1, 0, owner)
                == CbcProjectileLaunchResult.SUCCESS, "launcher accepted " + spec.id());
        var found = level.getEntitiesOfClass(FuzedBigCannonProjectile.class, AABB.ofSize(spawn, 2, 2, 2));
        test.assertTrue(found.size() == 1, "one shell at launch position");
        return found.getFirst();
    }

    @GameTest(template = "bastion/mobs/empty", batch = "native_he")
    public static void nativeHeUsesCbcExplosion(GameTestHelper test) {
        var level = test.getLevel();
        var spawn = test.absolutePos(BlockPos.ZERO).above(50).getCenter();
        var glass = BlockPos.containing(spawn).offset(1, -2, 0);
        level.setBlockAndUpdate(glass, Blocks.GLASS.defaultBlockState());
        var shot = launch(test, timedSpec(ResourceLocation.parse("createbigcannons:he_shell")), spawn, null);
        var blasts = new ArrayList<ExplosionEvent.Detonate>();
        var strikes = new ArrayList<StrikeDestructionEvent>();
        Consumer<ExplosionEvent.Detonate> blastListener = blasts::add;
        Consumer<StrikeDestructionEvent> strikeListener = strikes::add;
        NeoForge.EVENT_BUS.addListener(ExplosionEvent.Detonate.class, blastListener);
        NeoForge.EVENT_BUS.addListener(StrikeDestructionEvent.class, strikeListener);
        try {
            test.assertTrue(shot instanceof HEShellProjectile && ModConfigs.destructionEnabled(), "native HE with strike destruction enabled");
            shot.tick();
            test.assertTrue(blasts.isEmpty() && level.getBlockState(glass).is(Blocks.GLASS), "two-tick fuze armed");
            shot.tick();
            test.assertTrue(blasts.size() == 1 && blasts.getFirst().getExplosion() instanceof ShellExplosion blast
                    && blast.getDirectSourceEntity() == shot && level.isEmptyBlock(glass), "CBC shell explosion removed the glass witness");
            test.assertTrue(strikes.isEmpty(), "native HE scheduled no strike");
        } finally {
            shot.discard();
            level.removeBlock(glass, false);
            NeoForge.EVENT_BUS.unregister(blastListener);
            NeoForge.EVENT_BUS.unregister(strikeListener);
        }
        test.succeed();
    }

    @GameTest(template = "bastion/mobs/empty", batch = "strike_commands", timeoutTicks = 260)
    public static void debugBlastAndPreview(GameTestHelper test) throws Exception {
        var level = test.getLevel();
        var p = test.absolutePos(BlockPos.ZERO).above(45);
        var center = Vec3.atCenterOf(p);
        var source = level.getServer().createCommandSourceStack().withPosition(center).withLevel(level).withPermission(2).withSuppressedOutput();
        var dispatcher = level.getServer().getCommands().getDispatcher();
        List<StrikeDestructionEvent> events = new ArrayList<>();
        Consumer<StrikeDestructionEvent> listener = events::add;
        NeoForge.EVENT_BUS.addListener(StrikeDestructionEvent.class, listener);
        boolean enabled = ModConfigs.destructionEnabled();
        try {
            level.setBlockAndUpdate(p, Blocks.STONE.defaultBlockState());
            for (String preview : List.of("500kg", "fission", "fusion", "cluster", "airburst", "railcannon"))
                dispatcher.execute("cbcstratagems debug impactfx " + preview + " ~ ~ ~", source);
            test.assertTrue(events.isEmpty() && level.getBlockState(p).is(Blocks.STONE), "preview is VFX only");
            ModConfigs.DESTRUCTION_ENABLED.set(false);
            test.assertTrue(dispatcher.execute("cbcstratagems debug blast 380mm", source) == 0 && events.isEmpty()
                    && level.getBlockState(p).is(Blocks.STONE), "debug blast observes kill switch");
            ModConfigs.DESTRUCTION_ENABLED.set(true);
            dispatcher.execute("cbcstratagems debug blast 380mm", source);
            test.assertTrue(events.size() == 1 && events.getFirst().center().equals(center) && level.getBlockState(p).isAir(), "source position default");
            dispatcher.execute("cbcstratagems debug blast 500kg ~2 ~ ~", source);
            test.assertTrue(events.size() == 2 && events.getLast().center().equals(center.add(2, 0, 0)), "explicit position");
            for (String nuclear : List.of("fission", "fusion")) {
                dispatcher.execute("cbcstratagems debug blast " + nuclear + " ~ ~ ~", source);
                test.assertTrue(events.getLast().preset().commandNames.contains(nuclear), "nuclear command routed");
            }
        } finally {
            ModConfigs.DESTRUCTION_ENABLED.set(enabled);
            NeoForge.EVENT_BUS.unregister(listener);
        }
        succeedWhenIdle(test);
    }
}
