package com.aeroseira.cbcstratagems.compat.cbc;

import com.aeroseira.cbcstratagems.stratagem.StratagemLaunchSpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemProjectileStackSpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemMotionMode;
import com.simibubi.create.AllDataComponents;
import com.simibubi.create.content.fluids.potion.PotionFluid;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import rbasamoyai.createbigcannons.index.CBCAutocannonMaterials;
import rbasamoyai.createbigcannons.index.CBCDataComponents;
import rbasamoyai.createbigcannons.munitions.AbstractCannonProjectile;
import rbasamoyai.createbigcannons.munitions.autocannon.AbstractAutocannonProjectile;
import rbasamoyai.createbigcannons.munitions.autocannon.AutocannonAmmoItem;
import rbasamoyai.createbigcannons.munitions.autocannon.AutocannonCartridgeItem;
import rbasamoyai.createbigcannons.munitions.autocannon.AutocannonRoundItem;
import rbasamoyai.createbigcannons.munitions.big_cannon.FuzedProjectileBlock;
import rbasamoyai.createbigcannons.munitions.big_cannon.ProjectileBlock;
import rbasamoyai.createbigcannons.munitions.big_cannon.fluid_shell.EndFluidStack;

public final class CbcProjectileLauncher {
    private static final ResourceLocation DEFAULT_FUZE_ID = ResourceLocation.fromNamespaceAndPath("createbigcannons", "impact_fuze");
    private static final ResourceLocation PROXIMITY_FUZE_ID = ResourceLocation.fromNamespaceAndPath("createbigcannons", "proximity_fuze");
    private static final double MIN_DIRECTION_LENGTH_SQR = 1.0E-6D;

    private CbcProjectileLauncher() {
    }

    public static CbcProjectileLaunchResult launch(
            ServerLevel level,
            StratagemProjectileStackSpec projectileSpec,
            Vec3 spawnPos,
            Vec3 targetPos,
            float power,
            float spread,
            Entity owner
    ) {
        return launch(level, projectileSpec, spawnPos, targetPos,
                StratagemLaunchSpec.DEFAULT.withLaunchParameters(StratagemLaunchSpec.DEFAULT_SPAWN_HEIGHT, 0, power, spread), owner);
    }

    public static CbcProjectileLaunchResult launch(
            ServerLevel level,
            StratagemProjectileStackSpec projectileSpec,
            Vec3 spawnPos,
            Vec3 targetPos,
            StratagemLaunchSpec launch,
            Entity owner
    ) {
        ItemStack projectileStack = createProjectileStack(level, projectileSpec);
        if (projectileStack.isEmpty()) {
            return CbcProjectileLaunchResult.CREATE_FAILED;
        }
        return launch(level, projectileStack, spawnPos, targetPos, launch, owner);
    }

    public static CbcProjectileLaunchResult launch(
            ServerLevel level,
            ItemStack projectileStack,
            Vec3 spawnPos,
            Vec3 targetPos,
            float power,
            float spread,
            Entity owner
    ) {
        return launch(level, projectileStack, spawnPos, targetPos,
                StratagemLaunchSpec.DEFAULT.withLaunchParameters(StratagemLaunchSpec.DEFAULT_SPAWN_HEIGHT, 0, power, spread), owner);
    }

    public static CbcProjectileLaunchResult launch(
            ServerLevel level,
            ItemStack projectileStack,
            Vec3 spawnPos,
            Vec3 targetPos,
            StratagemLaunchSpec launch,
            Entity owner
    ) {
        Item item = projectileStack.getItem();
        AbstractCannonProjectile projectile = createProjectile(level, projectileStack);
        if (projectile == null && !(item instanceof AutocannonAmmoItem || item instanceof AutocannonRoundItem)) {
            if (!(item instanceof BlockItem block)) return CbcProjectileLaunchResult.NOT_BLOCK_ITEM;
            if (!(block.getBlock() instanceof ProjectileBlock<?>)) return CbcProjectileLaunchResult.NOT_CBC_PROJECTILE_BLOCK;
        }
        if (projectile == null) {
            return CbcProjectileLaunchResult.CREATE_FAILED;
        }

        Vec3 direction = targetPos.subtract(spawnPos);
        if (direction.lengthSqr() < MIN_DIRECTION_LENGTH_SQR) {
            return CbcProjectileLaunchResult.INVALID_DIRECTION;
        }

        if (projectile instanceof AbstractAutocannonProjectile autocannon) {
            boolean tracer = item instanceof AutocannonAmmoItem ammo ? ammo.isTracer(projectileStack)
                    : projectileStack.getOrDefault(CBCDataComponents.AUTOCANNON_TRACER, false);
            if (tracer) autocannon.setTracer(true);
            autocannon.setLifetime(CBCAutocannonMaterials.STEEL.properties().projectileLifetime());
        }
        ((CbcLaunchModifiers) projectile).cbcStratagems$apply(launch);
        projectile.setOwner(owner);
        projectile.setPos(spawnPos);
        projectile.setChargePower(launch.power());
        Vec3 normalized = direction.normalize();
        projectile.shoot(normalized.x(), normalized.y(), normalized.z(), launch.power(), launch.spread());

        return level.addFreshEntity(projectile) ? CbcProjectileLaunchResult.SUCCESS : CbcProjectileLaunchResult.SPAWN_FAILED;
    }

