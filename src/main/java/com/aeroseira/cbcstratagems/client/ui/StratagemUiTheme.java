package com.aeroseira.cbcstratagems.client.ui;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.Reader;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;

/**
 * 屏幕 UI 主题：唯一的调色板来源，读取 assets 下 cbc_stratagems/ui/default.json 的 "screen" 段。
 * 资源包可覆盖该 JSON；解析失败时保留当前值并记日志。
 */
public final class StratagemUiTheme {
    private static final ResourceLocation THEME_FILE = CBCStratagems.id("cbc_stratagems/ui/default.json");

    private static volatile ScreenTheme screenTheme = ScreenTheme.DEFAULT;

    private StratagemUiTheme() {
    }

    public static ScreenTheme screen() {
        return screenTheme;
    }

    public static void registerReloadListener(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener(new SimplePreparableReloadListener<Void>() {
            @Override
            protected Void prepare(ResourceManager resourceManager, ProfilerFiller profiler) {
                try (Reader reader = resourceManager.openAsReader(THEME_FILE)) {
                    JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
                    screenTheme = ScreenTheme.fromJson(object(root, "screen"));
                } catch (Exception exception) {
                    CBCStratagems.LOGGER.warn("Failed to load stratagem UI theme {}, keeping current values", THEME_FILE, exception);
                }
                return null;
            }

            @Override
            protected void apply(Void prepared, ResourceManager resourceManager, ProfilerFiller profiler) {
            }
        });
    }

    private static JsonObject object(JsonObject root, String key) {
        JsonElement element = root.get(key);
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : new JsonObject();
    }

    private static int colorValue(JsonObject object, String key, int fallback) {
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
}
