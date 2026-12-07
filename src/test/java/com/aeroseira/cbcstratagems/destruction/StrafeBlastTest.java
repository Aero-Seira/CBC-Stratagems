package com.aeroseira.cbcstratagems.destruction;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import org.junit.jupiter.api.Test;

class StrafeBlastTest {
    @Test
    void hardnessAndContextualResistanceMustBothBeStrictlyBelowDirt() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var level = mock(ServerLevel.class);
        var state = mock(BlockState.class);
        var blast = mock(Explosion.class);
        var pos = BlockPos.ZERO;
        when(state.getFluidState()).thenReturn(Fluids.EMPTY.defaultFluidState());
        when(state.getDestroySpeed(level, pos)).thenReturn(Math.nextDown(.5F));
        when(state.getExplosionResistance(level, pos, blast)).thenReturn(.5F, Math.nextDown(.5F));
        assertFalse(StrafeBlast.fragile(level, pos, state, blast));
        assertTrue(StrafeBlast.fragile(level, pos, state, blast));
        when(state.getDestroySpeed(level, pos)).thenReturn(.5F, -1F, 0F);
        assertFalse(StrafeBlast.fragile(level, pos, state, blast));
        assertFalse(StrafeBlast.fragile(level, pos, state, blast));
        assertTrue(StrafeBlast.fragile(level, pos, state, blast));
        when(state.is(BlockTags.DIRT)).thenReturn(true, false);
        assertFalse(StrafeBlast.fragile(level, pos, state, blast));
        when(state.getFluidState()).thenReturn(Fluids.WATER.defaultFluidState());
        assertFalse(StrafeBlast.fragile(level, pos, state, blast));
    }
}
