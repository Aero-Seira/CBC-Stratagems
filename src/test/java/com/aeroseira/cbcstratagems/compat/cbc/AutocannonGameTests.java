package com.aeroseira.cbcstratagems.compat.cbc;

import com.aeroseira.cbcstratagems.destruction.StrikeDestructionEvent;
import com.aeroseira.cbcstratagems.stratagem.StratagemCommand;
import com.aeroseira.cbcstratagems.stratagem.StratagemDefinition;
import com.aeroseira.cbcstratagems.stratagem.StratagemFireEntry;
import com.aeroseira.cbcstratagems.stratagem.StratagemFirePlan;
import com.aeroseira.cbcstratagems.stratagem.StratagemLaunchSpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemProjectileStackSpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemTargetingSpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemTrajectorySpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemValidator;
import com.aeroseira.cbcstratagems.destruction.StrafeBlast;
import com.aeroseira.cbcstratagems.registry.ModConfigs;
import net.minecraft.world.level.block.Blocks;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import rbasamoyai.createbigcannons.index.CBCDataComponents;
import rbasamoyai.createbigcannons.index.CBCEntityTypes;
import rbasamoyai.createbigcannons.index.CBCItems;
import rbasamoyai.createbigcannons.munitions.autocannon.AbstractAutocannonProjectile;
import rbasamoyai.createbigcannons.munitions.autocannon.AutocannonCartridgeItem;
import rbasamoyai.createbigcannons.munitions.autocannon.flak.FlakExplosion;

