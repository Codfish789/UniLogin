package io.github.codfish789.unilogin.core.i18n;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server-side translation registry. Loads the ten built-in locales from the classpath and merges
 * optional flat-JSON overrides from {@code language.customLangDirectory}. Never throws on bad
 * user data; only logs warnings.
 */
public final class I18n {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");
    public static final List<String> BUILTIN = Collections.unmodifiableList(Arrays.asList(
            "en_us", "zh_cn", "zh_tw", "ja_jp", "ko_kr", "ru_ru", "de_de", "fr_fr", "es_es", "pt_br"));

    private final Map<String, Map<String, String>> dictionaries = new HashMap<>();
    private final String defaultLocale;

    public I18n(String configuredDefault, Path gameDir, String customDir) {
        this.defaultLocale = resolveLocale(configuredDefault);
        for (String loc : BUILTIN) {
            Map<String, String> map = loadResource(loc);
            if (!map.isEmpty()) {
                dictionaries.put(loc, map);
            }
        }
        if (!dictionaries.containsKey("en_us")) {
            LOG.error("UniLogin built-in en_us dictionary is missing from the jar");
        }
        loadCustom(gameDir, customDir);
    }

    private static Map<String, String> loadResource(String locale) {
        String name = "assets/unilogin/i18n/" + locale + ".json";
        ClassLoader cl = I18n.class.getClassLoader();
        try (InputStream in = cl.getResourceAsStream(name)) {
            if (in == null) {
                return new LinkedHashMap<>();
            }
            try (Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                return readFlat(JsonParser.parseReader(reader));
            }
        } catch (Exception e) {
            LOG.warn("UniLogin failed to load built-in locale {}: {}", locale, e.getClass().getSimpleName());
            return new LinkedHashMap<>();
        }
    }

    private static Map<String, String> readFlat(JsonElement root) {
        Map<String, String> out = new LinkedHashMap<>();
        if (root == null || !root.isJsonObject()) {
            return out;
        }
        JsonObject obj = root.getAsJsonObject();
        for (Map.Entry<String, JsonElement> e : obj.entrySet()) {
            if (e.getValue().isJsonPrimitive() && e.getValue().getAsJsonPrimitive().isString()) {
                out.put(e.getKey(), e.getValue().getAsString());
            }
        }
        return out;
    }

