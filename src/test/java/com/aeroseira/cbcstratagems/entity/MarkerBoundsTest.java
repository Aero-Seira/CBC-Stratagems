package com.aeroseira.cbcstratagems.entity;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;

class MarkerBoundsTest {
    @Test
    void includesTargetAboveTheMarkerAndItsSkyEndpoint() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var marker = mock(StratagemMarkerEntity.class, CALLS_REAL_METHODS);
        var target = mock(net.minecraft.world.entity.LivingEntity.class);
        doReturn(new AABB(0, 0, 0, .2, .2, .2)).when(marker).getBoundingBox();
        doReturn(target).when(marker).lockedEntity();
        doReturn(true).when(marker).isAutoLockActive();
        when(target.getBoundingBox()).thenReturn(new AABB(310, 12, 7, 311, 15, 8));
        when(target.distanceTo(marker)).thenReturn(311f);
        var origin = new net.minecraft.world.phys.Vec3(-42.25, 111.5, -23);
        doReturn(origin).when(marker).lockOrigin();
        doReturn(net.minecraft.world.phys.Vec3.ZERO).when(marker).position();
        var bounds = marker.getBoundingBoxForCulling();
        assertTrue(bounds.contains(310.5, 13.5, 7.5));
        assertTrue(bounds.contains(origin));
        assertTrue(marker.shouldRenderAtSqrDistance(312 * 312));
    }

    @Test
    void includesBeamWhenOnlyItsTipIsInView() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var marker = mock(StratagemMarkerEntity.class, CALLS_REAL_METHODS);
        doReturn(null).when(marker).lockedEntity();
        doReturn(false).when(marker).isAutoLockActive();
        var body = new AABB(-3.6, -40, 7.4, -3.4, -39.8, 7.6);
        doReturn(body).when(marker).getBoundingBox();
        var bounds = marker.getBoundingBoxForCulling();
        assertTrue(bounds.contains(-2.79, 215.99, 8.21));
        assertTrue(bounds.contains(-3.5, -40, 7.5));
        assertFalse(bounds.contains(-3.5, -41, 7.5));
    }
}
