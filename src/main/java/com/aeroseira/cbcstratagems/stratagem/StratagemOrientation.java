package com.aeroseira.cbcstratagems.stratagem;

import net.minecraft.world.phys.Vec3;

final class StratagemOrientation {
    private StratagemOrientation() {
    }

    // Editor +X is right and -Z is up/forward. Minecraft yaw zero looks south (+Z).
    static Vec3 toWorld(Vec3 offset, float throwerYaw) {
        double radians = Math.toRadians(throwerYaw);
        double sin = Math.sin(radians);
        double cos = Math.cos(radians);
        return new Vec3(-cos * offset.x + sin * offset.z, offset.y, -sin * offset.x - cos * offset.z);
    }
}
