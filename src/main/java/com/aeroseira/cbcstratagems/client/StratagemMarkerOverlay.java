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
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector4f;

public final class StratagemMarkerOverlay {
    private StratagemMarkerOverlay() {
    }

    private static StratagemMarkerEntity focused;
    private static float screenFraction;

    public static void project(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        focused = null;
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.options.hideGui) return;
        var layout = StratagemUiTheme.marker();
        var eye = event.getCamera().getPosition();
        var matrix = new Matrix4f(event.getProjectionMatrix()).mul(event.getModelViewMatrix());
        double best = Double.POSITIVE_INFINITY;
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof StratagemMarkerEntity marker) || marker.isRemoved()) continue;
            var target = marker.lockedEntity();
            Vec3 base = target == null ? marker.getPosition(partial) : target.getPosition(partial).add(0, target.getBbHeight() * .5, 0);
            Vec3 top = marker.isAutoLockActive() ? marker.lockOrigin() : base.add(0, StratagemMarkerEntity.BEAM_HEIGHT, 0);
            if (top == null) continue;
            var a = clip(matrix, base.subtract(eye));
            var b = clip(matrix, top.subtract(eye));
            float dy = b.y - a.y;
            if (Math.abs(dy) < .00001f) continue;
            float t = -a.y / dy;
            if (t < 0 || t > 1) continue;
            var hit = a.lerp(b, t);
            if (hit.w <= .00001f || Math.abs(hit.z) > hit.w) continue;
            double distance = base.lerp(top, t).distanceTo(eye);
            float x = hit.x / hit.w;
            double angle = Math.atan(Math.abs(x) / event.getProjectionMatrix().m00());
            if (distance > layout.maxDistance() || angle > Math.toRadians(layout.maxAngleDegrees())) continue;
            double score = angle + distance * .000001;
            if (score < best) {
                best = score;
                focused = marker;
                screenFraction = (x + 1) * .5f;
            }
        }
    }

    private static Vector4f clip(Matrix4f matrix, Vec3 relative) {
        return matrix.transform(new Vector4f((float)relative.x, (float)relative.y, (float)relative.z, 1));
    }

    public static void onRenderGui(RenderGuiEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || focused == null || focused.isRemoved() || focused.level() != mc.level) return;
        renderMarker(event.getGuiGraphics(), mc.font, mc, focused, StratagemUiTheme.marker());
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
        Component countdown = Component.literal(Math.round(minecraft.player.distanceTo(marker)) + "m  ").append(
                countdownText(marker.remainingTicks(), marker.arrivalTicks(), marker.activeRemainingTicks()));
        ResourceLocation icon = StratagemUiTheme.icon(summary == null ? null : summary.icon(), layout.iconPlaceholder());

        int available = Math.max(1, graphics.guiWidth() - 2 * layout.edgePadding());
        int width = Math.min(available, Math.max(layout.width(), Math.max(layout.nameX() + font.width(name), layout.countdownX() + font.width(countdown)) + 4));
        int anchor = Math.round(screenFraction * graphics.guiWidth()) + layout.offsetX();
        int x = anchor + layout.gap();
        if (x + width > graphics.guiWidth() - layout.edgePadding()) x = anchor - width - layout.gap();
        int y = graphics.guiHeight() / 2 + layout.offsetY() - layout.height() / 2;
        x = Mth.clamp(x, layout.edgePadding(), graphics.guiWidth() - width - layout.edgePadding());
        y = Mth.clamp(y, layout.edgePadding(), graphics.guiHeight() - layout.height() - layout.edgePadding());

        graphics.fill(x, y, x + width, y + layout.height(), layout.backgroundColor());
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

        graphics.enableScissor(x, y, x + width, y + layout.height());
        graphics.drawString(font, name, x + layout.nameX(), y + layout.nameY(), 0xffffcb52, false);
        graphics.drawString(font, countdown, x + layout.countdownX(), y + layout.countdownY(), layout.countdownColor(), false);
        graphics.disableScissor();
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

    static Component countdownText(int remainingTicks, int arrivalTicks, int activeRemainingTicks) {
        if (remainingTicks > 0 || (arrivalTicks > 0 && arrivalTicks <= StratagemMarkerEntity.ARRIVAL_HOLD_TICKS / 2))
            return Component.translatable("overlay.cbc_stratagems.marker.countdown", formatClock(remainingTicks));
        if (activeRemainingTicks > 0)
            return Component.translatable("overlay.cbc_stratagems.marker.active", formatClock(activeRemainingTicks));
        return Component.translatable("overlay.cbc_stratagems.marker.impact");
    }

    private static String formatClock(int ticks) {
        int totalSeconds = Math.max(0, (ticks + 19) / 20);
        int seconds = totalSeconds % 60;
        return String.format(java.util.Locale.ROOT, "%02d:%02d", totalSeconds / 60, seconds);
    }

}