@GameTestHolder("minecraft")
@PrefixGameTestTemplate(false)
public class AutocannonGameTests {
    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("createbigcannons", path);
    }

    private static StratagemProjectileStackSpec spec(String path, int count) {
        return new StratagemProjectileStackSpec(id(path), count, Optional.empty(), Optional.empty(), Optional.empty());
    }

    private static StratagemProjectileStackSpec timedTracer() {
        return new StratagemProjectileStackSpec(id("flak_autocannon_round"), 2,
                Optional.of(new StratagemProjectileStackSpec.FuzeSpec(id("timed_fuze"), Optional.of(2), Optional.of(7))),
                Optional.of(new StratagemProjectileStackSpec.TracerSpec(id("tracer_tip"))), Optional.empty());
    }

    private static List<String> validate(StratagemProjectileStackSpec stack) {
        var volley = new StratagemFireEntry(stack, 0, 1, 0, 1, 0, StratagemTargetingSpec.DEFAULT,
                StratagemTrajectorySpec.DEFAULT, StratagemLaunchSpec.DEFAULT);
        return StratagemValidator.validateDefinition(new StratagemDefinition(stack.id(), Component.empty(), stack.id(),
                List.of(StratagemCommand.UP), 0, 0, new StratagemFirePlan(List.of(volley))));
    }

    @GameTest(template = "bastion/mobs/empty")
    public static void autocannonCatalogAndValidation(GameTestHelper test) {
        var ids = CbcProjectileCatalog.projectileItemIds();
        test.assertTrue(ids == CbcProjectileCatalog.projectileItemIds()
                && ids.equals(ids.stream().distinct().sorted(ResourceLocation::compareNamespaced).toList()), "sorted cached catalog");
        for (String path : List.of("ap_autocannon_round", "flak_autocannon_round", "machine_gun_round", "he_shell")) {
            int maxCount = BuiltInRegistries.ITEM.get(id(path)).getDefaultMaxStackSize();
            test.assertTrue(ids.contains(id(path)) && validate(spec(path, maxCount)).isEmpty(), "launchable ID " + path);
            test.assertTrue(validate(spec(path, maxCount + 1)).stream().anyMatch(error -> error.contains(".count")), "count limit " + path);
        }
        for (String path : List.of("autocannon_cartridge", "empty_autocannon_cartridge", "filled_autocannon_cartridge", "empty_machine_gun_round")) {
            test.assertTrue(!ids.contains(id(path)) && validate(spec(path, 1)).stream().anyMatch(error -> error.contains("supported CBC projectile")),
                    "unlaunchable ID " + path);
        }
        test.assertTrue(validate(timedTracer()).isEmpty(), "fuzed tracer flak validates");
        test.succeed();
    }

    private static StratagemProjectileStackSpec strafe(boolean timed) {
        return new StratagemProjectileStackSpec(CbcStrikeShells.STRAFE_ITEM.getId(), 1,
                timed ? timedTracer().fuze() : Optional.empty(), timedTracer().tracer(), Optional.empty());
    }

    @GameTest(template = "bastion/mobs/empty", batch = "strafe_contact")
    public static void strafeContactFuzesAndCartridge(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(BlockPos.ZERO).above(28);
        var at = Vec3.atBottomCenterOf(pos.above());
        var glass = Blocks.GLASS.defaultBlockState();
        var blasts = new ArrayList<Vec3>();
        Consumer<ExplosionEvent.Detonate> listen = event -> blasts.add(event.getExplosion().center());
        NeoForge.EVENT_BUS.addListener(ExplosionEvent.Detonate.class, listen);
        try {
            test.assertTrue(CbcProjectileCatalog.projectileItemIds().contains(strafe(false).id()), "editor catalog");
            for (boolean timed : List.of(false, true)) {
                level.setBlockAndUpdate(pos, glass);
                var spec = strafe(timed);
                test.assertTrue(validate(spec).isEmpty(), "validator accepts strafe and tracer");
                var spawn = at.add(0, 2, 0);
                test.assertTrue(CbcProjectileLauncher.launch(level, spec, spawn, at, 6, 0, null)
                        == CbcProjectileLaunchResult.SUCCESS, "launch");
                var round = (StrafeAutocannonProjectile) projectileAt(test, spawn);
                var tag = round.saveWithoutId(new CompoundTag());
                round.readAdditionalSaveData(tag);
                test.assertTrue(round.isTracer() && tag.getCompound("Fuze").isEmpty() != timed, "tracer and fuze NBT");
                round.tick();
                test.assertTrue(blasts.size() == (timed ? 0 : 1), "only bare round fires on first contact");
                round.tick();
                test.assertTrue(blasts.size() == 1 && blasts.getFirst().distanceTo(at) < .25, "one blast at glass face " + blasts);
                round.tick();
                test.assertTrue(blasts.size() == 1 && level.isEmptyBlock(pos), "spent round and shattered glass");
                round.discard();
                blasts.clear();
            }
            var cartridge = CBCItems.AUTOCANNON_CARTRIDGE.asStack();
            var bullet = CbcStrikeShells.STRAFE_ITEM.get().getDefaultInstance();
            bullet.set(CBCDataComponents.AUTOCANNON_TRACER, true);
            bullet.set(CBCDataComponents.FUZE, ItemContainerContents.fromItems(List.of(CBCItems.INERTIA_FUZE.asStack())));
            AutocannonCartridgeItem.writeProjectile(bullet, cartridge);
            var spawn = at.add(0, 4, 0);
            test.assertTrue(CbcProjectileLauncher.launch(level, cartridge, spawn, at, 5, 0, null)
                    == CbcProjectileLaunchResult.SUCCESS, "cartridge factory");
            var round = projectileAt(test, spawn);
            var fuze = ItemStack.parseOptional(level.registryAccess(), round.saveWithoutId(new CompoundTag()).getCompound("Fuze"));
            test.assertTrue(round.getType() == CbcStrikeShells.STRAFE_ENTITY.get() && round.isTracer() && fuze.is(CBCItems.INERTIA_FUZE.get()),
                    "cartridge transfers fuze and tracer");
            round.discard();

            level.setBlockAndUpdate(pos, glass);
            var proximity = CBCItems.PROXIMITY_FUZE.asStack();
            proximity.set(CBCDataComponents.ARMED, true);
            proximity.set(CBCDataComponents.DETONATION_DISTANCE, 7);
            var stack = CbcStrikeShells.STRAFE_ITEM.get().getDefaultInstance();
            stack.set(CBCDataComponents.FUZE, ItemContainerContents.fromItems(List.of(proximity)));
            var approach = at.add(0, 18, 0);
            test.assertTrue(CbcProjectileLauncher.launch(level, stack, approach, at, 1, 0, null)
                    == CbcProjectileLaunchResult.SUCCESS, "armed proximity round");
            var prox = projectileAt(test, approach);
            for (int i = 0; i < 18 && !prox.isRemoved() && blasts.isEmpty(); i++) prox.tick();
            test.assertTrue(blasts.size() == 1 && blasts.getFirst().y > at.y + 1, "proximity clip before contact " + blasts);
            prox.discard();
            blasts.clear();

            // Proximity also requests detonation on lifetime expiry, even in empty air before arming.
            var expiry = CbcStrikeShells.STRAFE_ITEM.get().getAutocannonProjectile(stack, level);
            expiry.setFuze(CBCItems.PROXIMITY_FUZE.asStack());
            expiry.setPos(at.add(0, 12, 0));
            expiry.setLifetime(1);
            level.addFreshEntity(expiry);
            expiry.tick();
            test.assertTrue(expiry.isRemoved() && blasts.size() == 1, "fuze governs expiry in free flight");
        } finally {
            NeoForge.EVENT_BUS.unregister(listen);
            level.removeBlock(pos, false);
        }
        test.succeed();
    }

    @GameTest(template = "bastion/mobs/empty", batch = "strafe_damage")
    public static void strafeFalloffCooldownAndIntactBlocks(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(BlockPos.ZERO).above(28);
        var center = pos.getCenter();
        level.setBlockAndUpdate(pos, Blocks.GLASS.defaultBlockState());
        var mobs = new ArrayList<net.minecraft.world.entity.animal.Cow>();
        double[] distances = {0, 2.5, 4.99, 5.01, 1.5};
        for (double distance : distances) {
            var cow = EntityType.COW.create(level);
            cow.setPos(center.add(0, -cow.getBbHeight() / 2, distance));
            cow.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(100);
            cow.setHealth(100);
            level.addFreshEntity(cow);
            mobs.add(cow);
        }
        int[] events = {0};
        Consumer<ExplosionEvent.Detonate> protect = event -> {
            events[0]++;
            test.assertTrue(event.getAffectedBlocks().remove(pos), "listener can protect center glass");
            event.getAffectedEntities().remove(mobs.getLast());
        };
        NeoForge.EVENT_BUS.addListener(ExplosionEvent.Detonate.class, protect);
        boolean enabled = ModConfigs.DESTRUCTION_ENABLED.get();
        try {
            for (int i = 1; i <= 2; i++) {
                StrafeBlast.detonate(level, center, null, null);
                float[] perHit = {18, 12, 6.024f, 0, 0};
                for (int j = 0; j < mobs.size(); j++)
                    test.assertTrue(Math.abs(mobs.get(j).getHealth() - (100 - i * perHit[j])) < .01, "hit " + i + " distance " + distances[j]);
            }
            ModConfigs.DESTRUCTION_ENABLED.set(false);
            StrafeBlast.detonate(level, center, null, null);
            test.assertTrue(events[0] == 2 && mobs.getFirst().getHealth() == 64, "preview skips damage");
            test.assertTrue(level.getBlockState(pos).is(Blocks.GLASS), "preview preserves exposed glass");
        } finally {
            ModConfigs.DESTRUCTION_ENABLED.set(enabled);
            NeoForge.EVENT_BUS.unregister(protect);
            mobs.forEach(net.minecraft.world.entity.Entity::discard);
            level.removeBlock(pos, false);
        }
        test.succeed();
    }

    @GameTest(template = "bastion/mobs/empty", batch = "strafe_blocks")
    public static void strafeFragileBlocksAndCover(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(5, 95, 5));
        var exposed = Map.of(pos, Blocks.GLASS, pos.east(), Blocks.OAK_LEAVES,
                pos.east(2), Blocks.GLASS_PANE, pos.east(3), Blocks.SHORT_GRASS,
                pos.east(4), Blocks.SNOW, pos.east(5), Blocks.WHITE_CARPET);
        var cover = Map.of(pos.north(), Blocks.STONE, pos.south(), Blocks.DIRT, pos.west(), Blocks.OAK_PLANKS);
        var shielded = List.of(pos.north(2), pos.south(2), pos.west(2));
        var outside = pos.east(5).south();
        var claimed = pos.above();
        var replaced = pos.above(2);
        for (int x = 3; x <= 5; x++) level.setBlockAndUpdate(pos.east(x).below(), Blocks.GRASS_BLOCK.defaultBlockState());
        cover.forEach((p, block) -> level.setBlockAndUpdate(p, block.defaultBlockState()));
        exposed.forEach((p, block) -> level.setBlockAndUpdate(p, block.defaultBlockState()));
        for (var p : shielded) level.setBlockAndUpdate(p, Blocks.GLASS.defaultBlockState());
        for (var p : List.of(outside, claimed, replaced)) level.setBlockAndUpdate(p, Blocks.GLASS.defaultBlockState());

        boolean original = ModConfigs.STRAFE_BREAK_BLOCKS.get();
        int[] events = {0};
        Consumer<ExplosionEvent.Detonate> filter = event -> {
            events[0]++;
            var blocks = event.getAffectedBlocks();
            if (ModConfigs.STRAFE_BREAK_BLOCKS.get()) {
                var expected = new HashSet<>(exposed.keySet());
                expected.add(claimed);
                expected.add(replaced);
                test.assertTrue(expected.equals(new HashSet<>(blocks)), "exposed sphere candidates " + blocks);
                test.assertTrue(event.getExplosion().interactsWithBlocks(), "destructive interaction");
                blocks.remove(claimed);
                level.setBlockAndUpdate(replaced, Blocks.STONE.defaultBlockState());
            } else {
                test.assertTrue(!event.getExplosion().interactsWithBlocks() && blocks.isEmpty(), "disabled uses KEEP");
                blocks.add(pos);
            }
        };
        NeoForge.EVENT_BUS.addListener(ExplosionEvent.Detonate.class, filter);
        try {
            ModConfigs.STRAFE_BREAK_BLOCKS.set(false);
            StrafeBlast.detonate(level, pos.getCenter(), null, null);
            exposed.forEach((p, block) -> test.assertTrue(level.getBlockState(p).is(block), "disabled preserves " + block));
            ModConfigs.STRAFE_BREAK_BLOCKS.set(true);
            StrafeBlast.detonate(level, pos.getCenter(), null, null);
            test.assertTrue(events[0] == 2, "detonate fires with either block setting");
            exposed.forEach((p, block) -> test.assertTrue(level.isEmptyBlock(p), "cleared " + block));
            cover.forEach((p, block) -> test.assertTrue(level.getBlockState(p).is(block), "cover " + block));
            for (var p : shielded) test.assertTrue(level.getBlockState(p).is(Blocks.GLASS), "behind cover " + p);
            test.assertTrue(level.getBlockState(outside).is(Blocks.GLASS), "outside sphere");
            test.assertTrue(level.getBlockState(claimed).is(Blocks.GLASS), "claim-protected");
            test.assertTrue(level.getBlockState(replaced).is(Blocks.STONE), "eligibility rechecked after event");
        } finally {
            ModConfigs.STRAFE_BREAK_BLOCKS.set(original);
            NeoForge.EVENT_BUS.unregister(filter);
            BlockPos.betweenClosedStream(pos.offset(-2, -1, -2), pos.offset(5, 2, 2)).forEach(p -> level.removeBlock(p, false));
        }
        test.succeed();
    }

    @GameTest(template = "bastion/mobs/empty", batch = "strafe_materials")
    public static void strafePreservesTerrainAtContact(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(4, 80, 4));
        try {
            for (var block : List.of(Blocks.DIRT, Blocks.COARSE_DIRT, Blocks.ROOTED_DIRT, Blocks.GRASS_BLOCK,
                    Blocks.SAND, Blocks.MUD, Blocks.SOUL_SAND, Blocks.GRAVEL, Blocks.FARMLAND, Blocks.CLAY,
                    Blocks.WHITE_WOOL, Blocks.OAK_PLANKS, Blocks.STONE, Blocks.OBSIDIAN, Blocks.BEDROCK,
                    Blocks.BARRIER, Blocks.WATER, Blocks.LAVA)) {
                var state = block.defaultBlockState();
                level.setBlockAndUpdate(pos, state);
                StrafeBlast.detonate(level, pos.getCenter(), null, null);
                test.assertTrue(level.getBlockState(pos).equals(state), "preserved at center " + block);
            }
            for (var block : List.of(Blocks.DIRT, Blocks.STONE, Blocks.OAK_PLANKS)) {
                level.setBlockAndUpdate(pos, block.defaultBlockState());
                var spawn = pos.above(3).getCenter();
                test.assertTrue(CbcProjectileLauncher.launch(level, strafe(false), spawn, pos.getCenter(), 6, 0, null)
                        == CbcProjectileLaunchResult.SUCCESS, "launch at " + block);
                var shot = projectileAt(test, spawn);
                shot.tick();
                test.assertTrue(shot.saveWithoutId(new CompoundTag()).getBoolean("Spent")
                        && level.getBlockState(pos).is(block), "direct contact stops on " + block);
                shot.discard();
            }
        } finally {
            level.removeBlock(pos, false);
        }
        test.succeed();
    }

    @GameTest(template = "bastion/mobs/empty", batch = "strafe_entity")
    public static void strafeEntityContactBeforeBackstop(GameTestHelper test) {
        var level = test.getLevel();
        var wall = test.absolutePos(new BlockPos(10, 80, 4));
        for (int i = 1; i <= 7; i++) level.setBlock(wall.west(i), Blocks.AIR.defaultBlockState(), 2);
        var aim = wall.getCenter();
        var cow = EntityType.COW.create(level);
        cow.setPos(aim.add(-2, -cow.getBbHeight() / 2, 0));
        cow.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(100);
        cow.setHealth(100);
        level.addFreshEntity(cow);
        level.setBlockAndUpdate(wall, Blocks.GLASS.defaultBlockState());
        var blasts = new ArrayList<Vec3>();
        Consumer<ExplosionEvent.Detonate> record = e -> blasts.add(e.getExplosion().center());
        NeoForge.EVENT_BUS.addListener(ExplosionEvent.Detonate.class, record);
        try {
            var from = aim.add(-6, 0, 0);
            test.assertTrue(CbcProjectileLauncher.launch(level, strafe(false), from, aim, 12, 0, null)
                    == CbcProjectileLaunchResult.SUCCESS, "launch toward target and glass backstop");
            var shot = projectileAt(test, from);
            shot.tick();
            test.assertTrue(blasts.size() == 1 && Math.abs(blasts.getFirst().x - cow.getBoundingBox().minX) < .01,
                    "burst " + blasts + " target " + cow.getBoundingBox() + " glass " + wall);
            test.assertTrue(cow.getHealth() < 75 && level.isEmptyBlock(wall), "direct plus radial hit shatters exposed backstop");
            var spent = shot.saveWithoutId(new CompoundTag());
            var restored = CbcStrikeShells.STRAFE_ENTITY.get().create(level);
            restored.readAdditionalSaveData(spent);
            restored.tick();
            test.assertTrue(restored.isRemoved() && blasts.size() == 1, "spent NBT cannot replay the impact");
            shot.discard();
        } finally {
            NeoForge.EVENT_BUS.unregister(record);
            cow.discard();
            level.removeBlock(wall, false);
        }
        test.succeed();
    }

    private static AbstractAutocannonProjectile projectileAt(GameTestHelper test, Vec3 spawn) {
        var found = test.getLevel().getEntitiesOfClass(AbstractAutocannonProjectile.class, AABB.ofSize(spawn, 1, 1, 1));
        test.assertTrue(found.size() == 1, "one live projectile at " + spawn + ", found " + found.size());
        return found.getFirst();
    }

    @GameTest(template = "bastion/mobs/empty", batch = "autocannon_launch")
    public static void autocannonFlightAndCartridge(GameTestHelper test) {
        var level = test.getLevel();
        Vec3 spawn = Vec3.atCenterOf(test.absolutePos(BlockPos.ZERO).above(50));
        Vec3 direction = new Vec3(1, -2, 2);
        Vec3 target = spawn.add(direction.scale(5));
        var owner = EntityType.COW.create(level);
        owner.setPos(spawn.add(0, -25, 0));
        level.addFreshEntity(owner);
        for (String path : List.of("ap_autocannon_round", "machine_gun_round")) {
            var spec = spec(path, 1);
            boolean tracer = path.equals("machine_gun_round");
            if (tracer) spec = new StratagemProjectileStackSpec(spec.id(), 1, Optional.empty(), timedTracer().tracer(), Optional.empty());
            var result = CbcProjectileLauncher.launch(level, spec, spawn, target, 3, 0, owner);
            test.assertTrue(result == CbcProjectileLaunchResult.SUCCESS, "launch " + path);
            var shot = projectileAt(test, spawn);
            test.assertTrue(shot.getType() == (tracer ? CBCEntityTypes.MACHINE_GUN_BULLET.get() : CBCEntityTypes.AP_AUTOCANNON.get())
                    && shot.isTracer() == tracer && shot.getOwner() == owner, "factory, tracer and owner " + path);
            test.assertTrue(shot.position().equals(spawn) && shot.getDeltaMovement().distanceTo(direction) < 1e-6, "exact velocity and origin " + path);
            shot.tick();
            test.assertTrue(shot.isAlive() && shot.position().subtract(spawn).dot(direction) > 1, "survives and travels on first tick " + path);
            shot.discard();
        }

        var cartridge = CBCItems.AUTOCANNON_CARTRIDGE.asStack();
        test.assertTrue(CbcProjectileLauncher.launch(level, cartridge, spawn, target, 3, 0, owner) != CbcProjectileLaunchResult.SUCCESS, "empty cartridge");
        var round = CBCItems.FLAK_AUTOCANNON_ROUND.asStack();
        round.set(CBCDataComponents.AUTOCANNON_TRACER, true);
        round.set(CBCDataComponents.FUZE, ItemContainerContents.fromItems(List.of(CBCItems.IMPACT_FUZE.asStack())));
        AutocannonCartridgeItem.writeProjectile(round, cartridge);
        test.assertTrue(CbcProjectileLauncher.launch(level, cartridge, spawn, spawn, 3, 0, owner) == CbcProjectileLaunchResult.INVALID_DIRECTION, "zero direction");
        test.assertTrue(CbcProjectileLauncher.launch(level, cartridge, spawn, target, 3, 0, owner) == CbcProjectileLaunchResult.SUCCESS, "loaded cartridge");
        var shot = projectileAt(test, spawn);
        var saved = shot.saveWithoutId(new CompoundTag());
        var fuze = ItemStack.parseOptional(level.registryAccess(), saved.getCompound("Fuze"));
        test.assertTrue(shot.getType() == CBCEntityTypes.FLAK_AUTOCANNON.get() && shot.isTracer() && fuze.is(CBCItems.IMPACT_FUZE.get()),
                "loaded cartridge retains its own fuze and tracer");
        shot.discard();
        owner.discard();
        test.succeed();
    }

    @GameTest(template = "bastion/mobs/empty", batch = "autocannon_flak")
    public static void flakUsesNativeDetonation(GameTestHelper test) {
        var level = test.getLevel();
        Vec3 spawn = Vec3.atCenterOf(test.absolutePos(BlockPos.ZERO).above(50));
        var result = CbcProjectileLauncher.launch(level, timedTracer(), spawn, spawn.add(0, -20, 0), 2, 0, null);
        test.assertTrue(result == CbcProjectileLaunchResult.SUCCESS, "launcher accepted the timed flak round");
        var shot = projectileAt(test, spawn);
        var saved = shot.saveWithoutId(new CompoundTag());
        var fuze = ItemStack.parseOptional(level.registryAccess(), saved.getCompound("Fuze"));
        test.assertTrue(shot.isTracer() && fuze.is(CBCItems.TIMED_FUZE.get()) && fuze.get(CBCDataComponents.FUZE_TIMER) == 2
                && fuze.get(CBCDataComponents.DETONATION_DISTANCE) == 7, "flak factory received fuze settings and tracer");
        test.assertTrue(!shot.getPersistentData().contains("cbc_stratagems:impact_fx"), "no stratagem plume marker");
        List<ExplosionEvent.Detonate> blasts = new ArrayList<>();
        List<StrikeDestructionEvent> strikes = new ArrayList<>();
        Consumer<ExplosionEvent.Detonate> blastListener = blasts::add;
        Consumer<StrikeDestructionEvent> strikeListener = strikes::add;
        NeoForge.EVENT_BUS.addListener(ExplosionEvent.Detonate.class, blastListener);
        NeoForge.EVENT_BUS.addListener(StrikeDestructionEvent.class, strikeListener);
        try {
            shot.tick();
            test.assertTrue(blasts.isEmpty(), "timed fuze did not fire early");
            shot.tick();
            test.assertTrue(blasts.size() == 1 && blasts.getFirst().getExplosion() instanceof FlakExplosion, "CBC flak detonation");
            test.assertTrue(strikes.isEmpty(), "flak did not schedule stratagem destruction");
        } finally {
            NeoForge.EVENT_BUS.unregister(blastListener);
            NeoForge.EVENT_BUS.unregister(strikeListener);
            shot.discard();
        }
        test.succeed();
    }
}
