package com.aeroseira.cbcstratagems.compat.cbc;

import com.aeroseira.cbcstratagems.destruction.StrikeDestructionEvent;
import com.aeroseira.cbcstratagems.registry.ModConfigs;
import com.aeroseira.cbcstratagems.stratagem.StrikeImpactVfxPreset;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import rbasamoyai.createbigcannons.CreateBigCannons;
import rbasamoyai.createbigcannons.munitions.ShellExplosion;

@GameTestHolder("minecraft")
@PrefixGameTestTemplate(false)
public class DestructionBridgeGameTests {
    @GameTest(template = "bastion/mobs/empty", batch = "strike_bridge")
    public static void markedShellRouting(GameTestHelper test) {
        var level = test.getLevel();
        var center = Vec3.atCenterOf(test.absolutePos(BlockPos.ZERO).above(50));
        var owner = EntityType.COW.create(level);
        var source = EntityType.SNOWBALL.create(level);
        source.setOwner(owner);
        List<StrikeDestructionEvent> events = new ArrayList<>();
        Consumer<StrikeDestructionEvent> listener = events::add;
        NeoForge.EVENT_BUS.addListener(StrikeDestructionEvent.class, listener);
        boolean enabled = ModConfigs.destructionEnabled();
        try {
            var unmarked = event(level, center, source);
            CbcExplosionCompat.detonate(unmarked);
            intact(test, unmarked);
            for (var preset : StrikeImpactVfxPreset.values()) {
                CbcExplosionCompat.mark(source, preset);
                var e = event(level, center, source);
                CbcExplosionCompat.detonate(e);
                if (preset.nuclear()) {
                    intact(test, e);
                } else {
                    test.assertTrue(e.getAffectedEntities().isEmpty() && e.getAffectedBlocks().isEmpty(), "native lists cleared");
                    var payload = events.getLast();
                    double min = preset == StrikeImpactVfxPreset.HEAVY ? 11 : 21;
                    double max = preset == StrikeImpactVfxPreset.HEAVY ? 13 : 25;
                    test.assertTrue(payload.level() == level && payload.center().equals(center) && payload.preset() == preset
                            && payload.owner() == owner && payload.craterRadius() >= min && payload.craterRadius() <= max
                            && payload.outerRadius() == 2 * payload.craterRadius(), "strike event payload");
                    var duplicate = event(level, center, source);
                    CbcExplosionCompat.detonate(duplicate);
                    intact(test, duplicate);
                }
            }
            ModConfigs.DESTRUCTION_ENABLED.set(false);
            CbcExplosionCompat.mark(source, StrikeImpactVfxPreset.HEAVY);
            var disabled = event(level, center, source);
            CbcExplosionCompat.detonate(disabled);
            intact(test, disabled);
            test.assertTrue(events.size() == 2, "one event per supported, enabled impact");
        } finally {
            ModConfigs.DESTRUCTION_ENABLED.set(enabled);
            NeoForge.EVENT_BUS.unregister(listener);
        }
        test.succeed();
    }

    @GameTest(template = "bastion/mobs/empty", batch = "strike_commands")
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
            dispatcher.execute("cbcstratagems debug impactfx 500kg ~ ~ ~", source);
            test.assertTrue(events.isEmpty() && level.getBlockState(p).is(Blocks.STONE), "preview is VFX only");
            ModConfigs.DESTRUCTION_ENABLED.set(false);
            test.assertTrue(dispatcher.execute("cbcstratagems debug blast 380mm", source) == 0 && events.isEmpty()
                    && level.getBlockState(p).is(Blocks.STONE), "debug blast observes kill switch");
            ModConfigs.DESTRUCTION_ENABLED.set(true);
            dispatcher.execute("cbcstratagems debug blast 380mm", source);
            test.assertTrue(events.size() == 1 && events.getFirst().center().equals(center) && level.getBlockState(p).isAir(), "source position default");
            dispatcher.execute("cbcstratagems debug blast 500kg ~2 ~ ~", source);
            test.assertTrue(events.size() == 2 && events.getLast().center().equals(center.add(2, 0, 0)), "explicit position");
        } finally {
            ModConfigs.DESTRUCTION_ENABLED.set(enabled);
            NeoForge.EVENT_BUS.unregister(listener);
        }
        test.succeed();
    }

    @GameTest(template = "bastion/mobs/empty", batch = "strike_raycast")
    public static void nativeRaycastCannotTransformCraterWalls(GameTestHelper test) {
        var level = test.getLevel();
        var source = EntityType.SNOWBALL.create(level);
        var pos = Vec3.atCenterOf(test.absolutePos(BlockPos.ZERO).above(45));
        class Probe extends ShellExplosion {
            int edits;
            Probe(ServerLevel world, Entity shell, Vec3 p) {
                super(world, shell, null, p.x, p.y, p.z, 2, 2, false, BlockInteraction.DESTROY);
            }
            @Override public void editBlock(Level world, BlockPos p, BlockState block, FluidState fluid, float power) {
                edits++;
            }
        }
        var nativeBlast = new Probe(level, source, pos);
        CreateBigCannons.handleCustomExplosion(level, nativeBlast);
        test.assertTrue(nativeBlast.edits > 0, "CBC visited the pre-Detonate transformation hook");
        CbcExplosionCompat.mark(source, StrikeImpactVfxPreset.HEAVY);
        var claimed = new Probe(level, source, pos);
        CreateBigCannons.handleCustomExplosion(level, claimed);
        test.assertTrue(claimed.edits == 0 && claimed.getToBlow().isEmpty(), "claimed blast skips early transformations and late terrain edits");
        test.succeed();
    }

    private static ExplosionEvent.Detonate event(ServerLevel level, Vec3 center, Entity source) {
        var blast = new ShellExplosion(level, source, level.damageSources().explosion(source, null),
                center.x, center.y, center.z, 4, 4, false, Explosion.BlockInteraction.DESTROY);
        blast.getToBlow().add(BlockPos.containing(center));
        return new ExplosionEvent.Detonate(level, blast, new ArrayList<>(List.of(source)));
    }

    private static void intact(GameTestHelper test, ExplosionEvent.Detonate e) {
        test.assertTrue(e.getAffectedBlocks().size() == 1 && e.getAffectedEntities().size() == 1, "native lists preserved");
    }
}
