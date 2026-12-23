package io.github.codfish789.unilogin;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.codfish789.unilogin.core.AuditLog;
import io.github.codfish789.unilogin.core.Config;
import io.github.codfish789.unilogin.core.ConfigLoader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * AuditLog JSONL writer tests (RUNTIME §8): fixed keys on every record, REGISTER record layout used
 * by AuthManager.auditRegisterSelf / premium auto-provision (event/action/actor/target/detail),
 * no credential material, disabled config, and SIZE rotation with bounded backups.
 */
class AuditLogTest {
    private static Config cfg() {
        Config c = ConfigLoader.defaults();
        c.auditPath = "logs/unilogin-audit.log";
        c.auditEnabled = true;
        return c;
    }

    private static List<JsonObject> readLines(Path file) throws Exception {
        try (Stream<String> s = Files.lines(file, StandardCharsets.UTF_8)) {
            return s.filter(l -> !l.isBlank()).map(l -> JsonParser.parseString(l).getAsJsonObject()).collect(Collectors.toList());
        }
    }

    private static void assertFixedKeys(JsonObject o) {
        for (String k : new String[]{"ts", "time", "event", "level", "actor", "actorUuid", "actorIp", "action",
                "target", "targetUuid", "result", "reason", "detail"}) {
            assertTrue(o.has(k), "missing fixed audit key: " + k);
        }
        assertTrue(o.get("ts").isJsonPrimitive() && o.get("ts").getAsJsonPrimitive().isNumber());
        assertTrue(o.get("time").getAsString().matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}Z"), o.get("time").getAsString());
        assertTrue(o.get("detail").isJsonObject());
    }

    @Test
    void registerSelfRecordHasRuntimeRequiredFields(@TempDir Path dir) throws Exception {
        Config c = cfg();
        AuditLog log = new AuditLog(dir, c);
        String actorUuid = UUID.randomUUID().toString();
        String targetUuid = UUID.randomUUID().toString();
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("authSource", "OFFLINE");
        detail.put("registerIp", "203.0.113.10");
        log.record("REGISTER", "INFO", "Alice", actorUuid, "203.0.113.10", "self", "Alice", targetUuid,
                "SUCCESS", null, detail);
        log.close();
        Path file = dir.resolve("logs/unilogin-audit.log");
        assertTrue(Files.exists(file));
        List<JsonObject> lines = readLines(file);
        assertEquals(1, lines.size());
        JsonObject o = lines.get(0);
        assertFixedKeys(o);
        assertEquals("REGISTER", o.get("event").getAsString());
        assertEquals("INFO", o.get("level").getAsString());
        assertEquals("Alice", o.get("actor").getAsString());
        assertEquals(actorUuid, o.get("actorUuid").getAsString());
        assertEquals("203.0.113.10", o.get("actorIp").getAsString());
        assertEquals("self", o.get("action").getAsString());
        assertEquals("Alice", o.get("target").getAsString());
        assertEquals(targetUuid, o.get("targetUuid").getAsString());
        assertEquals("SUCCESS", o.get("result").getAsString());
        assertTrue(o.get("reason").isJsonNull());
        JsonObject d = o.getAsJsonObject("detail");
        assertEquals("OFFLINE", d.get("authSource").getAsString());
        assertEquals("203.0.113.10", d.get("registerIp").getAsString());
        String raw = Files.readString(file, StandardCharsets.UTF_8).toLowerCase(java.util.Locale.ROOT);
        for (String forbidden : new String[]{"password", "hash", "salt", "nonce", "secret"}) {
            assertFalse(raw.contains(forbidden), "audit record must not contain " + forbidden);
        }
    }

    @Test
    void premiumAutoRecordUsesSystemActorAndPremiumDetail(@TempDir Path dir) throws Exception {
        Config c = cfg();
        AuditLog log = new AuditLog(dir, c);
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("authSource", "PREMIUM_VERIFIED");
        detail.put("registerIp", "198.51.100.7");
        log.record("REGISTER", "INFO", "SYSTEM", null, "198.51.100.7", "premium_auto", "Eve",
                "11111111-2222-4333-8444-555555555555", "SUCCESS", null, detail);
        log.close();
        List<JsonObject> lines = readLines(dir.resolve("logs/unilogin-audit.log"));
        assertEquals(1, lines.size());
        JsonObject o = lines.get(0);
        assertFixedKeys(o);
        assertEquals("premium_auto", o.get("action").getAsString());
        assertEquals("SYSTEM", o.get("actor").getAsString());
        assertTrue(o.get("actorUuid").isJsonNull());
        assertEquals("PREMIUM_VERIFIED", o.getAsJsonObject("detail").get("authSource").getAsString());
        // admin register variant keeps action=admin
        AuditLog log2 = new AuditLog(dir, c);
        Map<String, Object> d2 = new LinkedHashMap<>();
        d2.put("authSource", "OFFLINE");
        d2.put("registerIp", "ADMIN");
        log2.record("REGISTER", "INFO", "CONSOLE", null, null, "admin", "Bob", null, "SUCCESS", null, d2);
        log2.close();
        List<JsonObject> lines2 = readLines(dir.resolve("logs/unilogin-audit.log"));
        assertEquals("admin", lines2.get(lines2.size() - 1).get("action").getAsString());
    }

