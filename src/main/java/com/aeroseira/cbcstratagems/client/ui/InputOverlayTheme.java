package com.aeroseira.cbcstratagems.client.ui;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.stratagem.StratagemCommand;
import com.google.gson.JsonObject;
import java.util.EnumMap;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

public record InputOverlayTheme(
        int x, int y, int width, int padding, int gap, int rowGap, int iconSize, int arrowSize, int arrowGap, int maxRows,
        int background, int header, int text, int muted, int accent, int danger, int errorBackground,
        ResourceLocation iconPlaceholder, Map<StratagemCommand, ResourceLocation> arrows
) {
    static final InputOverlayTheme DEFAULT = fromJson(new JsonObject(), StratagemUiTheme.FALLBACK_ICON);

    static InputOverlayTheme fromJson(JsonObject json, ResourceLocation placeholder) {
        Map<StratagemCommand, ResourceLocation> arrows = new EnumMap<>(StratagemCommand.class);
        for (StratagemCommand direction : StratagemCommand.values()) {
            String key = "arrow_" + direction.getSerializedName();
            arrows.put(direction, StratagemUiTheme.resourceValue(json, key, CBCStratagems.id("textures/ui/" + key + ".png")));
        }
        return new InputOverlayTheme(
                size(json, "x", 8, 0, 1024), size(json, "y", 30, 0, 1024),
                size(json, "width", 188, 96, 512), size(json, "padding", 3, 1, 12),
                size(json, "gap", 6, 1, 16), size(json, "row_gap", 1, 0, 8),
                size(json, "icon_size", 32, 8, 64), size(json, "arrow_size", 9, 4, 24),
                size(json, "arrow_gap", 2, 0, 8), size(json, "max_rows", 7, 1, 32),
                StratagemUiTheme.colorValue(json, "background_color", 0xCB141719),
                StratagemUiTheme.colorValue(json, "header_color", 0xEB26292C),
                StratagemUiTheme.colorValue(json, "text_color", 0xFFFFFFFF),
                StratagemUiTheme.colorValue(json, "muted_color", 0xFF909393),
                StratagemUiTheme.colorValue(json, "accent_color", 0xFFFFD04D),
                StratagemUiTheme.colorValue(json, "danger_color", 0xFFFF6860),
                StratagemUiTheme.colorValue(json, "error_background_color", 0xEF461919),
                StratagemUiTheme.resourceValue(json, "icon_placeholder", placeholder), Map.copyOf(arrows));
    }

    private static int size(JsonObject json, String key, int fallback, int min, int max) {
        return Mth.clamp(StratagemUiTheme.intValue(json, key, fallback), min, max);
    }
}
