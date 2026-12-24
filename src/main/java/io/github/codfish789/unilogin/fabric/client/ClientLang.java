package io.github.codfish789.unilogin.fabric.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.codfish789.unilogin.core.i18n.I18n;
import net.minecraft.client.MinecraftClient;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Client-side GUI translations loaded from the mod's own language resources
 * ({@code assets/unilogin/lang/<locale>.json}). Falls back to {@code en_us}; missing keys fall
 * back to a generic safe text (never a raw key). Colour/format codes are stripped before display.
 */
final class ClientLang {
    private ClientLang() {
    }

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([A-Za-z0-9_]+)}");
    private static final Map<String, Map<String, String>> CACHE = new LinkedHashMap<>();

    private static Map<String, String> load(String locale) {
        Map<String, String> cached = CACHE.get(locale);
        if (cached != null) {
            return cached;
        }
        Map<String, String> map = new LinkedHashMap<>();
        String res = "/assets/unilogin/lang/" + locale + ".json";
        try (InputStream in = ClientLang.class.getResourceAsStream(res)) {
            if (in != null) {
                JsonObject obj = new JsonParser().parse(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
                for (Map.Entry<String, JsonElement> e : obj.entrySet()) {
                    if (e.getValue().isJsonPrimitive() && e.getValue().getAsJsonPrimitive().isString()) {
                        map.put(e.getKey(), e.getValue().getAsString());
                    }
                }
            }
        } catch (Exception ignored) {
            // fall through to empty dictionary (en_us fallback below)
        }
        CACHE.put(locale, map);
        return map;
    }

    static String currentLocale() {
        try {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc != null && mc.options != null && mc.options.language != null) {
                return I18n.normalizeLocale(mc.options.language);
            }
        } catch (Throwable ignored) {
            // default
        }
        return "en_us";
    }

    static String raw(String key) {
        String loc = currentLocale();
        String v = load(loc).get(key);
        if (v == null) {
            v = load("en_us").get(key);
        }
        if (v == null) {
            v = load("en_us").get("unilogin.error.generic");
        }
        return v == null ? "" : I18n.stripColors(v);
    }

    static String t(String key, Map<String, ?> args) {
        String tpl = raw(key);
        Matcher m = PLACEHOLDER.matcher(tpl);
        StringBuilder sb = new StringBuilder();
        int last = 0;
        while (m.find()) {
            sb.append(tpl, last, m.start());
            Object v = args == null ? null : args.get(m.group(1));
            sb.append(v != null ? String.valueOf(v) : m.group(0));
            last = m.end();
        }
        sb.append(tpl, last, tpl.length());
        return sb.toString();
    }

    static String t(String key) {
        return t(key, io.github.codfish789.unilogin.core.util.J8.map());
    }
}
