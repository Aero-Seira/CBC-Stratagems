// SPDX-License-Identifier: MIT
package com.aeroseira.cbcstratagems.client.vfx;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import net.minecraft.client.renderer.ShaderInstance;
import org.lwjgl.opengl.GL30;

/** Private, nearest-sampled snapshots. The read FBO supplies resolved color and intact world depth. */
final class ImpactSceneCopy {
    private int color, depth, width, height;

    void discardIfResized(RenderTarget target, ShaderInstance shader) {
        if (width != 0 && (width != target.width || height != target.height)) release(shader);
    }

    void release(ShaderInstance shader) {
        if (shader != null) {
            shader.setSampler("SceneColor", null);
            shader.setSampler("SceneDepth", null);
        }
        if (color != 0) GlStateManager._deleteTexture(color);
        if (depth != 0) GlStateManager._deleteTexture(depth);
        color = depth = width = height = 0;
    }

    boolean capture(RenderTarget target, ShaderInstance shader) {
        if (!target.useDepth || target.width <= 0 || target.height <= 0
                || GL30.glCheckFramebufferStatus(GL30.GL_READ_FRAMEBUFFER) != GL30.GL_FRAMEBUFFER_COMPLETE
                || GL30.glGetInteger(GL30.GL_SAMPLES) > 1) return false;
        int previous = GL30.glGetInteger(GL30.GL_TEXTURE_BINDING_2D);
        try {
            if (width == 0) {
                width = target.width;
                height = target.height;
                color = allocate(GL30.GL_RGBA8, GL30.GL_RGBA, GL30.GL_UNSIGNED_BYTE);
                depth = allocate(GL30.GL_DEPTH_COMPONENT24, GL30.GL_DEPTH_COMPONENT, GL30.GL_UNSIGNED_INT);
                shader.setSampler("SceneColor", color);
                shader.setSampler("SceneDepth", depth);
            }
            if (color == 0 || depth == 0) return false;
            copy(color);
            copy(depth);
            return true;
        } finally {
            GlStateManager._bindTexture(previous);
        }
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
