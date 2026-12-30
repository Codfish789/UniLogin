package io.github.codfish789.unilogin.i18n;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Server-side i18n engine (RUNTIME.md section 9, I18N_KEYS.md).
 *
 * <p>Pure Java: dictionary load/merge/fallback plus a small renderer that turns
 * {@code &} formatting codes and {@code [[label|/command]]} buttons into a list of
 * styled spans. The Minecraft layer converts {@link Message} into chat components;
 * tests can inspect it without a client.</p>
 */
public final class I18n {

    private static final Logger LOG = LogManager.getLogger("UniLogin");

    public static final String[] BUILTIN_LOCALES = {
            "en_us", "zh_cn", "zh_tw", "ja_jp", "ko_kr", "ru_ru", "de_de", "fr_fr", "es_es", "pt_br"
    };
    public static final String FALLBACK_LOCALE = "en_us";
    public static final String RESOURCE_ROOT = "assets/unilogin/i18n/";

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([A-Za-z0-9_]+)\\}");
    private static final char ESC_AMP = '\u0001';
    private static final char ESC_SECTION = '\u0002';

    private final Map<String, Map<String, String>> dictionaries;
    private final String defaultLocale;
    private final Set<String> allowedGuiCommands;
    private final Set<String> warnedMissing = Collections.synchronizedSet(new LinkedHashSet<String>());

    public I18n(Map<String, Map<String, String>> dictionaries, String defaultLocale,
                Set<String> allowedGuiCommands) {
        this.dictionaries = dictionaries;
        this.defaultLocale = normalizeLocale(defaultLocale);
        this.allowedGuiCommands = allowedGuiCommands == null
                ? Collections.<String>emptySet() : allowedGuiCommands;
    }

    /** Load bundled dictionaries plus {@code config/unilogin/lang/*.json} overrides. */
    public static I18n load(File gameDir, String defaultLocale, String customLangDirectory,
                            Set<String> allowedGuiCommands) {
        Map<String, Map<String, String>> dicts = new LinkedHashMap<String, Map<String, String>>();
        for (String locale : BUILTIN_LOCALES) {
            Map<String, String> map = loadBundled(locale);
            if (map == null) {
                LOG.error("UniLogin: bundled language resource for {} is missing", locale);
                map = new HashMap<String, String>();
            }
            dicts.put(locale, map);
        }
        File customDir = new File(gameDir, customLangDirectory);
        if (customDir.isDirectory()) {
            File[] files = customDir.listFiles();
            if (files != null) {
                for (File f : files) {
                    if (!f.isFile() || !f.getName().endsWith(".json")) {
                        continue;
                    }
                    String locale = normalizeLocale(f.getName().substring(0, f.getName().length() - 5));
                    if (locale == null) {
                        continue;
                    }
                    Map<String, String> override = loadCustom(f);
                    if (override == null) {
                        continue;
                    }
                    Map<String, String> base = dicts.get(locale);
                    if (base == null) {
                        dicts.put(locale, new HashMap<String, String>(override));
                    } else {
                        Map<String, String> merged = new HashMap<String, String>(base);
                        merged.putAll(override);
                        dicts.put(locale, merged);
                    }
                }
            }
        }
        for (Map.Entry<String, Map<String, String>> e : dicts.entrySet()) {
            e.setValue(Collections.unmodifiableMap(e.getValue()));
        }
        return new I18n(Collections.unmodifiableMap(dicts), defaultLocale, allowedGuiCommands);
    }

    private static Map<String, String> loadBundled(String locale) {
        InputStream in = I18n.class.getClassLoader().getResourceAsStream(RESOURCE_ROOT + locale + ".json");
        if (in == null) {
            return null;
        }
        try {
            return parseFlat(reader(in), "bundled " + locale);
        } catch (IOException e) {
            LOG.error("UniLogin: cannot read bundled language {} ({})", locale, e.getClass().getSimpleName());
            return null;
        }
    }

    private static Map<String, String> loadCustom(File file) {
        try {
            Map<String, String> map = parseFlat(reader(new FileInputStream(file)), file.getName());
            if (map == null) {
                LOG.warn("UniLogin: custom language file {} is invalid and was ignored", file.getName());
            }
            return map;
        } catch (IOException e) {
            LOG.warn("UniLogin: custom language file {} cannot be read ({})", file.getName(),
                    e.getClass().getSimpleName());
            return null;
        }
    }

    private static Reader reader(InputStream in) {
        return new InputStreamReader(in, StandardCharsets.UTF_8);
    }

    private static Map<String, String> parseFlat(Reader reader, String what) throws IOException {
        try {
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[4096];
            int n;
            while ((n = reader.read(buf)) >= 0) {
                sb.append(buf, 0, n);
            }
            String text = sb.toString();
            if (text.length() > 0 && text.charAt(0) == '\uFEFF') {
                text = text.substring(1);
            }
            JsonElement root = new JsonParser().parse(text);
            if (root == null || !root.isJsonObject()) {
                return null;
            }
            Map<String, String> out = new HashMap<String, String>();
            for (Map.Entry<String, JsonElement> e : root.getAsJsonObject().entrySet()) {
                JsonElement v = e.getValue();
                if (v == null || !v.isJsonPrimitive() || !v.getAsJsonPrimitive().isString()) {
                    LOG.warn("UniLogin: language {} key '{}' is not a string; ignored", what, e.getKey());
                    continue;
                }
                String s = v.getAsString();
                if (s.length() > 4096 || containsIllegalControl(s)) {
                    LOG.warn("UniLogin: language {} key '{}' has an invalid value; ignored", what, e.getKey());
                    continue;
                }
                out.put(e.getKey(), s);
            }
            return out;
        } catch (RuntimeException e) {
            return null;
        } finally {
            try {
                reader.close();
            } catch (IOException ignored) {
                // ignored
            }
        }
    }

    private static boolean containsIllegalControl(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c < 0x20 && c != '\n') || c == 0x7F) {
                return true;
            }
        }
        return false;
    }

    public static String normalizeLocale(String raw) {
        if (raw == null) {
            return null;
        }
        String n = raw.toLowerCase(Locale.ROOT).replace('-', '_');
        if (n.isEmpty() || n.length() > 32) {
            return null;
        }
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            if (!((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_')) {
                return null;
            }
        }
        return n;
    }

    public String getDefaultLocale() {
        return defaultLocale;
    }

    public Set<String> getLocales() {
        return dictionaries.keySet();
    }

    public boolean hasLocale(String locale) {
        return locale != null && dictionaries.containsKey(normalizeLocale(locale));
    }

    /** Raw template value with key-wise player -> default -> en_us fallback. */
    public String raw(String playerLocale, String key) {
        return lookup(playerLocale, key);
    }

    private Map<String, String> dictionaryFor(String playerLocale) {
        String pl = normalizeLocale(playerLocale);
        if (pl != null) {
            Map<String, String> m = dictionaries.get(pl);
            if (m != null) {
                return m;
            }
        }
        Map<String, String> d = dictionaries.get(defaultLocale);
        if (d != null) {
            return d;
        }
        return dictionaries.get(FALLBACK_LOCALE);
    }

    private String lookup(String playerLocale, String key) {
        String pl = normalizeLocale(playerLocale);
        if (pl != null) {
            Map<String, String> m = dictionaries.get(pl);
            if (m != null && m.containsKey(key)) {
                return m.get(key);
            }
        }
        Map<String, String> d = dictionaries.get(defaultLocale);
        if (d != null && d.containsKey(key)) {
            return d.get(key);
        }
        Map<String, String> en = dictionaries.get(FALLBACK_LOCALE);
        if (en != null && en.containsKey(key)) {
            return en.get(key);
        }
        warnMissing(key, playerLocale);
        return null;
    }

    private void warnMissing(String key, String locale) {
        if (warnedMissing.add(key + "@" + locale)) {
            LOG.error("UniLogin: missing translation key '{}' for locale {}", key, locale);
        }
    }

    /**
     * Render a localized message.
     *
     * @param playerLocale  player locale (may be null -> default fallback)
     * @param key           translation key
     * @param placeholders  placeholder name -> raw value. Values are escaped so user input
     *                      never introduces formatting or click commands. The special key
     *                      {@code guiButton} is trusted template content and replaces
     *                      {@code {guiButton}} before parsing when non-empty.
     * @param allowButtons  whether {@code [[label|/command]]} syntax is interpreted
     */
    public Message render(String playerLocale, String key, Map<String, String> placeholders, boolean allowButtons) {
        String template = lookup(playerLocale, key);
        if (template == null) {
            template = lookup(playerLocale, "unilogin.error.generic");
            if (template == null) {
                template = "Something went wrong. Please try again.";
            }
        }
        Map<String, String> values = placeholders == null
                ? Collections.<String, String>emptyMap() : placeholders;
        String substituted = substitute(template, values, playerLocale);
        return parse(substituted, allowButtons, playerLocale);
    }

    public Message render(String playerLocale, String key, Map<String, String> placeholders) {
        return render(playerLocale, key, placeholders, true);
    }

    /**
     * Render an already-trusted raw template (e.g. a dictionary value plus a safe clickable
     * button template appended by the server). Placeholders are substituted exactly like
     * {@link #render}; click-button markup is allowed only for trusted templates.
     */
    public Message renderRaw(String playerLocale, String template, Map<String, String> placeholders) {
        String t = template == null ? "" : template;
        Map<String, String> values = placeholders == null
                ? Collections.<String, String>emptyMap() : placeholders;
        return parse(substitute(t, values, playerLocale), true, playerLocale);
    }

    /** Player-facing chat: guarantees the vanilla legacy [UniLogin] prefix without duplication. */
    public Message renderChat(String playerLocale, String key, Map<String, String> placeholders) {
        return ensureChatPrefix(playerLocale, render(playerLocale, key, placeholders, true));
    }

    /** Player-facing chat from an already-trusted template (e.g. logout line + button). */
    public Message renderRawChat(String playerLocale, String template, Map<String, String> placeholders) {
        return ensureChatPrefix(playerLocale, renderRaw(playerLocale, template, placeholders));
    }

    /**
     * Parses an already-trusted literal text without placeholder substitution, so unsupported
     * {tokens} stay visible verbatim (ui.chatLogin.titleText/chatText contract).
     */
    public Message renderLiteral(String playerLocale, String text) {
        return parse(text == null ? "" : text, true, playerLocale);
    }

    /** Player-facing literal chat line: keeps literal {tokens} and applies the standard prefix once. */
    public Message renderLiteralChat(String playerLocale, String text) {
        return ensureChatPrefix(playerLocale, renderLiteral(playerLocale, text));
    }

    /**
     * Prepends the original vanilla legacy prefix (&8[&bUniLogin&8]&r ) when the message does
     * not already start with [UniLogin]; styled spans (palette + clickable button) are kept.
     */
    private Message ensureChatPrefix(String playerLocale, Message message) {
        String plain = stripFormatting(message.plain());
        if (plain.startsWith("[UniLogin]")) {
            return message;
        }
        String prefixRaw = raw(playerLocale, "unilogin.chat.prefix");
        if (prefixRaw == null || prefixRaw.isEmpty()) {
            prefixRaw = "&8[&bUniLogin&8]&r ";
        }
        return renderRaw(playerLocale, prefixRaw, Collections.<String, String>emptyMap()).append(message);
    }

    /** Convenience for single-value messages. */
    public Message render(String playerLocale, String key) {
        return render(playerLocale, key, Collections.<String, String>emptyMap());
    }

    /** Plain-text projection: no formatting codes, clickable buttons reduced to their label. */
    public String plain(String playerLocale, String key, Map<String, String> placeholders) {
        return render(playerLocale, key, placeholders, false).plain();
    }

    /**
     * Plain projection of an arbitrary configured text (e.g. serverAnnouncement, title):
     * strips {@code &} formatting codes and click-button markup; substitutes only {player}
     * and known placeholders; limits to {@code maxBytes} UTF-8 bytes on a code point boundary.
     */
    public String plainProjection(String rawText, Map<String, String> placeholders, int maxBytes) {
        if (rawText == null || rawText.isEmpty()) {
            return "";
        }
        String sub = substitute(rawText, placeholders == null
                ? Collections.<String, String>emptyMap() : placeholders, null);
        Message m = parse(sub, false, null);
        return truncateUtf8(m.plain(), maxBytes);
    }

    /** Render the clickable "switch back to GUI" button template (unilogin.chat.button.gui). */
    public String rawButton(String playerLocale) {
        String v = lookup(playerLocale, "unilogin.chat.button.gui");
        return v == null ? "" : v;
    }

    private String substitute(String template, Map<String, String> values, String playerLocale) {
        Matcher m = PLACEHOLDER.matcher(template);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String name = m.group(1);
            String replacement;
            if ("guiButton".equals(name)) {
                String b = values.get(name);
                replacement = b == null ? "" : b;
            } else if ("prefix".equals(name)) {
                // The chat prefix is trusted dictionary content: its & colour codes must be
                // parsed as formatting, not escaped like user-supplied placeholder values.
                String p = lookup(playerLocale, "unilogin.chat.prefix");
                replacement = p == null ? "" : p;
            } else if (values.containsKey(name)) {
                replacement = escape(values.get(name));
            } else {
                replacement = m.group(0); // keep unknown placeholders literally
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(replacement));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static String escape(String value) {
        if (value == null) {
            return "";
        }
        if (value.indexOf('&') < 0 && value.indexOf('\u00a7') < 0) {
            return value;
        }
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '&') {
                sb.append(ESC_AMP);
            } else if (c == '\u00a7') {
                sb.append(ESC_SECTION);
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------
    // Span model and parser
    // ------------------------------------------------------------------

    public static final class Span {
        public final String text;
        public final String color;
        public final boolean bold;
        public final boolean italic;
        public final boolean underline;
        public final boolean strikethrough;
        public final boolean obfuscated;
        public final String clickCommand;
        public final String hoverText;

        Span(String text, String color, boolean bold, boolean italic, boolean underline,
             boolean strikethrough, boolean obfuscated, String clickCommand, String hoverText) {
            this.text = text;
            this.color = color;
            this.bold = bold;
            this.italic = italic;
            this.underline = underline;
            this.strikethrough = strikethrough;
            this.obfuscated = obfuscated;
            this.clickCommand = clickCommand;
            this.hoverText = hoverText;
        }
    }

    public static final class Message {
        public final List<Span> spans;

        Message(List<Span> spans) {
            this.spans = spans;
        }

        /** Styled text in a platform-neutral flattened form: {@code §} codes inline. */
        public String plain() {
            StringBuilder sb = new StringBuilder();
            for (Span s : spans) {
                sb.append(s.text);
            }
            return sb.toString();
        }

        public Message append(Message other) {
            List<Span> all = new ArrayList<Span>(spans);
            all.addAll(other.spans);
            return new Message(all);
        }
    }

    private static final class Style {
        String color;
        boolean bold, italic, underline, strikethrough, obfuscated;
    }

    private Message parse(String text, boolean allowButtons, String localeForHover) {
        List<Span> spans = new ArrayList<Span>();
        Style style = new Style();
        StringBuilder buf = new StringBuilder();
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c == '&' && i + 1 < text.length()) {
                char code = Character.toLowerCase(text.charAt(i + 1));
                if (isFormatCode(code)) {
                    flush(spans, buf, style, null, null);
                    applyCode(style, code);
                    i += 2;
                    continue;
                }
                buf.append('&');
                i++;
                continue;
            }
            if (allowButtons && c == '[' && i + 1 < text.length() && text.charAt(i + 1) == '[') {
                int end = text.indexOf("]]", i + 2);
                if (end > 0) {
                    String inner = text.substring(i + 2, end);
                    int bar = inner.indexOf('|');
                    if (bar > 0) {
                        String label = inner.substring(0, bar);
                        String command = inner.substring(bar + 1);
                        if (isAllowedGuiCommand(command) && label.indexOf("[[") < 0 && label.indexOf("]]") < 0) {
                            flush(spans, buf, style, null, null);
                            String hover = null;
                            String hint = lookup(localeForHover, "unilogin.chat.clickHint");
                            if (hint != null) {
                                Map<String, String> hv = new HashMap<String, String>();
                                hv.put("command", command);
                                hover = parse(substitute(hint, hv, localeForHover), false, localeForHover).plain();
                            }
                            parseInto(label, spans, style, command, hover);
                            i = end + 2;
                            continue;
                        }
                    }
                }
                buf.append(c);
                i++;
                continue;
            }
            buf.append(c);
            i++;
        }
        flush(spans, buf, style, null, null);
        return new Message(spans);
    }

    private void parseInto(String label, List<Span> out, Style base, String click, String hover) {
        Style st = copy(base);
        StringBuilder buf = new StringBuilder();
        int i = 0;
        while (i < label.length()) {
            char c = label.charAt(i);
            if (c == '&' && i + 1 < label.length()) {
                char code = Character.toLowerCase(label.charAt(i + 1));
                if (isFormatCode(code)) {
                    flushInto(out, buf, st, click, hover);
                    applyCode(st, code);
                    i += 2;
                    continue;
                }
            }
            buf.append(c);
            i++;
        }
        flushInto(out, buf, st, click, hover);
    }

    private static void flush(List<Span> spans, StringBuilder buf, Style style, String click, String hover) {
        flushInto(spans, buf, style, click, hover);
    }

    private static void flushInto(List<Span> spans, StringBuilder buf, Style style, String click, String hover) {
        if (buf.length() == 0) {
            return;
        }
        String t = unescape(buf.toString());
        buf.setLength(0);
        if (!t.isEmpty()) {
            spans.add(new Span(t, style.color, style.bold, style.italic, style.underline,
                    style.strikethrough, style.obfuscated, click, hover));
        }
    }

    private static String unescape(String s) {
        if (s.indexOf(ESC_AMP) < 0 && s.indexOf(ESC_SECTION) < 0) {
            return s;
        }
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == ESC_AMP) {
                sb.append('&');
            } else if (c == ESC_SECTION) {
                sb.append('\u00a7');
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static Style copy(Style s) {
        Style n = new Style();
        n.color = s.color;
        n.bold = s.bold;
        n.italic = s.italic;
        n.underline = s.underline;
        n.strikethrough = s.strikethrough;
        n.obfuscated = s.obfuscated;
        return n;
    }

    /** Convert only actual style codes. The password alphabet includes a literal ampersand. */
    public static String toLegacyText(String text) {
        StringBuilder converted = new StringBuilder(text);
        for (int i = 0; i + 1 < text.length(); i++) {
            if (text.charAt(i) == '&' && isFormatCode(Character.toLowerCase(text.charAt(i + 1)))) {
                converted.setCharAt(i, '\u00a7');
                i++;
            }
        }
        return converted.toString();
    }

    private static boolean isFormatCode(char c) {
        return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'k' && c <= 'o') || c == 'r';
    }

    private boolean isAllowedGuiCommand(String command) {
        return command != null && allowedGuiCommands.contains(command);
    }

    private static void applyCode(Style s, char code) {
        switch (code) {
            case '0': s.color = "black"; break;
            case '1': s.color = "dark_blue"; break;
            case '2': s.color = "dark_green"; break;
            case '3': s.color = "dark_aqua"; break;
            case '4': s.color = "dark_red"; break;
            case '5': s.color = "dark_purple"; break;
            case '6': s.color = "gold"; break;
            case '7': s.color = "gray"; break;
            case '8': s.color = "dark_gray"; break;
            case '9': s.color = "blue"; break;
            case 'a': s.color = "green"; break;
            case 'b': s.color = "aqua"; break;
            case 'c': s.color = "red"; break;
            case 'd': s.color = "light_purple"; break;
            case 'e': s.color = "yellow"; break;
            case 'f': s.color = "white"; break;
            case 'k': s.obfuscated = true; break;
            case 'l': s.bold = true; break;
            case 'm': s.strikethrough = true; break;
            case 'n': s.underline = true; break;
            case 'o': s.italic = true; break;
            case 'r':
                s.color = null;
                s.bold = false;
                s.italic = false;
                s.underline = false;
                s.strikethrough = false;
                s.obfuscated = false;
                break;
            default:
                break;
        }
    }

    /** Truncate a string to at most {@code maxBytes} UTF-8 bytes without splitting a code point. */
    public static String truncateUtf8(String s, int maxBytes) {
        if (s == null) {
            return "";
        }
        byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
        if (bytes.length <= maxBytes) {
            return s;
        }
        int bytesUsed = 0;
        int end = 0;
        while (end < s.length()) {
            int cp = s.codePointAt(end);
            int n = cp < 0x80 ? 1 : cp < 0x800 ? 2 : cp < 0x10000 ? 3 : 4;
            if (bytesUsed + n > maxBytes) {
                break;
            }
            bytesUsed += n;
            end += Character.charCount(cp);
        }
        return s.substring(0, end);
    }

    /** Strip {@code &} formatting codes and {@code [[label|cmd]]} wrappers from a raw template. */
    public static String stripFormatting(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '&' && i + 1 < s.length() && isFormatCode(Character.toLowerCase(s.charAt(i + 1)))) {
                i += 2;
                continue;
            }
            if (c == '[' && i + 1 < s.length() && s.charAt(i + 1) == '[') {
                int end = s.indexOf("]]", i + 2);
                if (end > 0) {
                    String inner = s.substring(i + 2, end);
                    int bar = inner.indexOf('|');
                    if (bar > 0) {
                        sb.append(stripFormatting(inner.substring(0, bar)));
                        i = end + 2;
                        continue;
                    }
                }
            }
            sb.append(c);
            i++;
        }
        return sb.toString();
    }

    /** Replace {@code {name}} tokens using a map (values inserted verbatim, no recursion). */
    public static String fill(String template, Map<String, String> values) {
        if (template == null) {
            return "";
        }
        Matcher m = PLACEHOLDER.matcher(template);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String v = values.get(m.group(1));
            m.appendReplacement(sb, Matcher.quoteReplacement(v == null ? m.group(0) : v));
        }
        m.appendTail(sb);
        return sb.toString();
    }
}
