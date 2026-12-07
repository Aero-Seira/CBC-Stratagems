package com.aeroseira.cbcstratagems.compat.cbc;

import com.aeroseira.cbcstratagems.stratagem.StratagemProjectileStackSpec.FluidSpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemProjectileStackSpec.FuzeSpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemProjectileStackSpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemTransfer;
import com.simibubi.create.AllDataComponents;
import com.simibubi.create.content.fluids.potion.PotionFluid;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import rbasamoyai.createbigcannons.munitions.GasCloudEntity;
import rbasamoyai.createbigcannons.munitions.big_cannon.fluid_shell.EndFluidStack;
import rbasamoyai.createbigcannons.munitions.big_cannon.fluid_shell.FluidBlobBurst;
import rbasamoyai.createbigcannons.munitions.big_cannon.fluid_shell.FluidShellProjectile;

@GameTestHolder("minecraft")
@PrefixGameTestTemplate(false)
public class FluidShellGameTests {
    private static final String BATCH = "cbc_fluid_shell";
    private static final String EMPTY = "bastion/mobs/empty";
    private static final ResourceLocation POTION = ResourceLocation.parse("create:potion");
    private static final BlockPos TARGET = new BlockPos(1, 12, 1);

    @GameTest(template = EMPTY, batch = BATCH)
    public static void fluidShellPoisonsMob(GameTestHelper test) {
        var cow = target(test);
        var target = cow.getBoundingBox().getCenter();
        var fluid = new FluidSpec(POTION, 1000, Optional.of(ResourceLocation.parse("minecraft:poison")), Optional.empty());
        var stack = launch(test, fluid, target.add(0, 9, 0), target);
        test.assertTrue(stack.components().get(DataComponents.POTION_CONTENTS).is(Potions.POISON), "shell carries poison");
        test.assertTrue(stack.components().get(AllDataComponents.POTION_FLUID_BOTTLE_TYPE) == PotionFluid.BottleType.REGULAR,
                "omitting bottle_type uses regular");
        test.assertTrue(cow.hasEffect(MobEffects.POISON), "CBC blob must poison the target");
        cow.discard();
        test.succeed();
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public static void waterShellExtinguishesMob(GameTestHelper test) {
        var cow = target(test);
        cow.igniteForSeconds(60);
        var target = cow.getBoundingBox().getCenter();
        var stack = launch(test, new FluidSpec(ResourceLocation.parse("minecraft:water"), 1000), target.add(0, 9, 0), target);
        test.assertTrue(stack.fluid() == Fluids.WATER && stack.components().isEmpty(), "ordinary water has an empty component map");
        test.assertTrue(cow.isAlive() && !cow.isOnFire(), "water blob must extinguish the target");
        cow.discard();
        test.succeed();
    }

    private static Cow target(GameTestHelper test) {
        var cow = test.spawnWithNoFreeWill(EntityType.COW, TARGET);
        cow.setNoGravity(true);
        cow.setInvulnerable(true);
        return cow;
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public static void lingeringHarmingShellCreatesDamagingCloud(GameTestHelper test) {
        var level = test.getLevel();
        var floor = test.absolutePos(TARGET.above(16));
        for (var pos : BlockPos.betweenClosed(floor.offset(-6, 0, -6), floor.offset(6, 0, 6))) {
            level.setBlockAndUpdate(pos, Blocks.BEDROCK.defaultBlockState());
        }
        var target = Vec3.atCenterOf(floor);
        var fluid = new FluidSpec(POTION, 500, Optional.of(ResourceLocation.parse("minecraft:harming")), Optional.of("lingering"));
        var stack = launch(test, fluid, target.add(0, 5, 0), target);
        test.assertTrue(stack.components().get(DataComponents.POTION_CONTENTS).is(Potions.HARMING)
                && stack.components().get(AllDataComponents.POTION_FLUID_BOTTLE_TYPE) == PotionFluid.BottleType.LINGERING,
                "shell carries lingering harming");
        // Introduce a fresh witness after the explosion so blast damage cannot satisfy the assertion.
        var victim = EntityType.COW.create(level);
        victim.setNoAi(true);
        victim.setNoGravity(true);
        var clouds = level.getEntitiesOfClass(GasCloudEntity.class, new AABB(floor).inflate(7),
                cloud -> cloud.getColor() == (stack.components().get(DataComponents.POTION_CONTENTS).getColor() | 0xff000000));
        test.assertTrue(!clouds.isEmpty(), "CBC must create a harming gas cloud on block impact");
        var cloud = clouds.getFirst();
        victim.moveTo(cloud.position());
        level.addFreshEntity(victim);
        test.startSequence().thenWaitUntil(() -> {
            // CBC gates cloud effects on world time. Advance in distinct server ticks.
            level.tickNonPassenger(cloud);
            test.assertTrue(victim.getHealth() < victim.getMaxHealth(), "harming cloud must damage the witness");
        }).thenExecute(() -> {
            victim.discard();
            cloud.discard();
            for (var pos : BlockPos.betweenClosed(floor.offset(-6, 0, -6), floor.offset(6, 0, 6))) {
                level.removeBlock(pos, false);
            }
        }).thenSucceed();
    }

    private static EndFluidStack launch(GameTestHelper test, FluidSpec fluid, Vec3 origin, Vec3 target) {
        var level = test.getLevel();
        var fuze = new FuzeSpec(ResourceLocation.parse("createbigcannons:timed_fuze"), Optional.of(1), Optional.empty());
        var spec = new StratagemProjectileStackSpec(CbcProjectileCatalog.FLUID_SHELL, 1,
                Optional.of(fuze), Optional.empty(), Optional.of(fluid));
        test.assertTrue(CbcProjectileLauncher.launch(level, spec, origin, target, 3, 0, null) == CbcProjectileLaunchResult.SUCCESS,
                "launch native fluid shell");
        var shells = level.getEntitiesOfClass(FluidShellProjectile.class, AABB.ofSize(origin, 1, 1, 1));
        test.assertTrue(shells.size() == 1, "find launched shell at origin");
        var tag = shells.getFirst().saveWithoutId(new CompoundTag());
        var stack = EndFluidStack.readTag(tag.getCompound("Fluid"), level.registryAccess());
        test.assertTrue(stack.amount() == fluid.amount() && BuiltInRegistries.FLUID.getKey(stack.fluid()).equals(fluid.id()),
                "shell preserves fluid ID and amount");
        var shell = shells.getFirst();
        level.tickNonPassenger(shell);
        var bursts = level.getEntitiesOfClass(FluidBlobBurst.class, AABB.ofSize(shell.position(), 2, 2, 2));
        test.assertTrue(bursts.size() == 1, "timed fuze must produce a CBC burst at " + shell.position());
        var burst = bursts.getFirst();
        test.assertTrue(burst.getFluidStack().components().asPatch().equals(stack.components().asPatch()),
                "shell components must survive detonation");
        for (int i = 0; i < 5 && burst.isAlive(); i++) level.tickNonPassenger(burst);
        burst.discard();
        shell.discard();
        return stack;
    }

    @GameTest(template = EMPTY, batch = BATCH)
    public static void fluidShellCatalogAndCapacity(GameTestHelper test) {
        var fluids = CbcProjectileCatalog.fluidIds();
        test.assertTrue(fluids.contains(POTION) && fluids.contains(ResourceLocation.parse("minecraft:water")), "source fluids are selectable");
        for (var id : List.of("minecraft:empty", "minecraft:flowing_water", "minecraft:flowing_lava", "create:flowing_potion")) {
            test.assertTrue(!fluids.contains(ResourceLocation.parse(id)), "exclude " + id);
        }
        test.assertTrue(CbcProjectileCatalog.isPotionFluid(ResourceLocation.parse("create:flowing_potion")), "recognize flowing potion in imports");
        int capacity = CbcProjectileCatalog.fluidShellCapacity();
        test.assertTrue(capacity == 2000, "default CBC datapack capacity");
        var id = ResourceLocation.parse("test:capacity");
        String json = """
                {"name":"Test","icon":"test:icon","command":["up"],"countdown_ticks":0,"cooldown_ticks":0,
                 "fire_plan":{"volleys":[{"projectile_stack":{"id":"createbigcannons:fluid_shell",
                 "fluid":{"id":"minecraft:water","amount":%d}}}]}}
                """;
        test.assertTrue(StratagemTransfer.parseJson(json.formatted(capacity), id).errors().isEmpty(), "accept full native shell");
        for (int amount : List.of(0, capacity + 1)) {
            var errors = StratagemTransfer.parseJson(json.formatted(amount), id).errors();
            test.assertTrue(errors.size() == 1 && errors.getFirst().getContents() instanceof
                    net.minecraft.network.chat.contents.TranslatableContents message
                    && message.getKey().equals("validation.cbc_stratagems.fluid_amount"), "reject fluid amount " + amount);
        }
        test.succeed();
    }
}
