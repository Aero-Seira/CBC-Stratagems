package com.aeroseira.cbcstratagems.compat.cbc;

import com.aeroseira.cbcstratagems.stratagem.StratagemImpactEffect;
import java.util.List;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import rbasamoyai.createbigcannons.block_hit_effects.BlockHitEffect;
import rbasamoyai.createbigcannons.block_hit_effects.BlockHitEffectsHandler;
import rbasamoyai.createbigcannons.block_hit_effects.ProjectileHitEffectsHandler;
import rbasamoyai.createbigcannons.block_hit_effects.ProjectileParticleEffectModifiers;
import rbasamoyai.createbigcannons.effects.particles.impacts.DebrisMatterParticleData;
import rbasamoyai.createbigcannons.effects.particles.impacts.SparkBurstParticleData;
import rbasamoyai.createbigcannons.network.CBCClientHandlers;

/** Scoped to synchronous playback on the client thread, including CBC's fallback for unconfigured blocks. */
public final class CbcBlockImpactClient {
    private static CbcBlockImpactPacket playing;

    private CbcBlockImpactClient() {}

    static void play(CbcBlockImpactPacket packet) {
        var previous = playing;
        playing = packet.effect() == StratagemImpactEffect.DEFAULT ? null : packet;
        try {
            CBCClientHandlers.playBlockHitEffect(packet.hit());
        } finally {
            playing = previous;
        }
    }

    public static BlockHitEffect blockEffect(BlockHitEffect original) {
        if (playing == null || original == null) return original;
        var particles = particles();
        return new BlockHitEffect(particles, particles, original.impactSound(), original.deflectSound());
    }

    private static List<ParticleOptions> particles() {
        if (playing.effect() == StratagemImpactEffect.NONE) return List.of();
        var metal = BlockHitEffectsHandler.getBlockProperties(Blocks.IRON_BLOCK.defaultBlockState());
        if (metal != null) {
            var options = playing.hit().deflect() ? metal.deflectParticles() : metal.impactParticles();
            var sparks = options.stream().filter(SparkBurstParticleData.class::isInstance).toList();
            if (!sparks.isEmpty()) return sparks;
        }
        return List.of(new SparkBurstParticleData(1f, 0.95f, 0.85f, false, 30));
    }

    public static boolean emitFallback(Level level, ParticleOptions original, boolean force,
                                       double x, double y, double z, double dx, double dy, double dz) {
        if (playing == null) return true;
        // CBC always emits debris matter first, followed by optional smoke. Replace the group once.
        if (original instanceof DebrisMatterParticleData) {
            var hit = playing.hit();
            var properties = ProjectileHitEffectsHandler.getProperties(hit.entityType());
            for (var particle : particles()) {
                var scaled = ProjectileParticleEffectModifiers.applyEffects(particle, hit.entityType(), hit.blockState(), properties);
                level.addParticle(scaled, force, x, y, z, dx, dy, dz);
            }
        }
        return false;
    }
}