    private void loadCustom(Path gameDir, String customDir) {
        if (customDir == null || customDir.trim().isEmpty()) {
            return;
        }
        Path dir;
        try {
            dir = gameDir == null ? Path.of(customDir) : gameDir.resolve(customDir).normalize();
        } catch (Exception e) {
            LOG.warn("UniLogin custom lang directory is invalid; ignoring");
            return;
        }
        if (!Files.isDirectory(dir)) {
            return;
        }
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, "*.json")) {
            for (Path file : stream) {
                String name = file.getFileName().toString();
                String loc = normalize(name.substring(0, name.length() - 5));
                try {
                    String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
                    JsonElement root = JsonParser.parseString(text);
                    if (!root.isJsonObject()) {
                        LOG.warn("UniLogin custom locale {} ignored: not a flat JSON object", loc);
                        continue;
                    }
                    Map<String, String> custom = new LinkedHashMap<>();
                    for (Map.Entry<String, JsonElement> e : root.getAsJsonObject().entrySet()) {
                        JsonElement v = e.getValue();
                        if (v.isJsonPrimitive() && v.getAsJsonPrimitive().isString()) {
                            String val = v.getAsString();
                            if (val.length() <= 8192 && !hasForbiddenControl(val)) {
                                custom.put(e.getKey(), val);
                            }
                        }
                    }
                    if (!custom.isEmpty()) {
                        Map<String, String> target = dictionaries.computeIfAbsent(loc, k -> new LinkedHashMap<>());
                        target.putAll(custom);
                    }
                } catch (Exception e) {
                    LOG.warn("UniLogin custom locale {} ignored: invalid JSON", loc);
                }
            }
        } catch (IOException e) {
            LOG.warn("UniLogin could not read custom lang directory");
        }
    }

    private static boolean hasForbiddenControl(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c < 0x20 && c != '\n' && c != '\t') || c == 0x7f) {
                return true;
            }
        }
        return false;
    }

    public static String normalize(String locale) {
        if (locale == null) {
            return "";
        }
        return locale.toLowerCase(Locale.ROOT).replace('-', '_');
    }

    /** Resolve a locale through player locale -> default -> en_us, returning the first present. */
    public String resolveLocale(String requested) {
        String norm = normalize(requested);
        if (!norm.isEmpty() && dictionaries.containsKey(norm)) {
            return norm;
        }
        if (dictionaries.containsKey(defaultLocale)) {
            return defaultLocale;
        }
        return "en_us";
    }

    public String defaultLocale() {
        return defaultLocale;
    }

    public boolean hasLocale(String locale) {
        return dictionaries.containsKey(normalize(locale));
    }

    /** Raw template (no placeholder substitution, &amp; codes intact). */
    public String template(String requestedLocale, String key) {
        String loc = resolveLocale(requestedLocale);
        Map<String, String> map = dictionaries.get(loc);
        String val = map == null ? null : map.get(key);
        if (val == null) {
            Map<String, String> en = dictionaries.get("en_us");
            val = en == null ? null : en.get(key);
        }
        if (val == null) {
            LOG.error("UniLogin missing i18n key in built-in dictionaries: {}", key);
            return "";
        }
        return val;
    }

    /**
     * Render a key with placeholder pairs ({@code name1, value1, name2, value2, ...}). Only the
     * supplied placeholders are replaced; values are never recursively re-expanded.
     */
    public String text(String requestedLocale, String key, Object... placeholders) {
        String template = template(requestedLocale, key);
        return fill(template, placeholders);
    }

    public static String fill(String template, Object... placeholders) {
        if (placeholders == null || placeholders.length < 2) {
            return template;
        }
        String out = template;
        for (int i = 0; i + 1 < placeholders.length; i += 2) {
            String name = String.valueOf(placeholders[i]);
            String value = String.valueOf(placeholders[i + 1]);
            out = out.replace("{" + name + "}", value);
        }
        return out;
    }

    /** Strip {@code &x} formatting codes and button markers, leaving plain user-visible text. */
    public String plain(String requestedLocale, String key, Object... placeholders) {
        return stripFormatting(text(requestedLocale, key, placeholders));
    }

    public static String stripFormatting(String legacy) {
        StringBuilder sb = new StringBuilder(legacy.length());
        for (int i = 0; i < legacy.length(); i++) {
            char c = legacy.charAt(i);
            // Unified UI style v1: &#RRGGBB true-colour tokens (also stripped for plain text).
            if (c == '&' && i + 8 <= legacy.length() && legacy.charAt(i + 1) == '#') {
                boolean hex = true;
                for (int j = i + 2; j < i + 8; j++) {
                    char h = legacy.charAt(j);
                    if (!((h >= '0' && h <= '9') || (h >= 'a' && h <= 'f') || (h >= 'A' && h <= 'F'))) {
                        hex = false;
                        break;
                    }
                }
                if (hex) {
                    i += 7;
                    continue;
                }
            }
            if (c == '&' && i + 1 < legacy.length() && isFormatCode(legacy.charAt(i + 1))) {
                i++;
                continue;
            }
            sb.append(c);
        }
        // Button markers: [[label|/command]] -> label (label may itself be "[Window login]").
        String s = sb.toString();
        s = java.util.regex.Pattern.compile("\\[\\[(.*?)\\|([^\\[\\]]*?)\\]\\]").matcher(s).replaceAll("$1");
        s = s.replace("[[", "").replace("]]", "");
        return s;
    }

    public static boolean isFormatCode(char c) {
        return "0123456789abcdefklmnorABCDEFKLMNOR".indexOf(c) >= 0;
    }

    /** All keys present in a locale (built-in); used by tests. */
    public Map<String, String> snapshot(String locale) {
        Map<String, String> map = dictionaries.get(normalize(locale));
        return map == null ? Collections.emptyMap() : new LinkedHashMap<>(map);
    }

    public List<String> locales() {
        return new ArrayList<>(BUILTIN);
    }
}
