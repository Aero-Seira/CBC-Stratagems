// SPDX-License-Identifier: MIT
package com.aeroseira.cbcstratagems.client.vfx;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import org.lwjgl.opengl.GL30;

/** Private, nearest-sampled snapshots. The read FBO supplies resolved color and intact world depth. */
final class ImpactSceneCopy {
    private int color, depth, width, height;

    boolean resized(RenderTarget target) {
        return width != 0 && (width != target.width || height != target.height);
    }

    void release() {
        if (color != 0) GlStateManager._deleteTexture(color);
        if (depth != 0) GlStateManager._deleteTexture(depth);
        color = depth = width = height = 0;
    }

    int captureDepth(RenderTarget target) {
        if (!canRead(target) || resized(target)) return 0;
        int previous = GL30.glGetInteger(GL30.GL_TEXTURE_BINDING_2D);
        try {
            if (depth == 0) {
                width = target.width;
                height = target.height;
                depth = allocate(GL30.GL_DEPTH_COMPONENT24, GL30.GL_DEPTH_COMPONENT, GL30.GL_UNSIGNED_INT);
            }
            if (depth != 0) copy(depth);
            return depth;
        } finally {
            GlStateManager._bindTexture(previous);
        }
    }

    // Each dome refracts the already-composited color. All domes share one immutable depth snapshot.
    int captureColor(RenderTarget target) {
        if (!canRead(target) || resized(target)) return 0;
        int previous = GL30.glGetInteger(GL30.GL_TEXTURE_BINDING_2D);
        try {
            if (color == 0) color = allocate(GL30.GL_RGBA8, GL30.GL_RGBA, GL30.GL_UNSIGNED_BYTE);
            if (color != 0) copy(color);
            return color;
        } finally {
            GlStateManager._bindTexture(previous);
        }
    }

    private static boolean canRead(RenderTarget target) {
        return target.useDepth && target.width > 0 && target.height > 0
                && matchesTarget(target.frameBufferId, GL30.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING),
                        GL30.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING), GL30.glGetInteger(GL30.GL_SAMPLE_BUFFERS))
                && GL30.glCheckFramebufferStatus(GL30.GL_READ_FRAMEBUFFER) == GL30.GL_FRAMEBUFFER_COMPLETE;
    }

    static boolean matchesTarget(int expected, int read, int draw, int sampleBuffers) {
        return expected > 0 && read == expected && draw == expected && sampleBuffers == 0;
    }

    private int allocate(int internalFormat, int format, int type) {
        int id = GlStateManager._genTexture();
        GlStateManager._bindTexture(id);
        GlStateManager._texParameter(GL30.GL_TEXTURE_2D, GL30.GL_TEXTURE_MIN_FILTER, GL30.GL_NEAREST);
        GlStateManager._texParameter(GL30.GL_TEXTURE_2D, GL30.GL_TEXTURE_MAG_FILTER, GL30.GL_NEAREST);
        GlStateManager._texImage2D(GL30.GL_TEXTURE_2D, 0, internalFormat, width, height, 0, format, type, null);
        if (GlStateManager._getTexLevelParameter(GL30.GL_TEXTURE_2D, 0, GL30.GL_TEXTURE_WIDTH) == width) return id;
        GlStateManager._deleteTexture(id);
        return 0;
    }

    private void copy(int texture) {
        GlStateManager._bindTexture(texture);
        GlStateManager._glCopyTexSubImage2D(GL30.GL_TEXTURE_2D, 0, 0, 0, 0, 0, width, height);
    }
}
