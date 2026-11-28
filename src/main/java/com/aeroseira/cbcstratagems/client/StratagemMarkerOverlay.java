package com.aeroseira.cbcstratagems.client;

import com.aeroseira.cbcstratagems.client.ui.StratagemUiTheme;
import com.aeroseira.cbcstratagems.client.ui.StratagemUiTheme.MarkerOverlayLayout;
import com.aeroseira.cbcstratagems.entity.StratagemMarkerEntity;
import com.aeroseira.cbcstratagems.stratagem.StratagemDefinitionSummary;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

public final class StratagemMarkerOverlay {
    private StratagemMarkerOverlay() {
    }

    public static void onRenderGui(RenderGuiEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.options.hideGui || minecraft.player == null || minecraft.level == null) {
            return;
        }

        MarkerOverlayLayout currentLayout = StratagemUiTheme.marker();
        StratagemMarkerEntity marker = findFocusedMarker(minecraft, currentLayout);
        if (marker == null) {
            return;
        }

        renderMarker(event.getGuiGraphics(), minecraft.font, minecraft, marker, currentLayout);
    }

    private static StratagemMarkerEntity findFocusedMarker(Minecraft minecraft, MarkerOverlayLayout layout) {
        Vec3 eye = minecraft.player.getEyePosition();
        Vec3 look = minecraft.player.getViewVector(1.0F).normalize();
        double maxDistanceSqr = layout.maxDistance() * layout.maxDistance();
        double minDot = Math.cos(Math.toRadians(layout.maxAngleDegrees()));

        StratagemMarkerEntity best = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (Entity entity : minecraft.level.entitiesForRendering()) {
            if (!(entity instanceof StratagemMarkerEntity marker)) {
                continue;
            }

            Vec3 target = closestBeamPoint(marker, eye);
            Vec3 toMarker = target.subtract(eye);
            double distanceSqr = toMarker.lengthSqr();
            if (distanceSqr > maxDistanceSqr) {
                continue;
            }
            if (toMarker.lengthSqr() < 1.0E-6D) {
                continue;
            }

            double dot = look.dot(toMarker.normalize());
            if (dot < minDot) {
                continue;
            }

            double distanceScore = 1.0D - Math.min(1.0D, Math.sqrt(distanceSqr) / layout.maxDistance());
            double score = dot * 2.0D + distanceScore;
            if (score > bestScore) {
                best = marker;
                bestScore = score;
            }
        }
        return best;
    }

    private static Vec3 closestBeamPoint(StratagemMarkerEntity marker, Vec3 eye) {
        double y = Math.max(marker.getY(), Math.min(marker.getY() + 256.0D, eye.y()));
        return new Vec3(marker.getX(), y, marker.getZ());
    }

    private static void renderMarker(
            GuiGraphics graphics,
            Font font,
            Minecraft minecraft,
            StratagemMarkerEntity marker,
            MarkerOverlayLayout layout
    ) {
        StratagemDefinitionSummary summary = marker.stratagemId() == null ? null : StratagemClientState.get(marker.stratagemId()).orElse(null);
        Component name = markerName(marker, summary);
        Component countdown = countdownText(marker.remainingTicks(), marker.activeRemainingTicks());
        ResourceLocation icon = StratagemUiTheme.icon(summary == null ? null : summary.icon(), layout.iconPlaceholder());

        ScreenPoint screenPoint = projectBeamPoint(minecraft, graphics, marker, layout);
        if (screenPoint == null) {
            return;
        }

        int x = Math.round(screenPoint.x()) + layout.offsetX() - layout.width() / 2;
        int y = Math.round(screenPoint.y()) + layout.offsetY() - layout.height() / 2;
        x = Mth.clamp(x, layout.edgePadding(), graphics.guiWidth() - layout.width() - layout.edgePadding());
        y = Mth.clamp(y, layout.edgePadding(), graphics.guiHeight() - layout.height() - layout.edgePadding());

        graphics.fill(x, y, x + layout.width(), y + layout.height(), layout.backgroundColor());
        graphics.blit(
                icon,
                x + layout.iconX(),
                y + layout.iconY(),
                layout.iconSize(),
                layout.iconSize(),
                0.0F,
                0.0F,
                layout.iconSourceWidth(),
                layout.iconSourceHeight(),
                layout.iconTextureWidth(),
                layout.iconTextureHeight()
        );

        graphics.drawString(font, name, x + layout.nameX(), y + layout.nameY(), layout.nameColor(), false);
        graphics.drawString(font, countdown, x + layout.countdownX(), y + layout.countdownY(), layout.countdownColor(), false);
    }

    private static ScreenPoint projectBeamPoint(
            Minecraft minecraft,
            GuiGraphics graphics,
            StratagemMarkerEntity marker,
            MarkerOverlayLayout layout
    ) {
        Vec3 camera = minecraft.gameRenderer.getMainCamera().getPosition();
        Vec3 eye = minecraft.player.getEyePosition();
        Vec3 basePoint = closestBeamPoint(marker, eye);
        double beamY = Mth.clamp(basePoint.y() + layout.beamYoffset(), marker.getY(), marker.getY() + 256.0D);
        Vec3 relative = new Vec3(marker.getX(), beamY, marker.getZ()).subtract(camera);

        Vec3 forward = minecraft.player.getViewVector(1.0F).normalize();
        Vec3 worldUp = new Vec3(0.0D, 1.0D, 0.0D);
        Vec3 right = forward.cross(worldUp);
        if (right.lengthSqr() < 1.0E-6D) {
            right = new Vec3(1.0D, 0.0D, 0.0D);
        } else {
            right = right.normalize();
        }
        Vec3 up = right.cross(forward).normalize();

        double depth = relative.dot(forward);
        if (depth <= 0.05D) {
            return null;
        }

        int screenWidth = graphics.guiWidth();
        int screenHeight = graphics.guiHeight();
        double aspect = (double) screenWidth / Math.max(1, screenHeight);
        double fov = minecraft.options.fov().get();
        double tan = Math.tan(Math.toRadians(fov) * 0.5D);
        double horizontal = relative.dot(right);
        double vertical = relative.dot(up);

        float x = (float)(screenWidth * 0.5D + horizontal / (depth * tan * aspect) * screenWidth * 0.5D);
        float projectedY = (float)(screenHeight * 0.5D - vertical / (depth * tan) * screenHeight * 0.5D);
        return new ScreenPoint(x, projectedY);
    }

    private static Component markerName(StratagemMarkerEntity marker, StratagemDefinitionSummary summary) {
        if (summary != null) {
            return summary.name();
        }
        ResourceLocation stratagemId = marker.stratagemId();
        return stratagemId == null
                ? Component.translatable("entity.cbc_stratagems.stratagem_marker")
                : Component.literal(stratagemId.toString());
    }

    private static Component countdownText(int remainingTicks, int activeRemainingTicks) {
        if (remainingTicks <= 0) {
            if (activeRemainingTicks > 0) {
                return Component.translatable("overlay.cbc_stratagems.marker.active", formatClock(activeRemainingTicks));
            }
            return Component.translatable("overlay.cbc_stratagems.marker.impact");
        }

        return Component.translatable("overlay.cbc_stratagems.marker.countdown", formatClock(remainingTicks));
    }

    private static String formatClock(int ticks) {
        int totalSeconds = Math.max(0, ticks / 20);
        int seconds = totalSeconds % 60;
        return totalSeconds / 60 + ":" + (seconds < 10 ? "0" : "") + seconds;
    }

    private record ScreenPoint(float x, float y) {
    }
}
