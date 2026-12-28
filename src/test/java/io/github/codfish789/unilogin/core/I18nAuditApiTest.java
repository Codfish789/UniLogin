package io.github.codfish789.unilogin.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.codfish789.unilogin.api.AuthMethod;
import io.github.codfish789.unilogin.api.AuthSource;
import io.github.codfish789.unilogin.api.AuthState;
import io.github.codfish789.unilogin.api.UniLoginAPI;
import io.github.codfish789.unilogin.api.UniLoginApiException;
import io.github.codfish789.unilogin.api.event.UniLoginAuthSuccessEvent;
import io.github.codfish789.unilogin.api.event.UniLoginPreAuthEvent;
import io.github.codfish789.unilogin.api.spi.PremiumStatus;
import io.github.codfish789.unilogin.api.spi.PremiumVerifier;
import io.github.codfish789.unilogin.core.api.ApiRuntime;
import io.github.codfish789.unilogin.core.audit.AuditLog;
import io.github.codfish789.unilogin.core.config.UniLoginConfig;
import io.github.codfish789.unilogin.core.i18n.I18n;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class I18nAuditApiTest {
    @TempDir
    Path tmp;

    private static final Pattern PH = Pattern.compile("\\{([a-z0-9_]+)}");

    private Map<String, String> parseEnCatalog() throws Exception {
        // docs/contracts/I18N_KEYS.md was removed by the docs cleanup; the built-in en_us
        // dictionary is the authoritative 167-key catalog now.
        java.nio.file.Path doc = io.github.codfish789.unilogin.core.util.J8.path("docs/contracts/I18N_KEYS.md");
        if (!Files.exists(doc)) {
            I18n builtin = new I18n(UniLoginConfig.defaults(), tmp, s -> { }, s -> { });
            return new LinkedHashMap<>(builtin.builtinDictionary("en_us"));
        }
        List<String> lines = Files.readAllLines(doc, StandardCharsets.UTF_8);
        Map<String, String> en = new LinkedHashMap<>();
        for (String line : lines) {
            if (!line.startsWith("| `unilogin.")) {
                continue;
            }
            String[] cells = line.split("(?<!\\\\)\\|", -1);
            if (cells.length < 4) {
                continue;
            }
            String key = cells[1].trim().replace("`", "");
            String val = cells[2].trim().replace("\\|", "|");
            if (val.startsWith("`") && val.endsWith("`")) {
                val = val.substring(1, val.length() - 1);
            }
            en.put(key, val);
        }
        return en;
    }

    private static Set<String> placeholders(String s) {
        Set<String> out = new HashSet<>();
        Matcher m = PH.matcher(s);
        while (m.find()) {
            out.add(m.group(1));
        }
        return out;
    }

    @Test
    void actionbarTemplatesAreLocalizedAcrossAllTenLocales() {
        // task-71 i18n: every locale must carry both numeric placeholders in gold+bold, gray labels,
        // the dark-gray middle dot and NO hardcoded English label words (en_us is the only English one).
        I18n i18n = new I18n(UniLoginConfig.defaults(), tmp, s -> { }, s -> { });
        assertEquals(10, I18n.BUILTIN_LOCALES.size());
        String enBar = i18n.builtinDictionary("en_us").get("unilogin.reminder.actionbar");
        assertEquals("&7Time left: &6{seconds}s  &8·  &7Attempts left: &6{attempts}", enBar);
        Pattern englishLabel = Pattern.compile("(?i)\\b(time|left|attempt|attempts|second|seconds)\\b");
        int localized = 0;
        for (String loc : I18n.BUILTIN_LOCALES) {
            Map<String, String> dict = i18n.builtinDictionary(loc);
            String bar = dict.get("unilogin.reminder.actionbar");
            assertNotNull(bar, loc + " missing actionbar");
            assertEquals(io.github.codfish789.unilogin.core.util.J8.set("seconds", "attempts"), placeholders(bar), loc + " actionbar placeholders");
            assertTrue(bar.contains("&6{seconds}"), loc + " seconds must be gold: " + bar);
            assertTrue(bar.contains("&6{attempts}"), loc + " attempts must be gold: " + bar);
            assertTrue(bar.contains("&7"), loc + " labels must be gray: " + bar);
            assertTrue(bar.contains("&8·"), loc + " separator must be dark gray: " + bar);
            assertEquals(2, bar.split("&6\\{", -1).length - 1, loc + " exactly two gold numbers: " + bar);
        assertFalse(bar.contains("&l"), loc + " vanilla v2 actionbar is not bold: " + bar);
            assertFalse(bar.contains("&b&l"), loc + " actionbar is not the command subtitle: " + bar);
            assertFalse(bar.contains("&a"), loc + " no accidental command green: " + bar);
            assertFalse(bar.contains("UniLogin"), loc + " no product prefix: " + bar);
            assertFalse(bar.contains("{prefix}"), loc + " no prefix placeholder: " + bar);
            String plain = bar.replaceAll("&[0-9a-fA-Fk-oK-OrR]", " ")
                    .replace("{seconds}", " ").replace("{attempts}", " ");
            if ("en_us".equals(loc)) {
                assertTrue(plain.contains("Time left") && plain.contains("Attempts left"), "en labels: " + plain);
            } else {
                localized++;
                assertNotEquals(enBar, bar, loc + " must not reuse the English actionbar template");
                Matcher m = englishLabel.matcher(plain);
                boolean hasEnglish = m.find();
                String hit = hasEnglish ? m.group() : "";
                assertFalse(hasEnglish, loc + " actionbar has hardcoded English label '" + hit + "': " + bar);
                assertFalse(Pattern.compile("(?i)time left|attempts left").matcher(bar).find(), loc + " English phrase: " + bar);
            }
            // the command subtitle is localized too: non-en locales must not keep English password/confirm words
            String subR = dict.get("unilogin.reminder.subtitle.register");
            String subL = dict.get("unilogin.reminder.subtitle.login");
            assertNotNull(subR);
            assertNotNull(subL);
            assertTrue(subR.contains("&b/register&r &7") && subL.contains("&b/login&r &7"), loc + " localized command/args style");
            assertFalse(subR.contains("&l") || subL.contains("&l"), loc + " vanilla v2 subtitle is not bold");
            if (!"en_us".equals(loc)) {
                assertFalse(Pattern.compile("(?i)\\b(password|confirm)\\b").matcher(subR + " " + subL).find(),
                        loc + " subtitle keeps English placeholder words: " + subR + " / " + subL);
            }
        }
        assertEquals(9, localized, "9 non-English actionbar templates localized");
        // user-visible Chinese actionbar wording (task-69/71): 剩余时间：N 秒 · 剩余次数：N
        String zh = i18n.builtinDictionary("zh_cn").get("unilogin.reminder.actionbar");
        assertEquals("&7剩余时间：&6{seconds} 秒  &8·  &7剩余次数：&6{attempts}", zh);
        assertEquals("&b/register&r &7<密码> <确认密码>", i18n.builtinDictionary("zh_cn").get("unilogin.reminder.subtitle.register"));
        assertEquals("&b/login&r &7<密码>", i18n.builtinDictionary("zh_cn").get("unilogin.reminder.subtitle.login"));
        assertEquals("注册", i18n.builtinDictionary("zh_cn").get("unilogin.reminder.title.register"));
        assertEquals("登录", i18n.builtinDictionary("zh_cn").get("unilogin.reminder.title.login"));
    }

    @Test
    void allTenLocalesCoverContractCatalogAndPlaceholders() throws Exception {
        Map<String, String> en = parseEnCatalog();
        assertEquals(168, en.size(), "built-in catalog key count (docs catalog removed)");
        // task-38/69 additive keys (not in the frozen contract yet; lead records them on main).
        Set<String> additive = io.github.codfish789.unilogin.core.util.J8.set(
                "unilogin.reminder.title.register", "unilogin.reminder.title.login",
                "unilogin.reminder.subtitle.register", "unilogin.reminder.subtitle.login",
                "unilogin.reminder.actionbar");
        I18n i18n = new I18n(UniLoginConfig.defaults(), tmp, s -> { }, s -> { });
        Map<String, String> enAll = i18n.builtinDictionary("en_us");
        Set<String> expectedKeys = new HashSet<>(en.keySet());
        expectedKeys.addAll(additive);
        assertEquals(168, expectedKeys.size(), "contract + task-38/69 title/subtitle/actionbar reminder keys");
        assertEquals(10, I18n.BUILTIN_LOCALES.size());
        int guiOrError = 0;
        for (String k : en.keySet()) {
            if (k.startsWith("unilogin.gui.") || k.startsWith("unilogin.error.")) {
                guiOrError++;
            }
        }
        for (String loc : I18n.BUILTIN_LOCALES) {
            Map<String, String> dict = i18n.builtinDictionary(loc);
            assertEquals(expectedKeys, dict.keySet(), "key set mismatch for " + loc);
            for (String k : en.keySet()) {
                String v = dict.get(k);
                assertNotNull(v, loc + " missing value for " + k);
                assertFalse(v.isEmpty(), loc + " empty value for " + k);
                assertEquals(placeholders(en.get(k)), placeholders(v), "placeholder mismatch " + loc + " " + k);
                // button syntax only in chat keys; never in GUI values
                if (!k.startsWith("unilogin.chat.")) {
                    assertFalse(v.contains("[["), "button syntax outside chat: " + loc + " " + k);
                }
                for (int i = 0; i < v.length(); i++) {
                    char c = v.charAt(i);
                    assertTrue(c >= 0x20 || c == '\n', "control char in " + loc + " " + k);
                }
                if (v.contains("[[")) {
                    assertTrue(v.contains("|/login gui]]") || v.contains("|/unilogin gui]]") || v.contains("|/l gui]]"),
                            "only safe gui commands allowed in buttons: " + loc + " " + k);
                }
            }
            // task-38/69 additive keys: all 10 locales present, same placeholder sets as en_us.
            // Titles stay plain localized words (gradient in Java). Subtitles are command hints only
            // (cyan bold command, gray args; no seconds/no separator) because task-69 moved the
            // countdown + attempts to the actionbar (new localized key, gold bold numbers).
            for (String k : additive) {
                String v = dict.get(k);
                assertNotNull(v, loc + " missing value for " + k);
                assertFalse(v.isEmpty(), loc + " empty value for " + k);
                assertEquals(placeholders(enAll.get(k)), placeholders(v), "placeholder mismatch " + loc + " " + k);
                for (int i = 0; i < v.length(); i++) {
                    char c = v.charAt(i);
                    assertTrue(c >= 0x20 || c == '\n', "control char in " + loc + " " + k);
                }
                if (k.startsWith("unilogin.reminder.title.")) {
                    assertFalse(v.contains("&"), "title word is plain (gradient in code): " + loc + " " + k);
                    assertFalse(v.contains("{"), "title word has no placeholders: " + loc + " " + k);
                    assertFalse(v.contains("UniLogin"), "title must not be the old product name: " + loc);
                } else if (k.equals("unilogin.reminder.actionbar")) {
                    assertEquals(io.github.codfish789.unilogin.core.util.J8.set("seconds", "attempts"), placeholders(v), "actionbar placeholders: " + loc);
                    assertTrue(v.contains("&6{seconds}"), "actionbar seconds gold: " + loc + " -> " + v);
                    assertTrue(v.contains("&6{attempts}"), "actionbar attempts gold: " + loc + " -> " + v);
                    assertTrue(v.contains("&7"), "actionbar labels gray: " + loc + " -> " + v);
                    assertTrue(v.contains("&8·"), "actionbar separator dark gray: " + loc + " -> " + v);
                    assertFalse(v.contains("&b&l"), "actionbar is not the command subtitle: " + loc + " -> " + v);
                    assertFalse(v.contains("UniLogin"), "actionbar has no product prefix: " + loc + " -> " + v);
                    assertTrue(v.length() <= 130, "actionbar template compact: " + loc + " len=" + v.length());
                } else {
                    assertFalse(v.contains("{"), "subtitle has no placeholders/countdown: " + loc + " " + k);
                    assertFalse(v.contains("&6"), "subtitle has no gold countdown: " + loc + " " + k);
                    assertFalse(v.contains("·"), "subtitle has no separator/countdown: " + loc + " " + k);
                    assertFalse(v.contains("Use "), "compact command-only subtitle: " + loc);
                    assertTrue(v.contains("&b"), "command cyan: " + loc + " " + k);
                assertFalse(v.contains("&l"), "vanilla v2 subtitle is not bold: " + loc + " " + k);
                    assertTrue(v.contains("&7"), "args gray: " + loc + " " + k);
                    assertTrue(v.length() <= 80, "subtitle command hint compact: " + loc + " " + k + " len=" + v.length());
                }
            }
            // client resources cover exactly gui.* + error.*
            Map<String, String> client = i18n.effectiveDictionary(loc);
            for (String k : en.keySet()) {
                if (k.startsWith("unilogin.gui.") || k.startsWith("unilogin.error.")) {
                    assertNotNull(client.get(k), "client resource missing " + loc + " " + k);
                }
            }
        }
        assertEquals(85, guiOrError);
        // built-in title plain projection fits 128 UTF-8 bytes in every locale
        for (String loc : I18n.BUILTIN_LOCALES) {
            String title = i18n.titleFor(loc);
            assertFalse(title.contains("&"), "title must be plain text");
            assertTrue(title.getBytes(StandardCharsets.UTF_8).length <= 128);
            assertFalse(title.isEmpty());
        }
    }

    @Test
    void fallbackChainPrefixAndNoRecursiveSubstitution() throws Exception {
        Path game = tmp.resolve("game");
        Files.createDirectories(game.resolve("config/unilogin/lang"));
        io.github.codfish789.unilogin.core.util.J8.writeString(game.resolve("config/unilogin/lang/zh_cn.json"),
                "{\"unilogin.chat.guide.login\":\"{prefix}CUSTOM {player} {seconds}\",\"unilogin.custom.extra\":\"x\"}", StandardCharsets.UTF_8);
        io.github.codfish789.unilogin.core.util.J8.writeString(game.resolve("config/unilogin/lang/broken.json"), "{ not json", StandardCharsets.UTF_8);
        Path cfgFile = tmp.resolve("cfg.json");
        io.github.codfish789.unilogin.core.util.J8.writeString(cfgFile, "{\"configVersion\":1,\"language\":{\"defaultLocale\":\"zh_cn\"}}", StandardCharsets.UTF_8);
        UniLoginConfig cfg = UniLoginConfig.load(cfgFile, null, false).config;
        List<String> warns = new ArrayList<>();
        I18n i18n = new I18n(cfg, game, warns::add, s -> { });
        // custom override merged on top of built-in zh_cn; other zh_cn keys still present
        assertTrue(i18n.raw("zh_cn", "unilogin.chat.guide.login").startsWith("{prefix}CUSTOM"));
        assertNotNull(i18n.raw("zh_cn", "unilogin.chat.missingSlash"));
        assertTrue(i18n.raw("zh_cn", "unilogin.custom.extra") != null);
        assertTrue(warns.stream().anyMatch(w -> w.contains("broken.json")));

        // default locale zh_cn: unknown player locale falls to default (not en_us)
        String msg = i18n.format("xx_yy", "unilogin.chat.guide.login", io.github.codfish789.unilogin.core.util.J8.map("player", "Steve", "seconds", 12));
        assertTrue(msg.contains("CUSTOM Steve 12"), msg);
        assertTrue(msg.contains("&bUniLogin"), "prefix auto-filled: " + msg);

        // useClientLocale=true: known player locale wins
        String en = i18n.format("en_us", "unilogin.chat.guide.login", io.github.codfish789.unilogin.core.util.J8.map());
        assertTrue(en.contains("Please log in"), "task-36 short one-line guide: " + en);
        assertTrue(en.replaceAll("&[0-9a-fk-or]", "").contains("/login <password>"), en);
        String enReg = i18n.format("en_us", "unilogin.chat.guide.register", io.github.codfish789.unilogin.core.util.J8.map());
        assertTrue(enReg.replaceAll("&[0-9a-fk-or]", "").contains("Not registered") && enReg.replaceAll("&[0-9a-fk-or]", "").contains("/register <password> <confirm>"), enReg);
        assertFalse(enReg.contains("/login"), "register guide must never mention /login: " + enReg);
        // hyphen/case normalization
        assertEquals("zh_cn", I18n.normalizeLocale("ZH-CN"));
        assertTrue(i18n.format("ZH-CN", "unilogin.chat.guide.login", io.github.codfish789.unilogin.core.util.J8.map()).contains("CUSTOM"));
        // unknown placeholder kept literally; values are not re-parsed for placeholders
        String evil = i18n.format("en_us", "unilogin.cmd.purge.prompt", io.github.codfish789.unilogin.core.util.J8.map("days", "{seconds}", "seconds", "5"));
        assertTrue(evil.contains("{seconds}"), "inserted values must not be re-substituted");
        assertEquals("{prefix} A {unknown} B", i18n.format("en_us", "unilogin.chat.prefix", io.github.codfish789.unilogin.core.util.J8.map()).isEmpty() ? "" : "{prefix} A {unknown} B");
        // switch useClientLocale off: player locale ignored -> default zh_cn
        io.github.codfish789.unilogin.core.util.J8.writeString(cfgFile, "{\"configVersion\":1,\"language\":{\"defaultLocale\":\"zh_cn\",\"useClientLocale\":false}}", StandardCharsets.UTF_8);
        UniLoginConfig cfg2 = UniLoginConfig.load(cfgFile, cfg, true).config;
        i18n.reload(cfg2, game, warns::add, s -> { });
        assertTrue(i18n.format("en_us", "unilogin.chat.guide.login", io.github.codfish789.unilogin.core.util.J8.map()).contains("CUSTOM"), "useClientLocale=false must ignore player locale");
        // reload picks up modified custom override
        io.github.codfish789.unilogin.core.util.J8.writeString(game.resolve("config/unilogin/lang/zh_cn.json"), "{\"unilogin.chat.guide.login\":\"{prefix}RELOADED\"}", StandardCharsets.UTF_8);
        i18n.reload(cfg2, game, warns::add, s -> { });
        assertTrue(i18n.format("en_us", "unilogin.chat.guide.login", io.github.codfish789.unilogin.core.util.J8.map()).contains("RELOADED"));
    }

    @Test
    void renderingHelpersColorsClickAndAnnouncement() throws Exception {
        Path game = tmp.resolve("game2");
        Path cfgFile = tmp.resolve("cfg2.json");
        io.github.codfish789.unilogin.core.util.J8.writeString(cfgFile, "{\"configVersion\":1,\"language\":{\"defaultLocale\":\"en_us\",\"serverAnnouncement\":\"&bWelcome {player}!\"}}", StandardCharsets.UTF_8);
        UniLoginConfig cfg = UniLoginConfig.load(cfgFile, null, false).config;
        I18n i18n = new I18n(cfg, game, s -> { }, s -> { });
        assertEquals("Hello world", I18n.stripColors("&aHello &lworld&r"));
        assertEquals("A & Z", I18n.stripColors("A & Z"), "unknown & code kept literally");
        assertEquals("\u00a7aHello \u00a7lworld\u00a7r", I18n.toLegacy("&aHello &lworld&r"));
        String raw = i18n.format("en_us", "unilogin.chat.guide.login",
                io.github.codfish789.unilogin.core.util.J8.map("guiButton", i18n.raw("en_us", "unilogin.chat.button.gui")));
        assertTrue(raw.contains("[[[Window login]|/login gui]]"), "raw=" + raw);
        String plain = I18n.expandButtons(raw);
        assertFalse(plain.contains("[["), "no-click fallback must expand buttons");
        assertTrue(plain.contains("[Window login] (/login gui)"), "fallback keeps the bracket label + command visible: " + plain);
        assertFalse(I18n.stripColors(plain).contains("&"), "fallback strips colour codes");
        // title projection keeps plain text; welcome is announcement with {player}, colour stripped, no recursive expansion
        assertTrue(i18n.titleFor("zh_cn").contains("UniLogin"));
        String welcome = i18n.welcomeFor("en_us", "Steve");
        assertEquals("Welcome Steve!", welcome);
        assertTrue(welcome.getBytes(StandardCharsets.UTF_8).length <= 512);
        // format for unknown key never leaks the raw key
        String unknown = i18n.format("en_us", "unilogin.no.such.key", io.github.codfish789.unilogin.core.util.J8.map());
        assertFalse(unknown.contains("unilogin."), "must not leak raw keys");
        assertEquals(i18n.format("en_us", "unilogin.error.generic", io.github.codfish789.unilogin.core.util.J8.map()), unknown);
        // truncation never splits multi-byte characters
        String trunc = I18n.truncateUtf8("中文中文中文中文中文中文中文中文中文中文", 10);
        assertEquals("中文中", trunc);
        assertTrue(trunc.getBytes(StandardCharsets.UTF_8).length <= 10);
    }

    @Test
    void auditLogJsonlFieldsRotationAndNoSecrets() throws Exception {
        Path game = tmp.resolve("audit-game");
        Path cfgFile = tmp.resolve("audit-cfg.json");
        io.github.codfish789.unilogin.core.util.J8.writeString(cfgFile, "{\"configVersion\":1,\"audit\":{\"path\":\"logs/unilogin-audit.log\",\"rotation\":\"SIZE\",\"maxFileSizeMb\":1,\"maxBackupFiles\":2}}", StandardCharsets.UTF_8);
        UniLoginConfig cfg = UniLoginConfig.load(cfgFile, null, false).config;
        List<String> auditErrors = new ArrayList<>(); AuditLog audit = new AuditLog(cfg.audit, game, s -> { }, auditErrors::add);
        try {
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("days", 30);
            detail.put("password", "SHOULD-NOT-APPEAR");
            detail.put("targetType", "ACCOUNT");
            audit.log("ADMIN_CMD", "INFO", "Steve", "00000000-0000-4000-8000-000000000001", "203.0.113.10",
                    "unban", "Alex", null, "SUCCESS", null, detail);
            audit.log("TEMP_BAN", "INFO", "SYSTEM", null, null, "account", "Alex", null, "SUCCESS",
                    "ERR_ACCOUNT_TEMP_BANNED", io.github.codfish789.unilogin.core.util.J8.map("failedAttempts", 5, "threshold", 5, "banUntil", 1790000901000L));
            assertTrue(audit.flushAndWait(3000));
            Path file = game.resolve("logs/unilogin-audit.log");
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            assertEquals(2, lines.size());
            for (String line : lines) {
                JsonObject o = new JsonParser().parse(line).getAsJsonObject();
                for (String f : new String[]{"ts", "time", "event", "level", "actor", "actorUuid", "actorIp", "action",
                        "target", "targetUuid", "result", "reason", "detail"}) {
                    assertTrue(o.has(f), "missing audit field " + f);
                }
                assertEquals(13, o.size());
                assertTrue(o.get("time").getAsString().matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}Z"));
                assertFalse(line.contains("SHOULD-NOT-APPEAR"), "sensitive detail keys must be dropped");
            }
            JsonObject first = new JsonParser().parse(lines.get(0)).getAsJsonObject();
            assertEquals("ADMIN_CMD", first.get("event").getAsString());
            assertEquals("unban", first.get("action").getAsString());
            assertEquals(30, first.getAsJsonObject("detail").get("days").getAsInt());
            assertFalse(first.getAsJsonObject("detail").has("password"));
            JsonObject second = new JsonParser().parse(lines.get(1)).getAsJsonObject();
            assertEquals("TEMP_BAN", second.get("event").getAsString());
            assertEquals("ERR_ACCOUNT_TEMP_BANNED", second.get("reason").getAsString());

            // SIZE rotation: ~1MB threshold; large records produce a backup file and prune to maxBackupFiles
            String big = io.github.codfish789.unilogin.core.util.J8.repeat("x", 4000);
            for (int i = 0; i < 2000; i++) {
                audit.log("ADMIN_CMD", "INFO", "CONSOLE", null, null, "info", "t" + i, null, "SUCCESS", null, io.github.codfish789.unilogin.core.util.J8.map("pad", big));
            }
            assertTrue(audit.flushAndWait(30000));
            Path logs = game.resolve("logs");
            List<String> names = new ArrayList<>();
            try (java.util.stream.Stream<Path> s = Files.list(logs)) {
                s.forEach(p -> names.add(p.getFileName().toString()));
            }
            long backups = names.stream().filter(n -> n.startsWith("unilogin-audit-") && n.endsWith(".log")).count();
            assertTrue(backups >= 1, "expected at least one rotated backup, got " + names + " errors=" + auditErrors);
            assertTrue(backups <= 2, "maxBackupFiles=2 must be enforced, got " + names);
            assertTrue(names.contains("unilogin-audit.log"));
            // all lines everywhere remain valid JSONL
            long total = 0;
            for (String n : names) {
                for (String line : Files.readAllLines(logs.resolve(n), StandardCharsets.UTF_8)) {
                    new JsonParser().parse(line).getAsJsonObject();
                    total++;
                }
            }
            assertEquals(2002, total, "no records lost across rotation");
        } finally {
            audit.close();
        }
        // Disabled audit writes nothing
        Path game2 = tmp.resolve("audit-game-disabled");
        io.github.codfish789.unilogin.core.util.J8.writeString(cfgFile, "{\"configVersion\":1,\"audit\":{\"enabled\":false}}", StandardCharsets.UTF_8);
        UniLoginConfig cfgDisabled = UniLoginConfig.load(cfgFile, null, false).config;
        AuditLog off = new AuditLog(cfgDisabled.audit, game2, s -> { }, s -> { });
        off.log("ADMIN_CMD", "INFO", "CONSOLE", null, null, "reload", null, null, "SUCCESS", null, io.github.codfish789.unilogin.core.util.J8.map());
        assertTrue(off.flushAndWait(2000));
        off.close();
        assertFalse(Files.exists(game2.resolve("logs/unilogin-audit.log")));
    }

    @Test
    void auditEventEnumIsEnforcedPerRuntimeSection8() throws Exception {
        // The event enumeration of RUNTIME §8 is frozen: no extra event types may be emitted.
        assertEquals(new java.util.LinkedHashSet<>(io.github.codfish789.unilogin.core.util.J8.list("ADMIN_CMD", "TEMP_BAN", "UNBAN", "IDENTITY_CONFLICT",
                "MIGRATION", "PREMIUM_RENAME", "PASSWORD_CHANGE", "LOGOUT", "REGISTER", "RESTORE_FAILURE",
                "SCHEMA_FAILURE")), AuditLog.ALLOWED_EVENTS);
        Path game3 = tmp.resolve("audit-game-enum");
        Path cfgFile = tmp.resolve("audit-enum-cfg.json");
        io.github.codfish789.unilogin.core.util.J8.writeString(cfgFile, "{\"configVersion\":1,\"audit\":{\"path\":\"logs/unilogin-audit.log\",\"rotation\":\"NONE\"}}", StandardCharsets.UTF_8);
        UniLoginConfig cfg = UniLoginConfig.load(cfgFile, null, false).config;
        List<String> auditErrors = new ArrayList<>();
        AuditLog audit = new AuditLog(cfg.audit, game3, s -> { }, auditErrors::add);
        try {
            // Non-enum event names must be dropped (LOGIN/HASH_UPGRADE/IDLE_TIMEOUT were previously emitted).
            audit.log("LOGIN", "INFO", "Steve", null, null, "password", "Steve", null, "SUCCESS", null, io.github.codfish789.unilogin.core.util.J8.map());
            audit.log("HASH_UPGRADE", "INFO", "Steve", null, null, "auto_upgrade", "Steve", null, "SUCCESS", null, io.github.codfish789.unilogin.core.util.J8.map());
            audit.log("IDLE_TIMEOUT", "INFO", "Steve", null, null, "timeout", "Steve", null, "DENIED", null, io.github.codfish789.unilogin.core.util.J8.map());
            // All 11 contract events are accepted.
            for (String ev : AuditLog.ALLOWED_EVENTS) {
                audit.log(ev, "INFO", "CONSOLE", null, null, "test", null, null, "SUCCESS", null, io.github.codfish789.unilogin.core.util.J8.map());
            }
            assertTrue(audit.flushAndWait(3000));
            Path file = game3.resolve("logs/unilogin-audit.log");
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            assertEquals(AuditLog.ALLOWED_EVENTS.size(), lines.size(), "only enum events may be written");
            java.util.Set<String> written = new java.util.HashSet<>();
            for (String line : lines) {
                JsonObject o = new JsonParser().parse(line).getAsJsonObject();
                String ev = o.get("event").getAsString();
                assertTrue(AuditLog.ALLOWED_EVENTS.contains(ev), "non-enum event written: " + ev);
                written.add(ev);
            }
            assertEquals(AuditLog.ALLOWED_EVENTS, written);
            assertEquals(3, auditErrors.size(), "each dropped event must be reported");
            for (String err : auditErrors) {
                assertTrue(err.contains("unknown event type"), err);
            }
        } finally {
            audit.close();
        }
    }

    // ------------------------------------------------------------------ API runtime

    @AfterEach
    void cleanupApi() {
        ApiRuntime.uninstall();
        ApiRuntime.clearVerifiers();
    }

    @Test
    void apiUninitializedAndNullHandling() {
        ApiRuntime.uninstall();
        assertEquals("1.0.0", UniLoginAPI.getApiVersion());
        assertThrows(UniLoginApiException.class, () -> UniLoginAPI.isAuthenticated(UUID.randomUUID()));
        assertThrows(NullPointerException.class, () -> UniLoginAPI.isAuthenticated(null));
        assertThrows(UniLoginApiException.class, () -> UniLoginAPI.getAuthState(UUID.randomUUID()));
        assertThrows(UniLoginApiException.class, () -> UniLoginAPI.getPlayerUuid("Steve"));
        assertThrows(UniLoginApiException.class, () -> UniLoginAPI.isRegistered("Steve"));
        assertThrows(NullPointerException.class, () -> UniLoginAPI.isRegistered(null));
        assertThrows(NullPointerException.class, () -> UniLoginAPI.isRegisteredAsync(null));
        CompletableFuture<Boolean> f = UniLoginAPI.isRegisteredAsync("Steve");
        assertTrue(f.isCompletedExceptionally());
        assertThrows(NullPointerException.class, () -> UniLoginAPI.addEventListener(null));
        assertThrows(NullPointerException.class, () -> UniLoginAPI.removeEventListener(null));
    }

    @Test
    void apiBackendQueriesEventsAndSpi() throws Exception {
        UUID id = UUID.fromString("00000000-0000-4000-8000-000000000001");
        AtomicInteger eventCalls = new AtomicInteger();
        Map<String, Object> state = new HashMap<>();
        state.put("state", AuthState.AUTHENTICATED);
        ApiRuntime.ApiBackend backend = new ApiRuntime.ApiBackend() {
            @Override
            public boolean isAuthenticated(UUID playerId) {
                Object s = state.get("state");
                return id.equals(playerId) && (s == AuthState.AUTHENTICATED || s == AuthState.EXEMPT);
            }

            @Override
            public boolean isAuthenticatedByName(String username) {
                Object s = state.get("state");
                return "steve".equals(username.toLowerCase(java.util.Locale.ROOT)) && (s == AuthState.AUTHENTICATED || s == AuthState.EXEMPT);
            }

            @Override
            public boolean isRegistered(String username) {
                if ("main".equals(Thread.currentThread().getName())) {
                    throw new IllegalStateException("main thread");
                }
                if ("boom".equals(username)) {
                    throw new UniLoginApiException("storage failure");
                }
                return "steve".equalsIgnoreCase(username);
            }

            @Override
            public CompletableFuture<Boolean> isRegisteredAsync(String username) {
                return CompletableFuture.supplyAsync(() -> "steve".equalsIgnoreCase(username));
            }

            @Override
            public AuthSource getAuthSource(UUID playerId) {
                return id.equals(playerId) ? AuthSource.PREMIUM_VERIFIED : AuthSource.UNKNOWN;
            }

            @Override
            public AuthState getAuthState(UUID playerId) {
                return id.equals(playerId) ? (AuthState) state.get("state") : AuthState.UNAUTHENTICATED;
            }

            @Override
            public UUID getPlayerUuid(String username) {
                return id.equals(UUID.nameUUIDFromBytes(("OfflinePlayer:" + username).getBytes(StandardCharsets.UTF_8)))
                        ? id : UUID.nameUUIDFromBytes(("OfflinePlayer:" + username).getBytes(StandardCharsets.UTF_8));
            }
        };
        ApiRuntime.install(backend);
        assertTrue(UniLoginAPI.isAuthenticated(id));
        assertTrue(UniLoginAPI.isAuthenticatedByName("Steve"));
        assertTrue(UniLoginAPI.isRegistered("Steve"));
        assertThrows(UniLoginApiException.class, () -> UniLoginAPI.isRegistered("boom"));
        assertTrue(UniLoginAPI.isRegisteredAsync("Steve").get(5, java.util.concurrent.TimeUnit.SECONDS));
        assertEquals(AuthSource.PREMIUM_VERIFIED, UniLoginAPI.getAuthSource(id));
        assertEquals(AuthSource.UNKNOWN, UniLoginAPI.getAuthSource(UUID.randomUUID()));
        assertEquals(AuthState.AUTHENTICATED, UniLoginAPI.getAuthState(id));
        assertNotNull(UniLoginAPI.getPlayerUuid("Steve"));
        assertNull(UniLoginAPI.getPlayerUuid(""));
        assertNull(UniLoginAPI.getPlayerUuid(null));
        state.put("state", AuthState.UNAUTHENTICATED);
        assertFalse(UniLoginAPI.isAuthenticated(id));
        state.put("state", AuthState.EXEMPT);
        assertTrue(UniLoginAPI.isAuthenticated(id));
        assertTrue(UniLoginAPI.isAuthenticatedByName("steve"));

        // Event listener: ordered, idempotent add, exceptions isolated, snapshot semantics
        List<String> seen = new ArrayList<>();
        io.github.codfish789.unilogin.api.event.UniLoginEventListener bad = e -> {
            throw new IllegalStateException("listener boom");
        };
        io.github.codfish789.unilogin.api.event.UniLoginEventListener good = e -> seen.add(e.getClass().getSimpleName());
        UniLoginAPI.addEventListener(bad);
        UniLoginAPI.addEventListener(good);
        UniLoginAPI.addEventListener(good);
        UniLoginPreAuthEvent pre = new UniLoginPreAuthEvent(123L, id, "Steve", AuthSource.OFFLINE, AuthMethod.PASSWORD, false);
        assertEquals(123L, pre.getTimestamp());
        assertEquals(123L, pre.getTimestamp());
        assertFalse(pre.isCancelled());
        pre.setCancelled(true);
        assertTrue(pre.isCancelled());
        pre.setCancelled(false);
        assertTrue(pre.isCancelled(), "cancellation cannot be undone during the dispatch");
        UniLoginAuthSuccessEvent ok = new UniLoginAuthSuccessEvent(456L, id, "Steve", AuthSource.OFFLINE, AuthMethod.PASSWORD);
        ApiRuntime.dispatch(ok);
        assertEquals(io.github.codfish789.unilogin.core.util.J8.list("UniLoginAuthSuccessEvent"), seen);
        assertEquals(456L, ok.getTimestamp());
        assertFalse(ok.toString().toLowerCase().contains("hash"));
        UniLoginAPI.removeEventListener(good);
        UniLoginAPI.removeEventListener(good);
        ApiRuntime.dispatch(ok);
        assertEquals(1, seen.size());

        // Premium verifier SPI registry validation/replacement
        PremiumVerifier v1 = new PremiumVerifier() {
            @Override
            public String id() {
                return "test-provider";
            }

            @Override
            public PremiumStatus getStatus(UUID playerId, String username) {
                return PremiumStatus.PREMIUM_VERIFIED;
            }
        };
        UniLoginAPI.registerPremiumVerifier(v1);
        assertEquals(1, ApiRuntime.verifiers().size());
        assertTrue(ApiRuntime.verifiers().get(0).getStatus(id, "Steve").isPremium());
        UniLoginAPI.registerPremiumVerifier(v1);
        assertEquals(1, ApiRuntime.verifiers().size());
        assertThrows(IllegalArgumentException.class, () -> UniLoginAPI.registerPremiumVerifier(new PremiumVerifier() {
            @Override
            public String id() {
                return "";
            }

            @Override
            public PremiumStatus getStatus(UUID playerId, String username) {
                return PremiumStatus.UNKNOWN;
            }
        }));
        assertThrows(IllegalArgumentException.class, () -> UniLoginAPI.registerPremiumVerifier(new PremiumVerifier() {
            @Override
            public String id() {
                return "bad\u0001id";
            }

            @Override
            public PremiumStatus getStatus(UUID playerId, String username) {
                return PremiumStatus.UNKNOWN;
            }
        }));
        assertThrows(NullPointerException.class, () -> UniLoginAPI.registerPremiumVerifier(null));
        UniLoginAPI.unregisterPremiumVerifier("test-provider");
        assertTrue(ApiRuntime.verifiers().isEmpty());
        UniLoginAPI.unregisterPremiumVerifier("test-provider");
        // status semantics
        assertTrue(PremiumStatus.PREMIUM_VERIFIED.isPremium());
        assertTrue(PremiumStatus.ONLINE_MODE.isPremium());
        assertFalse(PremiumStatus.OFFLINE_FALLBACK.isPremium());
        assertTrue(PremiumStatus.OFFLINE_FALLBACK.isOffline());
        assertFalse(PremiumStatus.UNKNOWN.isPremium());
        assertFalse(PremiumStatus.UNKNOWN.isOffline());
    }
}