    private static AbstractCannonProjectile createProjectile(ServerLevel level, ItemStack stack) {
        Item item = stack.getItem();
        if (item instanceof AutocannonAmmoItem ammo) return ammo.getAutocannonProjectile(stack, level);
        if (item instanceof AutocannonRoundItem round) return round.getAutocannonProjectile(stack, level);
        if (item instanceof BlockItem block && block.getBlock() instanceof ProjectileBlock<?> shell)
            return shell.getProjectile(level, withDefaultFuzeIfNeeded(stack, shell));
        return null;
    }

    /** Nominal flight to the target plane in this dimension, excluding random angular spread. */
    public static int estimateTravelTicks(ServerLevel level, StratagemProjectileStackSpec spec, StratagemLaunchSpec launch,
                                          Vec3 origin, Vec3 target) {
        Vec3 displacement = target.subtract(origin);
        double distance = displacement.length();
        double proximity = spec.fuze().filter(f -> f.id().equals(PROXIMITY_FUZE_ID))
                .map(f -> Math.max(1, f.detonationDistance().orElse(1))).orElse(0);
        double effective = Math.max(0, distance - proximity);
        double speed = Math.max(.1, launch.power());
        int straight = Math.max(1, (int)Math.ceil(effective / speed));
        if (launch.motionMode() == StratagemMotionMode.GLIDE || displacement.y >= 0) return straight;
        var probe = createProjectile(level, createProjectileStack(level, spec));
        if (probe == null) return straight;
        probe.setChargePower(launch.power());
        Vec3 pos = origin, velocity = displacement.normalize().scale(speed);
        double targetY = origin.y + displacement.y * effective / distance;
        for (int tick = 1; tick <= 400; tick++) {
            if (!level.hasChunkAt(net.minecraft.core.BlockPos.containing(pos))) return straight;
            probe.setPos(pos);
            probe.setDeltaMovement(velocity);
            Vec3 force = ((CbcLaunchModifiers)probe).cbcStratagems$forces(pos, velocity);
            pos = pos.add(velocity).add(force.scale(.5));
            if (pos.y <= targetY) return tick;
            velocity = velocity.add(force);
        }
        return straight;
    }

    private static ItemStack createProjectileStack(ServerLevel level, StratagemProjectileStackSpec projectileSpec) {
        Optional<Item> projectileItem = BuiltInRegistries.ITEM.getOptional(projectileSpec.id());
        if (projectileItem.isEmpty() || projectileItem.get() == Items.AIR) {
            return ItemStack.EMPTY;
        }

        ItemStack projectileStack = projectileItem.get().getDefaultInstance().copyWithCount(projectileSpec.count());
        ItemStack payload = projectileStack.getItem() instanceof AutocannonCartridgeItem
                ? AutocannonCartridgeItem.getProjectileStack(projectileStack) : projectileStack;
        if (payload.isEmpty()) return ItemStack.EMPTY;
        if (projectileSpec.fuze().isPresent() && !applyFuze(payload, projectileSpec.fuze().get())) {
            return ItemStack.EMPTY;
        }
        if (projectileSpec.tracer().isPresent() && !applyTracer(payload, projectileSpec.tracer().get())) {
            return ItemStack.EMPTY;
        }
        if (projectileSpec.fluid().isPresent() && !applyFluid(level, payload, projectileSpec.fluid().get())) {
            return ItemStack.EMPTY;
        }
        if (payload != projectileStack) AutocannonCartridgeItem.writeProjectile(payload, projectileStack);
        return projectileStack;
    }

