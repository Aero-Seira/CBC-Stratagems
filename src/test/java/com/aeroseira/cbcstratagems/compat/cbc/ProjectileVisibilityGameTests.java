package com.aeroseira.cbcstratagems.compat.cbc;

import com.aeroseira.cbcstratagems.registry.ModEntityTypes;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import rbasamoyai.createbigcannons.index.CBCEntityTypes;
import rbasamoyai.createbigcannons.munitions.AbstractCannonProjectile;

@GameTestHolder("minecraft")
@PrefixGameTestTemplate(false)
public class ProjectileVisibilityGameTests {
    @GameTest(template = "bastion/mobs/empty")
    public static void projectileVisibility(GameTestHelper test) {
        for (var shell : CbcStrikeShells.SHELLS) checkModShell(test, shell.entity.get());
        checkModShell(test, CbcStrikeShells.HE_120MM_ENTITY.get());
        checkModShell(test, CbcStrikeShells.STRAFE_ENTITY.get());
        checkShell(test, CBCEntityTypes.FLUID_SHELL.get());
        checkShell(test, CBCEntityTypes.HE_SHELL.get());

        var beacon = ModEntityTypes.STRATAGEM_BEACON.get().create(test.getLevel());
        test.assertTrue(beacon.getType().clientTrackingRange() == 16, "beacon tracking range");
        test.assertTrue(beacon.shouldRenderAtSqrDistance(200 * 200) && !beacon.shouldRenderAtSqrDistance(256 * 256),
                "beacon render distance at default view scale");
        test.succeed();
    }

    private static void checkModShell(GameTestHelper test, EntityType<? extends AbstractCannonProjectile> type) {
        test.assertTrue(type.clientTrackingRange() == 64, type + " tracking range");
        checkShell(test, type);
    }

    private static void checkShell(GameTestHelper test, EntityType<? extends AbstractCannonProjectile> type) {
        var shell = type.create(test.getLevel());
        test.assertTrue(shell.shouldRenderAtSqrDistance(550 * 550) && !shell.shouldRenderAtSqrDistance(700 * 700),
                type + " render distance at default view scale");
        var hitbox = shell.getBoundingBox();
        var padded = hitbox.inflate(2);
        test.assertTrue(shell.getBoundingBoxForCulling().equals(padded), type + " stationary model padding");
        var motion = new Vec3(-6.25, 3, 0.5);
        shell.setDeltaMovement(motion);
        test.assertTrue(shell.getBoundingBoxForCulling().equals(padded.expandTowards(motion).expandTowards(motion.scale(-1))),
                type + " culling bounds cover motion on either side");
        test.assertTrue(shell.getBoundingBox().equals(hitbox), type + " collision bounds preserved");
    }
}
