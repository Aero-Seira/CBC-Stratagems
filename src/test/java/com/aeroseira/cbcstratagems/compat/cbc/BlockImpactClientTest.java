package com.aeroseira.cbcstratagems.compat.cbc;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mockStatic;

import com.aeroseira.cbcstratagems.stratagem.StratagemImpactEffect;
import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.Test;
import rbasamoyai.createbigcannons.block_hit_effects.BlockHitEffect;
import rbasamoyai.createbigcannons.block_hit_effects.BlockHitEffectsHandler;
import rbasamoyai.createbigcannons.effects.particles.impacts.SparkBurstParticleData;
import rbasamoyai.createbigcannons.network.CBCClientHandlers;
import rbasamoyai.createbigcannons.network.ClientboundPlayBlockHitEffectPacket;

class BlockImpactClientTest {
    @Test
    void nativeMaterialAndSparksAreScopedToOneReceivedHit() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var stone = new BlockHitEffect(List.of(ParticleTypes.ASH), List.of(ParticleTypes.SMOKE), null, null);
        var sparks = new SparkBurstParticleData(1, .95f, .85f, false, 30);
        var metal = new BlockHitEffect(List.of(sparks), List.of(sparks), null, null);
        var hit = new ClientboundPlayBlockHitEffectPacket(Blocks.STONE.defaultBlockState(), EntityType.ARROW,
                false, true, 0, 0, 0, 0, 8, 0);

        try (var materials = mockStatic(BlockHitEffectsHandler.class); var client = mockStatic(CBCClientHandlers.class)) {
            materials.when(() -> BlockHitEffectsHandler.getBlockProperties(Blocks.IRON_BLOCK.defaultBlockState())).thenReturn(metal);
            for (var mode : StratagemImpactEffect.values()) {
                client.when(() -> CBCClientHandlers.playBlockHitEffect(hit)).thenAnswer(call -> {
                    var selected = CbcBlockImpactClient.blockEffect(stone);
                    switch (mode) {
                        case DEFAULT -> assertSame(stone, selected);
                        case SPARKS -> assertEquals(List.of(sparks), selected.impactParticles());
                        case NONE -> assertTrue(selected.impactParticles().isEmpty());
                    }
                    return null;
                });
                CbcBlockImpactClient.play(new CbcBlockImpactPacket(hit, mode));
                client.verify(() -> CBCClientHandlers.playBlockHitEffect(hit));
                assertSame(stone, CbcBlockImpactClient.blockEffect(stone));
                client.reset();
            }
        }
    }
}