    @Test
    void adminAndTempBanRecordsCarrySafeMetadata(@TempDir Path dir) throws Exception {
        Config c = cfg();
        AuditLog log = new AuditLog(dir, c);
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("failedAttempts", 3);
        detail.put("threshold", 3);
        detail.put("configuredWindowSeconds", 600);
        detail.put("configuredBanSeconds", 900);
        detail.put("banUntil", 1790000901000L);
        log.record("TEMP_BAN", "WARN", "SYSTEM", null, null, "account", "Alex", null, "SUCCESS",
                "ERR_ACCOUNT_TEMP_BANNED", detail);
        log.record("ADMIN_CMD", "INFO", "Steve", "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee", "203.0.113.10", "unban",
                "Alex", null, "SUCCESS", null, Map.of("targetType", "ACCOUNT"));
        log.close();
        List<JsonObject> lines = readLines(dir.resolve("logs/unilogin-audit.log"));
        assertEquals(2, lines.size());
        JsonObject ban = lines.get(0);
        assertFixedKeys(ban);
        assertEquals("TEMP_BAN", ban.get("event").getAsString());
        assertEquals("account", ban.get("action").getAsString());
        assertEquals("Alex", ban.get("target").getAsString());
        assertEquals("ERR_ACCOUNT_TEMP_BANNED", ban.get("reason").getAsString());
        assertEquals(3, ban.getAsJsonObject("detail").get("threshold").getAsInt());
        JsonObject admin = lines.get(1);
        assertFixedKeys(admin);
        assertEquals("ADMIN_CMD", admin.get("event").getAsString());
        assertEquals("unban", admin.get("action").getAsString());
        assertEquals("ACCOUNT", admin.getAsJsonObject("detail").get("targetType").getAsString());
    }

    @Test
    void disabledAuditWritesNothing(@TempDir Path dir) {
        Config c = cfg();
        c.auditEnabled = false;
        AuditLog log = new AuditLog(dir, c);
        log.record("REGISTER", "INFO", "Alice", null, null, "self", "Alice", null, "SUCCESS", null, Map.of());
        log.close();
        assertFalse(Files.exists(dir.resolve("logs/unilogin-audit.log")));
    }

    @Test
    void sizeRotationCreatesTimestampedBackupAndHonoursBackupLimit(@TempDir Path dir) throws Exception {
        Config c = cfg();
        c.auditRotation = "SIZE";
        c.auditMaxFileSizeMb = 1;
        c.auditMaxBackupFiles = 2;
        AuditLog log = new AuditLog(dir, c);
        String big = "x".repeat(120_000);
        for (int i = 0; i < 24; i++) {
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("n", i);
            d.put("padding", big);
            log.record("ADMIN_CMD", "INFO", "CONSOLE", null, null, "info", "p" + i, null, "SUCCESS", null, d);
        }
        log.close();
        Path logs = dir.resolve("logs");
        long backups;
        try (Stream<Path> s = Files.list(logs)) {
            backups = s.filter(p -> p.getFileName().toString().matches("unilogin-audit-\\d{8}-\\d{6}(-\\d+)?\\.log")).count();
        }
        assertTrue(backups >= 1, "expected at least one rotated backup, found " + backups);
        assertTrue(backups <= 2, "maxBackupFiles=2 must bound retained backups, found " + backups);
        Path active = logs.resolve("unilogin-audit.log");
        assertTrue(Files.exists(active));
        assertTrue(Files.size(active) <= 1_200_000L, "active file is rotated before exceeding ~1MiB: " + Files.size(active));
        JsonObject last = readLines(active).get(0);
        assertTrue(last.has("detail") && last.getAsJsonObject("detail").has("padding"));
    }

    @Test
    void eventWhitelistMatchesRuntimeEnumAndRejectsUnknownEvents(@TempDir Path dir) throws Exception {
        // Exactly the 11 event names enumerated by RUNTIME §8.
        assertEquals(java.util.Set.of("ADMIN_CMD", "TEMP_BAN", "UNBAN", "IDENTITY_CONFLICT", "MIGRATION",
                "PREMIUM_RENAME", "PASSWORD_CHANGE", "LOGOUT", "REGISTER", "RESTORE_FAILURE", "SCHEMA_FAILURE"),
                AuditLog.ALLOWED_EVENTS);
        assertEquals(11, AuditLog.ALLOWED_EVENTS.size());
        Config c = cfg();
        AuditLog log = new AuditLog(dir, c);
        // Implementation-only names that are NOT in the contract enum must never be written.
        for (String bad : new String[]{"LOGIN_FAILED", "PURGE", "STORAGE_ERROR", "AUTH", "HASH_UPGRADE", "IDLE_TIMEOUT", "", null}) {
            log.record(bad, "WARN", "SYSTEM", null, null, "account", "Alice", null, "SUCCESS", "ERR_INVALID_PASSWORD", Map.of());
        }
        // All 11 contract events are accepted.
        for (String ev : AuditLog.ALLOWED_EVENTS) {
            log.record(ev, "INFO", "SYSTEM", null, null, "self", "Alice", null, "SUCCESS", null, Map.of());
        }
        log.close();
        List<JsonObject> lines = readLines(dir.resolve("logs/unilogin-audit.log"));
        assertEquals(11, lines.size(), "only the 11 contract events may be persisted");
        java.util.Set<String> written = new java.util.HashSet<>();
        for (JsonObject o : lines) {
            assertFixedKeys(o);
            written.add(o.get("event").getAsString());
        }
        assertEquals(AuditLog.ALLOWED_EVENTS, written);
        String raw = Files.readString(dir.resolve("logs/unilogin-audit.log"), StandardCharsets.UTF_8);
        for (String bad : new String[]{"LOGIN_FAILED", "PURGE", "STORAGE_ERROR", "HASH_UPGRADE", "IDLE_TIMEOUT"}) {
            assertFalse(raw.contains(bad), "non-contract event leaked into audit: " + bad);
        }
    }
}
