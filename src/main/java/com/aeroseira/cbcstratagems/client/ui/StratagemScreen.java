package com.aeroseira.cbcstratagems.client.ui;

import com.aeroseira.cbcstratagems.registry.ModSoundEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;

/**
 * 本模组 Screen 的统一基类：背景、标题、右上角关闭提示、打开/关闭音效和主题入口。
 */
public abstract class StratagemScreen extends Screen {
    protected static final int MARGIN = 18;

    protected StratagemScreen(Component title) {
        super(title);
        playUiSound(ModSoundEvents.UI_OPEN.get());
    }

    protected void renderChrome(GuiGraphics graphics) {
        renderChrome(graphics, this.width, this.height);
    }

    protected void renderChrome(GuiGraphics graphics, int width, int height) {
        StratagemUiTheme.ScreenTheme theme = StratagemUiTheme.screen();
        graphics.fill(0, 0, width, height, theme.background());
        graphics.drawString(this.font, this.title, MARGIN, 10, theme.text(), false);
        Component hint = Component.translatable("screen.cbc_stratagems.common.close_hint");
        graphics.drawString(this.font, hint, width - MARGIN - this.font.width(hint), 10, theme.muted(), false);
    }

    protected StratagemUiTheme.ScreenTheme theme() {
        return StratagemUiTheme.screen();
    }

    @Override
    public void onClose() {
        playUiSound(ModSoundEvents.UI_CLOSE.get());
        super.onClose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static void playUiSound(SoundEvent sound) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.getSoundManager() != null) {
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(sound, 1.0F));
        }
    }
}
