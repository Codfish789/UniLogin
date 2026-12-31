package io.github.codfish789.unilogin.core.i18n;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.codfish789.unilogin.core.config.UniLoginConfig;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Server-side i18n dictionary (10 built-in locales + custom overrides from
 * {@code config/unilogin/lang/<locale>.json}). Fallback order: player locale (normalized) ->
 * {@code language.defaultLocale} -> {@code en_us}. Missing keys never leak as raw keys (generic
 * safe text is used and an ERROR is logged). Placeholder values are inserted once and never
 * re-parsed; unknown placeholders are kept literally.
 */
public final class I18n {
    public static final List<String> BUILTIN_LOCALES = io.github.codfish789.unilogin.core.util.J8.list("en_us", "zh_cn", "zh_tw", "ja_jp", "ko_kr",
            "ru_ru", "de_de", "fr_fr", "es_es", "pt_br");
    private static final String FALLBACK_KEY = "unilogin.error.generic";
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([A-Za-z0-9_]+)}");
    private static final Pattern COLOR_CODE = Pattern.compile("(?i)&([0-9a-fk-or])");
    private static final Pattern SECTION_CODE = Pattern.compile("(?i)\u00a7([0-9a-fk-or])");

    private final Map<String, Map<String, String>> builtin;
    private volatile Snapshot snapshot;

    private static final class Snapshot {
        final Map<String, Map<String, String>> dicts;
        final String defaultLocale;
        final boolean useClientLocale;
        final String announcement;
        final Path langDir;

        Snapshot(Map<String, Map<String, String>> dicts, String defaultLocale, boolean useClientLocale,
                 String announcement, Path langDir) {
            this.dicts = dicts;
            this.defaultLocale = defaultLocale;
            this.useClientLocale = useClientLocale;
            this.announcement = announcement;
            this.langDir = langDir;
        }
    }

    public I18n(UniLoginConfig config, Path gameDir, Consumer<String> warn, Consumer<String> error) {
        this.builtin = loadBuiltin(warn, error);
        reload(config, gameDir, warn, error);
    }

    private static Map<String, Map<String, String>> loadBuiltin(Consumer<String> warn, Consumer<String> error) {
        Map<String, Map<String, String>> out = new LinkedHashMap<>();
        for (String loc : BUILTIN_LOCALES) {
            String res = "/assets/unilogin/i18n/" + loc + ".json";
            try (InputStream in = I18n.class.getResourceAsStream(res)) {
                if (in == null) {
                    error.accept("missing built-in i18n resource: " + res);
                    out.put(loc, io.github.codfish789.unilogin.core.util.J8.map());
                    continue;
                }
                JsonObject obj = new JsonParser().parse(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
                Map<String, String> map = new LinkedHashMap<>();
                for (Map.Entry<String, JsonElement> e : obj.entrySet()) {
                    if (e.getValue().isJsonPrimitive() && e.getValue().getAsJsonPrimitive().isString()) {
                        map.put(e.getKey(), e.getValue().getAsString());
                    }
                }
                out.put(loc, Collections.unmodifiableMap(map));
            } catch (IOException | RuntimeException e) {
                error.accept("failed to load built-in i18n resource " + loc + ": " + e.getClass().getSimpleName());
                out.put(loc, io.github.codfish789.unilogin.core.util.J8.map());
            }
        }
        return Collections.unmodifiableMap(out);
    }

    /** Atomically rebuilds the effective dictionary (used at startup and by /unilogin reload). */
    public void reload(UniLoginConfig config, Path gameDir, Consumer<String> warn, Consumer<String> error) {
        Map<String, Map<String, String>> dicts = new LinkedHashMap<>();
        for (Map.Entry<String, Map<String, String>> e : builtin.entrySet()) {
            dicts.put(e.getKey(), new LinkedHashMap<>(e.getValue()));
        }
        String def = normalizeLocale(config.language.defaultLocale);
        if (!dicts.containsKey(def)) {
            def = "en_us";
        }
        Path langDir = gameDir.resolve(config.language.customLangDirectory).normalize();
        if (Files.isDirectory(langDir)) {
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(langDir, "*.json")) {
                for (Path p : stream) {
                    String file = p.getFileName().toString();
                    String loc = normalizeLocale(file.substring(0, file.length() - 5));
                    if (loc.isEmpty()) {
                        continue;
                    }
                    try {
                        JsonObject obj = new JsonParser().parse(io.github.codfish789.unilogin.core.util.J8.readString(p, StandardCharsets.UTF_8)).getAsJsonObject();
                        Map<String, String> target = dicts.computeIfAbsent(loc, k -> new LinkedHashMap<>());
                        for (Map.Entry<String, JsonElement> e : obj.entrySet()) {
                            JsonElement v = e.getValue();
                            if (v != null && v.isJsonPrimitive() && v.getAsJsonPrimitive().isString()) {
                                String s = v.getAsString();
                                if (s.length() <= 4096 && noIllegalControl(s, true)) {
                                    target.put(e.getKey(), s);
                                } else {
                                    warn.accept("custom language value ignored for key " + e.getKey());
                                }
                            } else {
                                warn.accept("custom language non-string value ignored for key " + e.getKey());
                            }
                        }
                    } catch (IOException | RuntimeException ex) {
                        warn.accept("custom language file ignored: " + file + " (" + ex.getClass().getSimpleName() + ")");
                    }
                }
            } catch (IOException e) {
                warn.accept("custom language directory unreadable: " + e.getClass().getSimpleName());
            }
        }
        Map<String, Map<String, String>> frozen = new LinkedHashMap<>();
        for (Map.Entry<String, Map<String, String>> e : dicts.entrySet()) {
            frozen.put(e.getKey(), Collections.unmodifiableMap(e.getValue()));
        }
        this.snapshot = new Snapshot(Collections.unmodifiableMap(frozen), def, config.language.useClientLocale,
                config.language.serverAnnouncement == null ? "" : config.language.serverAnnouncement, langDir);
    }

    /** Normalizes a locale tag: lowercase, '-' becomes '_' (no trimming beyond ASCII case). */
    public static String normalizeLocale(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.toLowerCase(Locale.ROOT).replace('-', '_');
    }

    public String defaultLocale() {
        return snapshot.defaultLocale;
    }

    public boolean useClientLocale() {
        return snapshot.useClientLocale;
    }

    public boolean hasLocale(String locale) {
        return snapshot.dicts.containsKey(normalizeLocale(locale));
    }

    public Map<String, String> builtinDictionary(String locale) {
        return builtin.getOrDefault(locale, io.github.codfish789.unilogin.core.util.J8.map());
    }

    public Map<String, String> effectiveDictionary(String locale) {
        return snapshot.dicts.getOrDefault(normalizeLocale(locale), io.github.codfish789.unilogin.core.util.J8.map());
    }

    /** Resolves the locale chain for a player: client locale (if allowed/known) -> default -> en_us. */
    public List<String> localeChain(String playerLocale) {
        List<String> chain = new ArrayList<>(3);
        Snapshot s = snapshot;
        if (s.useClientLocale) {
            String p = normalizeLocale(playerLocale);
            if (!p.isEmpty() && s.dicts.containsKey(p)) {
                chain.add(p);
            }
        }
        if (!chain.contains(s.defaultLocale)) {
            chain.add(s.defaultLocale);
        }
        if (!chain.contains("en_us")) {
            chain.add("en_us");
        }
        return chain;
    }

    /** Raw template lookup through the fallback chain; returns null when absent everywhere. */
    public String raw(String playerLocale, String key) {
        Snapshot s = snapshot;
        for (String loc : localeChain(playerLocale)) {
            String v = s.dicts.getOrDefault(loc, io.github.codfish789.unilogin.core.util.J8.map()).get(key);
            if (v != null) {
                return v;
            }
        }
        return null;
    }

    /**
     * Formats a message template: resolves the template through the fallback chain, substitutes
     * {@code {name}} placeholders from {@code args} once (no recursive substitution; unknown
     * placeholders are kept literally). {@code {prefix}} is auto-filled from
     * {@code unilogin.chat.prefix} when not explicitly provided.
     */
    public String format(String playerLocale, String key, Map<String, ?> args) {
        String template = raw(playerLocale, key);
        if (template == null) {
            template = raw(playerLocale, FALLBACK_KEY);
            if (template == null) {
                template = "Something went wrong. Please try again.";
            }
        }
        return substitute(template, args == null ? io.github.codfish789.unilogin.core.util.J8.map() : args, playerLocale);
    }

    public String format(String playerLocale, String key) {
        return format(playerLocale, key, io.github.codfish789.unilogin.core.util.J8.map());
    }

    private String substitute(String template, Map<String, ?> args, String locale) {
        Matcher m = PLACEHOLDER.matcher(template);
        StringBuilder sb = new StringBuilder(template.length() + 32);
        int last = 0;
        while (m.find()) {
            sb.append(template, last, m.start());
            String name = m.group(1);
            Object value;
            if (args.containsKey(name)) {
                value = args.get(name);
            } else if ("prefix".equals(name)) {
                String prefix = raw(locale, "unilogin.chat.prefix");
                value = prefix == null ? "" : prefix;
            } else {
                value = null;
            }
            if (value != null) {
                sb.append(value);
            } else {
                sb.append(m.group(0));
            }
            last = m.end();
        }
        sb.append(template, last, template.length());
        return sb.toString();
    }

    /** Preferred locale for server-rendered messages given a player's reported language. */
    public String effectiveLocale(String playerLocale) {
        return localeChain(playerLocale).get(0);
    }

    /** Removes Minecraft colour/format codes (&x and §x); invalid '&' sequences are kept literally. */
    public static String stripColors(String s) {
        if (s == null) {
            return null;
        }
        String out = COLOR_CODE.matcher(s).replaceAll("");
        return SECTION_CODE.matcher(out).replaceAll("");
    }

    /** Converts '&' colour/format codes into legacy '§' codes for 1.7.10-style rendering. */
    public static String toLegacy(String s) {
        if (s == null) {
            return null;
        }
        Matcher m = COLOR_CODE.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            m.appendReplacement(sb, Matcher.quoteReplacement("\u00a7" + m.group(1).toLowerCase(Locale.ROOT)));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static final Pattern BUTTON = Pattern.compile("\\[\\[([^|\\n\\r]+?)\\|(/[^|\\n\\r]+?)]]");

    /**
     * 1.6.4 / no-click fallback: expands {@code [[label|/command]]} into {@code label (/command)}
     * and strips colour codes so the plain text still shows the command.
     */
    public static String expandButtons(String s) {
        if (s == null) {
            return null;
        }
        Matcher m = BUTTON.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String label = stripColors(m.group(1));
            m.appendReplacement(sb, Matcher.quoteReplacement(label + " (" + m.group(2) + ")"));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /** Plain-text Challenge.title: current locale's gui.title, colour-stripped, no newlines, <=128 UTF-8 bytes. */
    public String titleFor(String playerLocale) {
        String raw = format(playerLocale, "unilogin.gui.title", io.github.codfish789.unilogin.core.util.J8.map());
        return truncateUtf8(stripColors(raw).replace("\r", "").replace("\n", " "), 128);
    }

    /** Plain-text Challenge.welcome from language.serverAnnouncement ({player} substituted), <=512 UTF-8 bytes. */
    public String welcomeFor(String playerLocale, String playerName) {
        String ann = snapshot.announcement;
        if (ann == null || ann.isEmpty()) {
            return "";
        }
        String plain = stripColors(ann);
        if (playerName != null) {
            plain = plain.replace("{player}", playerName);
        }
        return truncateUtf8(plain, 512);
    }

    public String announcement() {
        return snapshot.announcement;
    }

    /** Truncates a string to at most maxBytes UTF-8 bytes without splitting code points. */
    public static String truncateUtf8(String s, int maxBytes) {
        byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
        if (bytes.length <= maxBytes) {
            return s;
        }
        int end = s.length();
        while (end > 0 && s.substring(0, end).getBytes(StandardCharsets.UTF_8).length > maxBytes) {
            end--;
            if (end > 0 && Character.isLowSurrogate(s.charAt(end))) {
                end--;
            }
        }
        return s.substring(0, end);
    }

    private static boolean noIllegalControl(String s, boolean allowNewline) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < 0x20 && !(allowNewline && c == '\n')) {
                return false;
            }
            if (c == 0x7F) {
                return false;
            }
        }
        return true;
    }
}
