package com.aeroseira.cbcstratagems.destruction;

import com.aeroseira.cbcstratagems.network.TacticalImpactPacket.Kind;
import com.aeroseira.cbcstratagems.registry.ModConfigs;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class RailcannonDestruction extends TacticalDestruction {
    private final Vec3 axis;
    private final Vec3 origin;

    private static final String ORIGIN = "cbc_stratagems:rail_origin";

    public static void recordOrigin(Entity projectile, Vec3 origin) {
        var tag = new CompoundTag();
        tag.putDouble("x", origin.x);
        tag.putDouble("y", origin.y);
        tag.putDouble("z", origin.z);
        projectile.getPersistentData().put(ORIGIN, tag);
    }

    RailcannonDestruction(ServerLevel level, Vec3 center, Entity direct, Entity owner, boolean destructive) {
        super(level, center, direct, owner, ModConfigs.RAILCANNON, destructive, true);
        var motion = direct == null ? Vec3.ZERO : direct.getDeltaMovement();
        axis = motion.lengthSqr() < 1e-6 ? new Vec3(0, -1, 0) : motion.normalize();
        var tag = direct == null ? null : direct.getPersistentData().getCompound(ORIGIN);
        origin = tag == null || tag.isEmpty() ? center.subtract(axis.scale(96))
                : new Vec3(tag.getDouble("x"), tag.getDouble("y"), tag.getDouble("z"));
    }

    @Override boolean eligible(BlockPos pos, BlockState state) {
        return settings.breakBlocks().get() && weak(pos, state) && !state.liquid();
    }

    @Override int impact() {
        fx(Kind.RAIL, center, List.of(origin), 0);
        if (!destructive) return 0;
        var blocks = new ArrayList<BlockPos>();
        var scar = ModConfigs.SCAR_RADIUS.get();
        var entry = center.add(axis.scale(.35));
        for (var pos : BlockPos.betweenClosed(BlockPos.containing(entry.subtract(scar, scar, scar)),
                BlockPos.containing(entry.add(scar, scar, scar)))) {
            if (pos.getCenter().distanceToSqr(entry) <= scar*scar && loaded(pos)
                    && eligible(pos, level.getBlockState(pos))) blocks.add(pos.immutable());
        }
        return apply(center, radius, blocks, new AABB(center, center).inflate(radius), entity -> {
            var box = entity.getBoundingBox();
            if (box.distanceToSqr(center) > radius * radius) return 0;
            var delta = box.getCenter().subtract(center);
            double along = delta.dot(axis);
            double transverse = delta.subtract(axis.scale(along)).length();
            if (box.distanceToSqr(center) <= 1.25*1.25 || transverse <= 1 + box.getXsize() / 2)
                return settings.damage().get();
            return along >= 0 && transverse <= 1 + along ? ModConfigs.SHOCK_DAMAGE.get() : 0;
        });
    }
}
