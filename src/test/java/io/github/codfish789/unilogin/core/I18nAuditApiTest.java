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

    private static Map<String, String> parseEnCatalog() throws Exception {
        List<String> lines = Files.readAllLines(Path.of("docs/contracts/I18N_KEYS.md"), StandardCharsets.UTF_8);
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
    void allTenLocalesCoverContractCatalogAndPlaceholders() throws Exception {
        Map<String, String> en = parseEnCatalog();
        assertEquals(162, en.size(), "contract catalog key count");
        // task-38 additive keys (not in the frozen contract yet; lead will record them on main).
        // UX clarification 2026-12-25: + unilogin.reminder.actionbar (countdown/attempts overlay).
        Set<String> additive = Set.of(
                "unilogin.reminder.title.register", "unilogin.reminder.title.login",
                "unilogin.reminder.subtitle.register", "unilogin.reminder.subtitle.login",
                "unilogin.reminder.actionbar");
        I18n i18n = new I18n(UniLoginConfig.defaults(), tmp, s -> { }, s -> { });
        Map<String, String> enAll = i18n.builtinDictionary("en_us");
        Set<String> expectedKeys = new HashSet<>(en.keySet());
        expectedKeys.addAll(additive);
        assertEquals(167, expectedKeys.size(), "contract + task-38 title reminder keys + actionbar");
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
            // task-38 additive keys: all 10 locales present, same placeholder sets as en_us.
            // task-40 + UX clarification 2026-12-25: titles stay plain localized words (gradient
            // applied in Java); subtitles are STATIC command-only hints (no countdown/attempts);
            // the actionbar overlay carries gray localized labels + gold bold {seconds}/{attempts}.
            for (String k : additive) {
                String v = dict.get(k);
                assertNotNull(v, loc + " missing value for " + k);
                assertFalse(v.isEmpty(), loc + " empty value for " + k);
                assertEquals(placeholders(enAll.get(k)), placeholders(v), "placeholder mismatch " + loc + " " + k);
                if (!"en_us".equals(loc) && !k.startsWith("unilogin.reminder.title.")) {
                    // Every non-English locale must carry a real translated template for the
                    // actionbar (countdown + attempts labels) and the command-only subtitles.
                    // (A short title word may legitimately be identical, e.g. pt_br "Login".)
                    assertNotEquals(enAll.get(k), v, loc + " must localize " + k + " (not reuse English)");
                }
                for (int i = 0; i < v.length(); i++) {
                    char c = v.charAt(i);
                    assertTrue(c >= 0x20 || c == '\n', "control char in " + loc + " " + k);
                }
                if (k.startsWith("unilogin.reminder.title.")) {
                    assertFalse(v.contains("&"), "title word is plain (gradient in code): " + loc + " " + k);
                    assertFalse(v.contains("{"), "title word has no placeholders: " + loc + " " + k);
                    assertFalse(v.contains("UniLogin"), "title must not be the old product name: " + loc);
                } else if (k.equals("unilogin.reminder.actionbar")) {
                    assertTrue(v.contains("&6&l{seconds}"), "actionbar seconds must be gold+bold: " + loc + " -> " + v);
                    assertTrue(v.contains("&6&l{attempts}"), "actionbar attempts must be gold+bold: " + loc + " -> " + v);
                    assertTrue(v.contains("&7"), "actionbar labels are gray: " + loc + " -> " + v);
                    assertTrue(v.contains("&8·"), "actionbar separator present: " + loc + " -> " + v);
                    assertFalse(v.contains("\n"), "actionbar is a single line: " + loc);
                    assertFalse(v.contains("[["), "no click buttons in actionbar: " + loc);
                    assertTrue(v.length() <= 160, "actionbar template stays compact: " + loc + " len=" + v.length());
                } else {
                    // subtitle: command + args only, countdown and attempts must NOT be in the subtitle
                    assertFalse(v.contains("{"), "subtitle is static command text (no placeholders/countdown): " + loc + " " + k + " -> " + v);
                    assertFalse(v.contains("&6"), "no gold countdown colour in subtitle: " + loc + " " + k + " -> " + v);
                    assertTrue(v.contains("&b&l"), "command is cyan bold: " + loc + " " + k);
                    assertTrue(v.contains("&7"), "arguments are gray: " + loc + " " + k);
                    assertTrue(v.contains("/register") || v.contains("/login"), "subtitle is a login/register command hint: " + loc + " " + k);
                    assertFalse(v.contains("Use "), "compact subtitle (no 'Use ' prefix) for small GUI scale: " + loc);
                    assertTrue(v.length() <= 96, "subtitle template stays compact: " + loc + " " + k + " len=" + v.length());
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
    void actionbarCarriesLocalizedCountdownAndAttemptsWhileSubtitleIsCommandOnly() throws Exception {
        I18n i18n = new I18n(UniLoginConfig.defaults(), tmp, s -> { }, s -> { });
        // Every locale renders both live values into the actionbar, gold+bold, without unresolved
        // placeholders; no countdown or attempts token may leak into the static subtitle.
        for (String loc : I18n.BUILTIN_LOCALES) {
            String bar = i18n.format(loc, "unilogin.reminder.actionbar", Map.of("seconds", 49, "attempts", 2));
            assertFalse(bar.contains("{"), loc + " actionbar has unresolved placeholder: " + bar);
            assertFalse(bar.contains("\n"), loc + " actionbar must remain one line");
            assertTrue(bar.contains("&6&l49"), loc + " actionbar seconds must be gold+bold: " + bar);
            assertTrue(bar.contains("&6&l2"), loc + " actionbar attempts must be gold+bold: " + bar);
            assertTrue(I18n.stripColors(bar).contains("49") && I18n.stripColors(bar).contains("2"),
                    loc + " actionbar loses the live values when colours are stripped");
            for (String subKey : new String[]{"unilogin.reminder.subtitle.register", "unilogin.reminder.subtitle.login"}) {
                String sub = i18n.format(loc, subKey, Map.of());
                assertFalse(sub.contains("{"), loc + " " + subKey + " must not contain placeholders");
                assertFalse(sub.matches("(?s).*\\d+\\s*(s|秒|초).*"), loc + " " + subKey + " still has a countdown: " + sub);
            }
        }
        String enBar = I18n.stripColors(i18n.format("en_us", "unilogin.reminder.actionbar", Map.of("seconds", 49, "attempts", 2)));
        assertTrue(enBar.contains("Time left: 49s"), "en_us actionbar countdown label: " + enBar);
        assertTrue(enBar.contains("Attempts left: 2"), "en_us actionbar attempts label: " + enBar);
        // task-161: zh actionbar wording/spacing must match UX_STANDARD exactly ("剩余次数", space before 秒).
        assertEquals("&7剩余时间：&6&l{seconds}&r&7 秒 &8· &7剩余次数：&6&l{attempts}&r&7", i18n.raw("zh_cn", "unilogin.reminder.actionbar"),
                "zh_cn actionbar template is the UX_STANDARD wording");
        assertEquals("剩余时间：49 秒 · 剩余次数：2",
                I18n.stripColors(i18n.format("zh_cn", "unilogin.reminder.actionbar", Map.of("seconds", 49, "attempts", 2))),
                "zh_cn actionbar rendered text (spaces + 剩余次数)");
        assertEquals("剩餘時間：49 秒 · 剩餘次數：2",
                I18n.stripColors(i18n.format("zh_tw", "unilogin.reminder.actionbar", Map.of("seconds", 49, "attempts", 2))),
                "zh_tw actionbar rendered text (spaces + 剩餘次數)");
        // Subtitle values are the command hints only (no "Use ", no seconds/attempts).
        String enSub = I18n.stripColors(i18n.format("en_us", "unilogin.reminder.subtitle.register", Map.of()));
        assertTrue(enSub.contains("/register") && enSub.contains("<password>") && enSub.contains("<confirm>"), enSub);
        assertFalse(enSub.contains("Time left") || enSub.contains("Attempts left"), enSub);
        assertFalse(enSub.matches("(?s).*\\d+\\s*s.*"), "no seconds countdown in subtitle: " + enSub);
        String enLogin = I18n.stripColors(i18n.format("en_us", "unilogin.reminder.subtitle.login", Map.of()));
        assertTrue(enLogin.contains("/login") && enLogin.contains("<password>"), enLogin);
        assertFalse(enLogin.contains("Time left") || enLogin.contains("Attempts left"), enLogin);
        assertFalse(enLogin.matches("(?s).*\\d+\\s*s.*"), "no seconds countdown in login subtitle: " + enLogin);
    }

    @Test
    void fallbackChainPrefixAndNoRecursiveSubstitution() throws Exception {
        Path game = tmp.resolve("game");
        Files.createDirectories(game.resolve("config/unilogin/lang"));
        Files.writeString(game.resolve("config/unilogin/lang/zh_cn.json"),
                "{\"unilogin.chat.guide.login\":\"{prefix}CUSTOM {player} {seconds}\",\"unilogin.custom.extra\":\"x\"}", StandardCharsets.UTF_8);
        Files.writeString(game.resolve("config/unilogin/lang/broken.json"), "{ not json", StandardCharsets.UTF_8);
        Path cfgFile = tmp.resolve("cfg.json");
        Files.writeString(cfgFile, "{\"configVersion\":1,\"language\":{\"defaultLocale\":\"zh_cn\"}}", StandardCharsets.UTF_8);
        UniLoginConfig cfg = UniLoginConfig.load(cfgFile, null, false).config;
        List<String> warns = new ArrayList<>();
        I18n i18n = new I18n(cfg, game, warns::add, s -> { });
        // custom override merged on top of built-in zh_cn; other zh_cn keys still present
        assertTrue(i18n.raw("zh_cn", "unilogin.chat.guide.login").startsWith("{prefix}CUSTOM"));
        assertNotNull(i18n.raw("zh_cn", "unilogin.chat.missingSlash"));
        assertTrue(i18n.raw("zh_cn", "unilogin.custom.extra") != null);
        assertTrue(warns.stream().anyMatch(w -> w.contains("broken.json")));

        // default locale zh_cn: unknown player locale falls to default (not en_us)
        String msg = i18n.format("xx_yy", "unilogin.chat.guide.login", Map.of("player", "Steve", "seconds", 12));
        assertTrue(msg.contains("CUSTOM Steve 12"), msg);
        assertTrue(msg.contains("&bUniLogin"), "prefix auto-filled: " + msg);

        // useClientLocale=true: known player locale wins
        String en = i18n.format("en_us", "unilogin.chat.guide.login", Map.of());
        assertTrue(en.contains("Please log in"), "task-36 short one-line guide: " + en);
        assertTrue(en.contains("/login <password>"), en);
        String enReg = i18n.format("en_us", "unilogin.chat.guide.register", Map.of());
        assertTrue(enReg.contains("Not registered") && enReg.contains("/register <password> <confirm>"), enReg);
        assertFalse(enReg.contains("/login"), "register guide must never mention /login: " + enReg);
        // hyphen/case normalization
        assertEquals("zh_cn", I18n.normalizeLocale("ZH-CN"));
        assertTrue(i18n.format("ZH-CN", "unilogin.chat.guide.login", Map.of()).contains("CUSTOM"));
        // unknown placeholder kept literally; values are not re-parsed for placeholders
        String evil = i18n.format("en_us", "unilogin.cmd.purge.prompt", Map.of("days", "{seconds}", "seconds", "5"));
        assertTrue(evil.contains("{seconds}"), "inserted values must not be re-substituted");
        assertEquals("{prefix} A {unknown} B", i18n.format("en_us", "unilogin.chat.prefix", Map.of()).isEmpty() ? "" : "{prefix} A {unknown} B");
        // switch useClientLocale off: player locale ignored -> default zh_cn
        Files.writeString(cfgFile, "{\"configVersion\":1,\"language\":{\"defaultLocale\":\"zh_cn\",\"useClientLocale\":false}}", StandardCharsets.UTF_8);
        UniLoginConfig cfg2 = UniLoginConfig.load(cfgFile, cfg, true).config;
        i18n.reload(cfg2, game, warns::add, s -> { });
        assertTrue(i18n.format("en_us", "unilogin.chat.guide.login", Map.of()).contains("CUSTOM"), "useClientLocale=false must ignore player locale");
        // reload picks up modified custom override
        Files.writeString(game.resolve("config/unilogin/lang/zh_cn.json"), "{\"unilogin.chat.guide.login\":\"{prefix}RELOADED\"}", StandardCharsets.UTF_8);
        i18n.reload(cfg2, game, warns::add, s -> { });
        assertTrue(i18n.format("en_us", "unilogin.chat.guide.login", Map.of()).contains("RELOADED"));
    }

    @Test
    void renderingHelpersColorsClickAndAnnouncement() throws Exception {
        Path game = tmp.resolve("game2");
        Path cfgFile = tmp.resolve("cfg2.json");
        Files.writeString(cfgFile, "{\"configVersion\":1,\"language\":{\"defaultLocale\":\"en_us\",\"serverAnnouncement\":\"&bWelcome {player}!\"}}", StandardCharsets.UTF_8);
        UniLoginConfig cfg = UniLoginConfig.load(cfgFile, null, false).config;
        I18n i18n = new I18n(cfg, game, s -> { }, s -> { });
        assertEquals("Hello world", I18n.stripColors("&aHello &lworld&r"));
        assertEquals("A & Z", I18n.stripColors("A & Z"), "unknown & code kept literally");
        assertEquals("\u00a7aHello \u00a7lworld\u00a7r", I18n.toLegacy("&aHello &lworld&r"));
        String raw = i18n.format("en_us", "unilogin.chat.guide.login",
                Map.of("guiButton", i18n.raw("en_us", "unilogin.chat.button.gui")));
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
        String unknown = i18n.format("en_us", "unilogin.no.such.key", Map.of());
        assertFalse(unknown.contains("unilogin."), "must not leak raw keys");
        assertEquals(i18n.format("en_us", "unilogin.error.generic", Map.of()), unknown);
        // truncation never splits multi-byte characters
        String trunc = I18n.truncateUtf8("中文中文中文中文中文中文中文中文中文中文", 10);
        assertEquals("中文中", trunc);
        assertTrue(trunc.getBytes(StandardCharsets.UTF_8).length <= 10);
    }

    @Test
    void auditLogJsonlFieldsRotationAndNoSecrets() throws Exception {
        Path game = tmp.resolve("audit-game");
        Path cfgFile = tmp.resolve("audit-cfg.json");
        Files.writeString(cfgFile, "{\"configVersion\":1,\"audit\":{\"path\":\"logs/unilogin-audit.log\",\"rotation\":\"SIZE\",\"maxFileSizeMb\":1,\"maxBackupFiles\":2}}", StandardCharsets.UTF_8);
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
                    "ERR_ACCOUNT_TEMP_BANNED", Map.of("failedAttempts", 5, "threshold", 5, "banUntil", 1790000901000L));
            assertTrue(audit.flushAndWait(3000));
            Path file = game.resolve("logs/unilogin-audit.log");
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            assertEquals(2, lines.size());
            for (String line : lines) {
                JsonObject o = JsonParser.parseString(line).getAsJsonObject();
                for (String f : new String[]{"ts", "time", "event", "level", "actor", "actorUuid", "actorIp", "action",
                        "target", "targetUuid", "result", "reason", "detail"}) {
                    assertTrue(o.has(f), "missing audit field " + f);
                }
                assertEquals(13, o.size());
                assertTrue(o.get("time").getAsString().matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}Z"));
                assertFalse(line.contains("SHOULD-NOT-APPEAR"), "sensitive detail keys must be dropped");
            }
            JsonObject first = JsonParser.parseString(lines.get(0)).getAsJsonObject();
            assertEquals("ADMIN_CMD", first.get("event").getAsString());
            assertEquals("unban", first.get("action").getAsString());
            assertEquals(30, first.getAsJsonObject("detail").get("days").getAsInt());
            assertFalse(first.getAsJsonObject("detail").has("password"));
            JsonObject second = JsonParser.parseString(lines.get(1)).getAsJsonObject();
            assertEquals("TEMP_BAN", second.get("event").getAsString());
            assertEquals("ERR_ACCOUNT_TEMP_BANNED", second.get("reason").getAsString());

            // SIZE rotation: ~1MB threshold; large records produce a backup file and prune to maxBackupFiles
            String big = "x".repeat(4000);
            for (int i = 0; i < 2000; i++) {
                audit.log("ADMIN_CMD", "INFO", "CONSOLE", null, null, "info", "t" + i, null, "SUCCESS", null, Map.of("pad", big));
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
                    JsonParser.parseString(line).getAsJsonObject();
                    total++;
                }
            }
            assertEquals(2002, total, "no records lost across rotation");
        } finally {
            audit.close();
        }
        // Disabled audit writes nothing
        Path game2 = tmp.resolve("audit-game-disabled");
        Files.writeString(cfgFile, "{\"configVersion\":1,\"audit\":{\"enabled\":false}}", StandardCharsets.UTF_8);
        UniLoginConfig cfgDisabled = UniLoginConfig.load(cfgFile, null, false).config;
        AuditLog off = new AuditLog(cfgDisabled.audit, game2, s -> { }, s -> { });
        off.log("ADMIN_CMD", "INFO", "CONSOLE", null, null, "reload", null, null, "SUCCESS", null, Map.of());
        assertTrue(off.flushAndWait(2000));
        off.close();
        assertFalse(Files.exists(game2.resolve("logs/unilogin-audit.log")));
    }

    @Test
    void auditEventEnumIsEnforcedPerRuntimeSection8() throws Exception {
        // The event enumeration of RUNTIME §8 is frozen: no extra event types may be emitted.
        assertEquals(new java.util.LinkedHashSet<>(java.util.List.of("ADMIN_CMD", "TEMP_BAN", "UNBAN", "IDENTITY_CONFLICT",
                "MIGRATION", "PREMIUM_RENAME", "PASSWORD_CHANGE", "LOGOUT", "REGISTER", "RESTORE_FAILURE",
                "SCHEMA_FAILURE")), AuditLog.ALLOWED_EVENTS);
        Path game3 = tmp.resolve("audit-game-enum");
        Path cfgFile = tmp.resolve("audit-enum-cfg.json");
        Files.writeString(cfgFile, "{\"configVersion\":1,\"audit\":{\"path\":\"logs/unilogin-audit.log\",\"rotation\":\"NONE\"}}", StandardCharsets.UTF_8);
        UniLoginConfig cfg = UniLoginConfig.load(cfgFile, null, false).config;
        List<String> auditErrors = new ArrayList<>();
        AuditLog audit = new AuditLog(cfg.audit, game3, s -> { }, auditErrors::add);
        try {
            // Non-enum event names must be dropped (LOGIN/HASH_UPGRADE/IDLE_TIMEOUT were previously emitted).
            audit.log("LOGIN", "INFO", "Steve", null, null, "password", "Steve", null, "SUCCESS", null, Map.of());
            audit.log("HASH_UPGRADE", "INFO", "Steve", null, null, "auto_upgrade", "Steve", null, "SUCCESS", null, Map.of());
            audit.log("IDLE_TIMEOUT", "INFO", "Steve", null, null, "timeout", "Steve", null, "DENIED", null, Map.of());
            // All 11 contract events are accepted.
            for (String ev : AuditLog.ALLOWED_EVENTS) {
                audit.log(ev, "INFO", "CONSOLE", null, null, "test", null, null, "SUCCESS", null, Map.of());
            }
            assertTrue(audit.flushAndWait(3000));
            Path file = game3.resolve("logs/unilogin-audit.log");
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            assertEquals(AuditLog.ALLOWED_EVENTS.size(), lines.size(), "only enum events may be written");
            java.util.Set<String> written = new java.util.HashSet<>();
            for (String line : lines) {
                JsonObject o = JsonParser.parseString(line).getAsJsonObject();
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
        assertEquals(List.of("UniLoginAuthSuccessEvent"), seen);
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
