package com.aeroseira.cbcstratagems.client.ui;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.Reader;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;

public final class StratagemUiTheme {
    private static final ResourceLocation THEME_FILE = CBCStratagems.id("cbc_stratagems/ui/default.json");

    static final ResourceLocation FALLBACK_ICON = CBCStratagems.id("textures/item/stratagem_device.png");
    private static final Map<ResourceLocation, Boolean> ICONS = new HashMap<>();
    private static Theme current = new Theme(ScreenTheme.DEFAULT, MarkerOverlayLayout.DEFAULT, InputOverlayTheme.DEFAULT);

    private record Theme(ScreenTheme screen, MarkerOverlayLayout marker, InputOverlayTheme input) {
    }

    private StratagemUiTheme() {
    }

    public static ScreenTheme screen() {
        return current.screen;
    }

    public static MarkerOverlayLayout marker() {
        return current.marker;
    }

    public static InputOverlayTheme input() {
        return current.input;
    }

    public static ResourceLocation icon(ResourceLocation requested, ResourceLocation placeholder) {
        return requested != null && ICONS.computeIfAbsent(requested,
                id -> Minecraft.getInstance().getResourceManager().getResource(id).isPresent()) ? requested : placeholder;
    }

    public static void registerReloadListener(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener(new SimplePreparableReloadListener<Theme>() {
            @Override
            protected Theme prepare(ResourceManager resourceManager, ProfilerFiller profiler) {
                try (Reader reader = resourceManager.openAsReader(THEME_FILE)) {
                    JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
                    ResourceLocation placeholder = resourceValue(root, "icon_placeholder", FALLBACK_ICON);
                    return new Theme(ScreenTheme.fromJson(object(root, "screen")), MarkerOverlayLayout.fromJson(root, placeholder),
                            InputOverlayTheme.fromJson(object(root, "input_overlay"), placeholder));
                } catch (Exception exception) {
                    CBCStratagems.LOGGER.warn("Failed to load stratagem UI theme {}, keeping current values", THEME_FILE, exception);
                }
                return null;
            }

            @Override
            protected void apply(Theme prepared, ResourceManager resourceManager, ProfilerFiller profiler) {
                ICONS.clear();
                if (prepared != null) {
                    current = prepared;
                }
            }
        });
    }

    private static JsonObject object(JsonObject root, String key) {
        JsonElement element = root.get(key);
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : new JsonObject();
    }

    static int colorValue(JsonObject object, String key, int fallback) {
        JsonElement element = object.get(key);
        if (element == null || !element.isJsonPrimitive()) {
            return fallback;
        }
        String value = element.getAsString();
        if (value.startsWith("#")) {
            value = value.substring(1);
        }
        try {
            long parsed = Long.parseLong(value, 16);
            return value.length() <= 6 ? (int)(0xFF000000L | parsed) : (int) parsed;
        } catch (NumberFormatException exception) {
            CBCStratagems.LOGGER.warn("Invalid color '{}' for UI theme key {}", element.getAsString(), key);
            return fallback;
        }
    }

    public record ScreenTheme(
            int background,
            int panel,
            int panelLight,
            int selected,
            int hovered,
            int text,
            int muted,
            int disabled,
            int accent,
            int danger
    ) {
        public static final ScreenTheme DEFAULT = new ScreenTheme(
                0xE80A0C0F,
                0xE016191F,
                0xE0212530,
                0xFF303A49,
                0xCC242A34,
                0xFFE8E8E8,
                0xFF9DA5B2,
                0xFF777D86,
                0xFFFFD04D,
                0xFFFF6666
        );

        private static ScreenTheme fromJson(JsonObject json) {
            ScreenTheme fallback = DEFAULT;
            return new ScreenTheme(
                    colorValue(json, "background_color", fallback.background),
                    colorValue(json, "panel_color", fallback.panel),
                    colorValue(json, "panel_light_color", fallback.panelLight),
                    colorValue(json, "selected_color", fallback.selected),
                    colorValue(json, "hovered_color", fallback.hovered),
                    colorValue(json, "text_color", fallback.text),
                    colorValue(json, "muted_color", fallback.muted),
                    colorValue(json, "disabled_color", fallback.disabled),
                    colorValue(json, "accent_color", fallback.accent),
                    colorValue(json, "danger_color", fallback.danger)
            );
        }
    }

