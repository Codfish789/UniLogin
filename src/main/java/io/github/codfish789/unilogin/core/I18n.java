package io.github.codfish789.unilogin.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Server-side i18n: 10 built-in locales, custom overrides, placeholder substitution,
 * {@code &} formatting codes and {@code [[label|/command]]} buttons (RUNTIME §9, I18N_KEYS §2/§4).
 * Never depends on Minecraft classes so it can be unit-tested and reused by the client renderer.
 */
public final class I18n {
    public static final List<String> BUILTIN_LOCALES = Collections.unmodifiableList(Arrays.asList(
            "en_us", "zh_cn", "zh_tw", "ja_jp", "ko_kr", "ru_ru", "de_de", "fr_fr", "es_es", "pt_br"));
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([A-Za-z0-9_]+)}");
    private static final String SAFE_BUTTON_COMMAND = "^(/[A-Za-z0-9_]+(?: gui)?)$";

    private final Path gameDir;
    private final Config config;
    private volatile Map<String, Map<String, String>> dictionaries;

    public I18n(Path gameDir, Config config) {
        this.gameDir = gameDir;
        this.config = config;
        this.dictionaries = loadAll(config);
    }

    /** One rendered text segment; {@code command} is non-null for clickable buttons. */
    public static final class Segment {
        public final String text;
        public final String command;

        Segment(String text, String command) {
            this.text = text;
            this.command = command;
        }
    }

    /** Normalizes a locale code: lower-case with Locale.ROOT and '-' -> '_' (no trim). */
    public static String normalize(String locale) {
        if (locale == null) {
            return "";
        }
        return locale.toLowerCase(Locale.ROOT).replace('-', '_');
    }

    /** Rebuilds the dictionary snapshot from built-in resources + custom lang directory. */
    public void reload(Config newConfig) {
        this.dictionaries = loadAll(newConfig);
    }

    private Map<String, Map<String, String>> loadAll(Config cfg) {
        Map<String, Map<String, String>> out = new LinkedHashMap<>();
        for (String locale : BUILTIN_LOCALES) {
            out.put(locale, new LinkedHashMap<>(loadBuiltin(locale)));
        }
        // Custom locale files / overrides: config/unilogin/lang/<locale>.json
        try {
            Path dir = gameDir.resolve(cfg.customLangDirectory);
            if (Files.isDirectory(dir)) {
                try (Stream<Path> stream = Files.list(dir)) {
                    List<Path> files = new ArrayList<>();
                    stream.filter(p -> p.getFileName().toString().endsWith(".json")).forEach(files::add);
                    for (Path file : files) {
                        String name = file.getFileName().toString();
                        String locale = normalize(name.substring(0, name.length() - 5));
                        if (locale.isEmpty()) {
                            continue;
                        }
                        Map<String, String> overrides = readFlatJson(file);
                        if (overrides == null) {
                            LOG.warn("UniLogin: ignored invalid custom language file {}", name);
                            continue;
                        }
                        Map<String, String> target = out.computeIfAbsent(locale, k -> new LinkedHashMap<>());
                        target.putAll(overrides);
                    }
                }
            }
        } catch (Exception e) {
            LOG.warn("UniLogin: failed to read custom language directory: {}", e.getClass().getSimpleName());
        }
        return out;
    }

    private Map<String, String> loadBuiltin(String locale) {
        String resource = "/assets/unilogin/i18n/" + locale + ".json";
        try (InputStream in = I18n.class.getResourceAsStream(resource)) {
            if (in == null) {
                LOG.error("UniLogin: built-in language resource missing: {}", locale);
                return Collections.emptyMap();
            }
            String text = new String(readAll(in), StandardCharsets.UTF_8);
            Map<String, String> parsed = parseFlatJson(text);
            if (parsed == null) {
                LOG.error("UniLogin: built-in language resource invalid: {}", locale);
                return Collections.emptyMap();
            }
            return parsed;
        } catch (Exception e) {
            LOG.error("UniLogin: failed to load built-in language resource {}: {}", locale, e.getClass().getSimpleName());
            return Collections.emptyMap();
        }
    }

    private static byte[] readAll(InputStream in) throws java.io.IOException {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            bos.write(buf, 0, n);
        }
        return bos.toByteArray();
    }

    private Map<String, String> readFlatJson(Path file) {
        try {
            String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
            return parseFlatJson(text);
        } catch (Exception e) {
            return null;
        }
    }

    private static Map<String, String> parseFlatJson(String text) {
        try {
            if (text.startsWith("\uFEFF")) {
                text = text.substring(1);
            }
            JsonElement root = JsonParser.parseString(text);
            if (root == null || !root.isJsonObject()) {
                return null;
            }
            Map<String, String> out = new LinkedHashMap<>();
            for (Map.Entry<String, JsonElement> e : root.getAsJsonObject().entrySet()) {
                JsonElement v = e.getValue();
                if (v == null || !v.isJsonPrimitive() || !v.getAsJsonPrimitive().isString()) {
                    continue;
                }
                String s = v.getAsString();
                if (s.length() > 4096 || hasIllegalControl(s)) {
                    continue;
                }
                out.put(e.getKey(), s);
            }
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean hasIllegalControl(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c < 0x20 && c != '\n') || c == 0x7F) {
                return true;
            }
        }
        return false;
    }

    /** Resolves a player locale through player -> defaultLocale -> en_us. */
    public String resolveLocale(String requested) {
        String loc = "";
        if (requested != null && config.useClientLocale) {
            loc = normalize(requested);
        }
        Map<String, Map<String, String>> dicts = dictionaries;
        if (!loc.isEmpty() && dicts.containsKey(loc)) {
            return loc;
        }
        String def = normalize(config.defaultLocale);
        if (dicts.containsKey(def)) {
            return def;
        }
        return "en_us";
    }

    /** Raw template after the 3-level fallback; never returns null or a bare missing key. */
    public String template(String requestedLocale, String key) {
        String loc = resolveLocale(requestedLocale);
        Map<String, Map<String, String>> dicts = dictionaries;
        String value = lookup(dicts, loc, key);
        if (value != null) {
            return value;
        }
        String def = normalize(config.defaultLocale);
        if (!def.equals(loc)) {
            value = lookup(dicts, def, key);
            if (value != null) {
                return value;
            }
        }
        if (!"en_us".equals(loc)) {
            value = lookup(dicts, "en_us", key);
            if (value != null) {
                return value;
            }
        }
        LOG.error("UniLogin: missing i18n key {} (locale {})", key, loc);
        String generic = lookup(dicts, "en_us", "unilogin.error.generic");
        return generic != null ? generic : "UniLogin: an error occurred.";
    }

    private static String lookup(Map<String, Map<String, String>> dicts, String locale, String key) {
        Map<String, String> dict = dicts.get(locale);
        return dict == null ? null : dict.get(key);
    }

    /** Single-pass placeholder substitution: unknown placeholders stay literal; no recursion. */
    public static String substitute(String template, Map<String, String> params) {
        if (template == null || params == null || params.isEmpty()) {
            return template;
        }
        java.util.regex.Matcher m = PLACEHOLDER.matcher(template);
        StringBuilder sb = new StringBuilder(template.length() + 16);
        while (m.find()) {
            String name = m.group(1);
            if (params.containsKey(name)) {
                String v = params.get(name);
                m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(v == null ? "" : v));
            } else {
                m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(m.group(0)));
            }
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /**
     * Returns a colored template with placeholders substituted. {@code prefix} and (for chat guide
     * keys) {@code guiButton} are auto-provided when absent.
     */
    public String colored(String requestedLocale, String key, Map<String, String> params) {
        Map<String, String> p = params == null ? new LinkedHashMap<>() : new LinkedHashMap<>(params);
        if (!p.containsKey("prefix")) {
            p.put("prefix", template(requestedLocale, "unilogin.chat.prefix"));
        }
        String raw = template(requestedLocale, key);
        return substitute(raw, p);
    }

    /** Plain text: colors stripped and buttons expanded to {@code label (/command)}. */
    public String plain(String requestedLocale, String key, Map<String, String> params) {
        return segmentsToPlain(parseSegments(colored(requestedLocale, key, params)));
    }

    public static String segmentsToPlain(List<Segment> segments) {
        StringBuilder sb = new StringBuilder();
        for (Segment s : segments) {
            String text = stripFormatting(s.text);
            if (s.command != null) {
                sb.append(text).append(" (").append(s.command).append(')');
            } else {
                sb.append(text);
            }
        }
        return sb.toString();
    }

    /** Strips valid {@code &} formatting codes; unknown codes stay literal. */
    public static String stripFormatting(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '&' && i + 1 < s.length() && isFormatCode(s.charAt(i + 1))) {
                i++;
                continue;
            }
            sb.append(c);
        }
        return sb.toString();
    }

    private static boolean isFormatCode(char c) {
        return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'k' && c <= 'o') || c == 'r'
                || (c >= 'A' && c <= 'F') || (c >= 'K' && c <= 'O') || c == 'R';
    }

    /**
     * Parses {@code [[label|/command]]} buttons out of a colored template. Only whitelisted
     * UniLogin safe commands are recognized; anything else is literal text.
     */
    public List<Segment> parseSegments(String colored) {
        List<Segment> out = new ArrayList<>();
        if (colored == null || colored.isEmpty()) {
            return out;
        }
        int i = 0;
        StringBuilder literal = new StringBuilder();
        while (i < colored.length()) {
            int open = colored.indexOf("[[", i);
            if (open < 0) {
                literal.append(colored, i, colored.length());
                break;
            }
            literal.append(colored, i, open);
            int close = colored.indexOf("]]", open + 2);
            if (close < 0) {
                literal.append(colored, open, colored.length());
                break;
            }
            String inner = colored.substring(open + 2, close);
            int bar = inner.indexOf('|');
            if (bar <= 0) {
                literal.append(colored, open, close + 2);
                i = close + 2;
                continue;
            }
            String label = inner.substring(0, bar);
            String command = inner.substring(bar + 1);
            if (!isSafeButtonCommand(command) || label.contains("[[")) {
                literal.append(colored, open, close + 2);
                i = close + 2;
                continue;
            }
            if (literal.length() > 0) {
                out.add(new Segment(literal.toString(), null));
                literal.setLength(0);
            }
            out.add(new Segment(label, command));
            i = close + 2;
        }
        if (literal.length() > 0) {
            out.add(new Segment(literal.toString(), null));
        }
        return out;
    }

    private boolean isSafeButtonCommand(String command) {
        if (command == null || command.isEmpty() || command.indexOf('\n') >= 0 || command.indexOf('\r') >= 0
                || command.indexOf(' ') < 0 || !command.startsWith("/")) {
            return false;
        }
        Set<String> allowed = new LinkedHashSet<>();
        allowed.add("/login gui");
        allowed.add("/unilogin gui");
        if (config.aliasLogin != null && !config.aliasLogin.isEmpty()) {
            allowed.add("/" + config.aliasLogin + " gui");
        }
        if (config.aliasUnilogin != null && !config.aliasUnilogin.isEmpty()) {
            allowed.add("/" + config.aliasUnilogin + " gui");
        }
        return allowed.contains(command);
    }

    /** Pure-text projection used for Challenge.title: strips formatting/buttons, <=128 UTF-8 bytes. */
    public String titlePlain(String locale) {
        String s = plain(locale, "unilogin.gui.title", Collections.emptyMap()).replace('\n', ' ');
        return truncateUtf8(s, 128);
    }

    /** Pure-text projection of serverAnnouncement for Challenge.welcome: <=512 UTF-8 bytes. */
    public String welcomePlain(String locale, String playerName) {
        String ann = config.serverAnnouncement;
        if (ann == null || ann.isEmpty()) {
            return "";
        }
        String s = stripFormatting(ann).replace("{player}", playerName == null ? "" : playerName);
        s = s.replace('\r', ' ').replace('\n', '\n');
        return truncateUtf8(s, 512);
    }

    public static String truncateUtf8(String s, int maxBytes) {
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        if (b.length <= maxBytes) {
            return s;
        }
        int end = 0;
        int bytes = 0;
        while (end < s.length()) {
            int cp = s.codePointAt(end);
            int n = new String(Character.toChars(cp)).getBytes(StandardCharsets.UTF_8).length;
            if (bytes + n > maxBytes) {
                break;
            }
            bytes += n;
            end += Character.charCount(cp);
        }
        return s.substring(0, end);
    }

    /** Whether the built-in dictionaries cover every en_us key with identical placeholder sets. */
    public boolean isComplete() {
        Map<String, Map<String, String>> dicts = dictionaries;
        Map<String, String> en = dicts.get("en_us");
        if (en == null || en.isEmpty()) {
            return false;
        }
        for (String locale : BUILTIN_LOCALES) {
            Map<String, String> d = dicts.get(locale);
            if (d == null || !d.keySet().equals(en.keySet())) {
                return false;
            }
            for (String key : en.keySet()) {
                if (!placeholders(en.get(key)).equals(placeholders(d.get(key)))) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Extracts the set of placeholder names from a template. */
    public static Set<String> placeholders(String template) {
        Set<String> out = new LinkedHashSet<>();
        if (template == null) {
            return out;
        }
        java.util.regex.Matcher m = PLACEHOLDER.matcher(template);
        while (m.find()) {
            out.add(m.group(1));
        }
        return out;
    }

    /** Snapshot of the merged dictionary for a locale (tests/diagnostics). */
    public Map<String, String> dictionary(String locale) {
        Map<String, String> d = dictionaries.get(normalize(locale));
        return d == null ? Collections.emptyMap() : Collections.unmodifiableMap(d);
    }

    /** All currently known locales (built-in + custom). */
    public Set<String> locales() {
        return Collections.unmodifiableSet(dictionaries.keySet());
    }

    /** True when a button command is safe (used by tests). */
    public boolean isAllowedButtonCommand(String command) {
        return isSafeButtonCommand(command);
    }

    /**
     * Vanilla UI style v2: adds {@code &8[&bUniLogin&8]&r } to non-empty text whose plain form does
     * not already start with {@code [UniLogin]}. Used for the in-game chat path only (never HUD
     * subtitle/actionbar, never console/log). No duplication; clickable markers are untouched.
     */
    public static String withChatPrefix(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        if (stripFormatting(text).startsWith("[UniLogin]")) {
            return text;
        }
        return "&8[&bUniLogin&8]&r " + text;
    }
}