    private static boolean applyFuze(ItemStack projectileStack, StratagemProjectileStackSpec.FuzeSpec fuzeSpec) {
        Optional<Item> fuzeItem = BuiltInRegistries.ITEM.getOptional(fuzeSpec.id());
        if (fuzeItem.isEmpty() || fuzeItem.get() == Items.AIR) {
            return false;
        }

        ItemStack fuzeStack = new ItemStack(fuzeItem.get());
        fuzeSpec.timerTicks().ifPresent(timerTicks -> fuzeStack.set(CBCDataComponents.FUZE_TIMER, timerTicks));
        fuzeSpec.detonationDistance().ifPresent(distance -> fuzeStack.set(CBCDataComponents.DETONATION_DISTANCE, distance));
        projectileStack.set(CBCDataComponents.FUZE, ItemContainerContents.fromItems(List.of(fuzeStack)));
        return true;
    }

    private static boolean applyTracer(ItemStack projectileStack, StratagemProjectileStackSpec.TracerSpec tracerSpec) {
        Optional<Item> tracerItem = BuiltInRegistries.ITEM.getOptional(tracerSpec.id());
        if (tracerItem.isEmpty() || !CbcProjectileCatalog.isTracerItem(tracerItem.get())) {
            return false;
        }

        if (projectileStack.getItem() instanceof AutocannonAmmoItem ammo) {
            ammo.setTracer(projectileStack, true);
        } else if (projectileStack.getItem() instanceof AutocannonRoundItem) {
            projectileStack.set(CBCDataComponents.AUTOCANNON_TRACER, true);
        } else {
            projectileStack.set(CBCDataComponents.TRACER, ItemContainerContents.fromItems(List.of(new ItemStack(tracerItem.get()))));
        }
        return true;
    }

    private static boolean applyFluid(ServerLevel level, ItemStack projectileStack, StratagemProjectileStackSpec.FluidSpec fluidSpec) {
        Optional<Fluid> fluid = BuiltInRegistries.FLUID.getOptional(fluidSpec.id());
        if (fluid.isEmpty() || fluid.get() == Fluids.EMPTY || fluidSpec.amount() < 1) {
            return false;
        }
        if (CbcProjectileCatalog.FLUID_SHELL.equals(BuiltInRegistries.ITEM.getKey(projectileStack.getItem()))
                && fluidSpec.amount() > CbcProjectileCatalog.fluidShellCapacity()) {
            return false;
        }

        var patch = DataComponentPatch.builder();
        if (fluidSpec.potion().isPresent() || fluidSpec.bottleType().isPresent()) {
            String bottle = fluidSpec.bottleType().orElse(StratagemProjectileStackSpec.FluidSpec.DEFAULT_BOTTLE_TYPE);
            if (!CbcProjectileCatalog.isPotionFluid(fluidSpec.id()) || !StratagemProjectileStackSpec.FluidSpec.BOTTLE_TYPES.contains(bottle)) {
                return false;
            }
            if (fluidSpec.potion().isPresent()) {
                var holder = BuiltInRegistries.POTION.getHolder(fluidSpec.potion().get());
                if (holder.isEmpty()) return false;
                patch.set(DataComponents.POTION_CONTENTS, new PotionContents(holder.get()));
            }
            patch.set(AllDataComponents.POTION_FLUID_BOTTLE_TYPE, PotionFluid.BottleType.valueOf(bottle.toUpperCase(Locale.ROOT)));
        }
        EndFluidStack fluidStack = new EndFluidStack(fluid.get(), fluidSpec.amount(), patch.build());
        CompoundTag tag = fluidStack.writeTag(new CompoundTag(), level.registryAccess());
        projectileStack.set(CBCDataComponents.FLUID_CONTENT, CustomData.of(tag));
        return true;
    }

    private static ItemStack withDefaultFuzeIfNeeded(ItemStack projectileStack, ProjectileBlock<?> projectileBlock) {
        if (!(projectileBlock instanceof FuzedProjectileBlock<?, ?>)) {
            return projectileStack;
        }
        if (!projectileStack.getOrDefault(CBCDataComponents.FUZE, ItemContainerContents.EMPTY).copyOne().isEmpty()) {
            return projectileStack;
        }

        Item fuze = BuiltInRegistries.ITEM.get(DEFAULT_FUZE_ID);
        ItemStack copy = projectileStack.copy();
        copy.set(CBCDataComponents.FUZE, ItemContainerContents.fromItems(List.of(new ItemStack(fuze))));
        return copy;
    }
}
