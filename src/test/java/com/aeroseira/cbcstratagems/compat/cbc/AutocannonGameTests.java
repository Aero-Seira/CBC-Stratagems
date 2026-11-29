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
import java.util.ArrayList;
import java.util.List;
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
        test.assertTrue(result == CbcProjectileLaunchResult.SUCCESS, "flak spec launched with the default stratagem preset");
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