    public record MarkerOverlayLayout(
            double maxDistance,
            double maxAngleDegrees,
            float anchorX,
            float anchorY,
            int offsetX,
            int offsetY,
            int edgePadding,
            int width,
            int height,
            int padding,
            int gap,
            int iconSize,
            int iconX,
            int iconY,
            int iconSourceWidth,
            int iconSourceHeight,
            int iconTextureWidth,
            int iconTextureHeight,
            int nameX,
            int nameY,
            int countdownX,
            int countdownY,
            int backgroundColor,
            int nameColor,
            int countdownColor,
            double beamYoffset,
            ResourceLocation iconPlaceholder
    ) {
        private static final MarkerOverlayLayout DEFAULT = new MarkerOverlayLayout(
                128.0D,
                12.0D,
                0.5F,
                0.62F,
                0,
                -8,
                4,
                124,
                26,
                3,
                5,
                16,
                4,
                5,
                32,
                32,
                32,
                32,
                25,
                3,
                25,
                14,
                0x99000000,
                0xFFFFFFFF,
                0xFFFF5555,
                8.0D,
                FALLBACK_ICON
        );

        private static MarkerOverlayLayout fromJson(JsonObject root, ResourceLocation placeholder) {
            JsonObject overlay = object(root, "marker_overlay");
            int width = intValue(overlay, "width", DEFAULT.width);
            int height = intValue(overlay, "height", DEFAULT.height);
            int padding = intValue(overlay, "padding", DEFAULT.padding);
            int gap = intValue(overlay, "gap", DEFAULT.gap);
            int iconSize = intValue(overlay, "icon_size", DEFAULT.iconSize);
            int iconX = intValue(overlay, "icon_x", padding);
            int iconY = intValue(overlay, "icon_y", Math.max(0, (height - iconSize) / 2));
            int textX = iconX + iconSize + gap;
            int nameY = intValue(overlay, "name_y", padding);
            return new MarkerOverlayLayout(
                    doubleValue(overlay, "max_distance", DEFAULT.maxDistance),
                    doubleValue(overlay, "max_angle_degrees", DEFAULT.maxAngleDegrees),
                    floatValue(overlay, "anchor_x", DEFAULT.anchorX),
                    floatValue(overlay, "anchor_y", DEFAULT.anchorY),
                    intValue(overlay, "offset_x", DEFAULT.offsetX),
                    intValue(overlay, "offset_y", DEFAULT.offsetY),
                    intValue(overlay, "edge_padding", DEFAULT.edgePadding),
                    width,
                    height,
                    padding,
                    gap,
                    iconSize,
                    iconX,
                    iconY,
                    intValue(overlay, "icon_source_width", DEFAULT.iconSourceWidth),
                    intValue(overlay, "icon_source_height", DEFAULT.iconSourceHeight),
                    intValue(overlay, "icon_texture_width", DEFAULT.iconTextureWidth),
                    intValue(overlay, "icon_texture_height", DEFAULT.iconTextureHeight),
                    intValue(overlay, "name_x", textX),
                    nameY,
                    intValue(overlay, "countdown_x", textX),
                    intValue(overlay, "countdown_y", nameY + 12),
                    colorValue(overlay, "background_color", DEFAULT.backgroundColor),
                    colorValue(overlay, "name_color", DEFAULT.nameColor),
                    colorValue(overlay, "countdown_color", DEFAULT.countdownColor),
                    doubleValue(overlay, "beam_y_offset", DEFAULT.beamYoffset),
                    resourceValue(overlay, "icon_placeholder", placeholder)
            );
        }
    }

    static ResourceLocation resourceValue(JsonObject object, String key, ResourceLocation fallback) {
        return object.has(key) ? ResourceLocation.parse(object.get(key).getAsString()) : fallback;
    }

    static int intValue(JsonObject object, String key, int fallback) {
        return object.has(key) ? object.get(key).getAsInt() : fallback;
    }

    private static double doubleValue(JsonObject object, String key, double fallback) {
        return object.has(key) ? object.get(key).getAsDouble() : fallback;
    }

    private static float floatValue(JsonObject object, String key, float fallback) {
        return object.has(key) ? object.get(key).getAsFloat() : fallback;
    }
}
