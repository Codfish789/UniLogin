package io.github.codfish789.unilogin.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.codfish789.unilogin.core.PasswordPolicy;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Loads, validates, hot-reloads and persists {@code config/unilogin/config.json}
 * (RUNTIME.md section 1).
 *
 * <p>Safety rules implemented here:</p>
 * <ul>
 *   <li>Missing file: built-in defaults are written; authentication is always on.</li>
 *   <li>Invalid value (out of range / bad enum / bad regex): that key falls back to its
 *       built-in default on startup, or to the previous effective value on reload.</li>
 *   <li>Broken JSON or an unsupported {@code configVersion}: all defaults on startup,
 *       previous effective config kept on reload; the user's file is never overwritten.</li>
 *   <li>{@code storage.*} and {@code threads.*} are restart-only: on reload the old values
 *       stay effective and only the key names that would change are reported.</li>
 *   <li>Raw configuration values (notably {@code storage.jdbc.password}) are never logged.</li>
 * </ul>
 */
public final class ConfigManager {

    private static final Logger LOG = LogManager.getLogger("UniLogin");

    public static final String CONFIG_RELATIVE_PATH = "config/unilogin/config.json";

    private final File gameDir;
    private final File configFile;
    private final Gson gson = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private final Object lock = new Object();
    private volatile UniLoginConfig current;

    public ConfigManager(File gameDir) {
        this.gameDir = gameDir;
        this.configFile = new File(gameDir, CONFIG_RELATIVE_PATH);
        this.current = new UniLoginConfig();
    }

    public File getConfigFile() {
        return configFile;
    }

    public File getGameDir() {
        return gameDir;
    }

    public UniLoginConfig get() {
        return current;
    }

    /** Result of a load/reload attempt. Lists contain key names only, never values. */
    public static final class ReloadResult {
        public final boolean ok;
        public final boolean initial;
        public final List<String> invalidKeys;
        public final List<String> restartRequired;
        public final List<String> errors;

        ReloadResult(boolean ok, boolean initial, List<String> invalidKeys, List<String> restartRequired,
                     List<String> errors) {
            this.ok = ok;
            this.initial = initial;
            this.invalidKeys = Collections.unmodifiableList(invalidKeys);
            this.restartRequired = Collections.unmodifiableList(restartRequired);
            this.errors = Collections.unmodifiableList(errors);
        }
    }

    /** Startup load: create the file from defaults if absent, otherwise read + validate. */
    public ReloadResult loadInitial() {
        synchronized (lock) {
            List<String> errors = new ArrayList<String>();
            if (!configFile.isFile()) {
                UniLoginConfig defaults = new UniLoginConfig();
                current = defaults;
                try {
                    writeDefaults(defaults);
                } catch (RuntimeException e) {
                    errors.add("cannot write default config: " + e.getClass().getSimpleName());
                    LOG.warn("UniLogin could not write the default config file; using built-in defaults only ({})",
                            e.getClass().getSimpleName());
                }
                return new ReloadResult(true, true, Collections.<String>emptyList(),
                        Collections.<String>emptyList(), errors);
            }
            return parseAndApply(true, new UniLoginConfig());
        }
    }

    /** Hot reload: read + validate against the current effective config; storage/threads stay old. */
    public ReloadResult reload() {
        synchronized (lock) {
            return parseAndApply(false, current);
        }
    }

    private ReloadResult parseAndApply(boolean initial, UniLoginConfig fallback) {
        List<String> errors = new ArrayList<String>();
        List<String> invalid = new ArrayList<String>();
        List<String> restartRequired = new ArrayList<String>();
        String text;
        try {
            text = readUtf8(configFile);
        } catch (IOException e) {
            errors.add("cannot read config file: " + e.getClass().getSimpleName());
            if (initial) {
                current = new UniLoginConfig();
            }
            LOG.error("UniLogin could not read config/unilogin/config.json; {}",
                    initial ? "using built-in defaults" : "keeping previous configuration");
            return new ReloadResult(false, initial, invalid, restartRequired, errors);
        }
        JsonElement parsed;
        try {
            parsed = new JsonParser().parse(text);
        } catch (RuntimeException e) {
            errors.add("config JSON syntax error");
            if (initial) {
                current = new UniLoginConfig();
            }
            LOG.error("UniLogin config JSON is invalid; {}",
                    initial ? "using built-in defaults" : "keeping previous configuration");
            return new ReloadResult(false, initial, invalid, restartRequired, errors);
        }
        if (parsed == null || !parsed.isJsonObject()) {
            errors.add("config root is not a JSON object");
            if (initial) {
                current = new UniLoginConfig();
            }
            LOG.error("UniLogin config root is not a JSON object; {}",
                    initial ? "using built-in defaults" : "keeping previous configuration");
            return new ReloadResult(false, initial, invalid, restartRequired, errors);
        }
        JsonObject root = parsed.getAsJsonObject();
        migrateLegacyProtocolKeys(root);
        sanitizeUiLoginTypes(root, invalid);
        JsonObject defaultTree = gson.toJsonTree(new UniLoginConfig()).getAsJsonObject();
        warnUnknownKeys(root, defaultTree, "", new HashSet<String>());

        List<String> versionErrors = new ArrayList<String>();
        int version = readConfigVersion(root, versionErrors);
        if (version != 1) {
            errors.addAll(versionErrors);
            if (initial) {
                current = new UniLoginConfig();
                LOG.error("UniLogin configVersion is not 1; using built-in defaults");
            } else {
                LOG.error("UniLogin configVersion is not 1; keeping previous configuration");
            }
            return new ReloadResult(false, initial, invalid, restartRequired, errors);
        }

        UniLoginConfig candidate;
        try {
            candidate = gson.fromJson(root, UniLoginConfig.class);
            if (candidate == null) {
                candidate = new UniLoginConfig();
            }
        } catch (RuntimeException e) {
            errors.add("config value type error: " + e.getClass().getSimpleName());
            if (initial) {
                current = new UniLoginConfig();
                LOG.error("UniLogin config contains a value of the wrong type; using built-in defaults ({})",
                        e.getClass().getSimpleName());
            } else {
                LOG.error("UniLogin config contains a value of the wrong type; keeping previous configuration ({})",
                        e.getClass().getSimpleName());
            }
            return new ReloadResult(false, initial, invalid, restartRequired, errors);
        }

        validate(candidate, fallback, invalid);

        if (initial && !invalid.isEmpty()) {
            LOG.warn("UniLogin config: {} invalid key(s) fell back to defaults: {}",
                    invalid.size(), join(invalid));
        }

        if (!initial) {
            JsonObject oldTree = gson.toJsonTree(fallback).getAsJsonObject();
            JsonObject newTree = gson.toJsonTree(candidate).getAsJsonObject();
            collectRestartChanges(oldTree, newTree, "threads", restartRequired);
            collectRestartChanges(oldTree, newTree, "storage", restartRequired);
            // restart-only groups keep the previous effective values
            candidate.threads = fallback.threads;
            candidate.storage = fallback.storage;
            if (!invalid.isEmpty()) {
                LOG.warn("UniLogin reload: {} invalid key(s) kept previous values: {}",
                        invalid.size(), join(invalid));
            }
        }

        current = candidate;
        return new ReloadResult(true, initial, invalid, restartRequired, errors);
    }

    private static void collectRestartChanges(JsonObject oldTree, JsonObject newTree, String group,
                                              List<String> out) {
        JsonElement o = oldTree.get(group);
        JsonElement n = newTree.get(group);
        if (o == null || n == null) {
            return;
        }
        diffLeaves(o, n, group, out);
    }

    private static void diffLeaves(JsonElement a, JsonElement b, String prefix, List<String> out) {
        if (a == null || b == null) {
            out.add(prefix);
            return;
        }
        if (a.isJsonObject() && b.isJsonObject()) {
            Set<String> keys = new LinkedHashSet<String>();
            for (Map.Entry<String, JsonElement> e : a.getAsJsonObject().entrySet()) {
                keys.add(e.getKey());
            }
            for (Map.Entry<String, JsonElement> e : b.getAsJsonObject().entrySet()) {
                keys.add(e.getKey());
            }
            for (String key : keys) {
                diffLeaves(a.getAsJsonObject().get(key), b.getAsJsonObject().get(key), prefix + "." + key, out);
            }
            return;
        }
        if (!a.equals(b)) {
            out.add(prefix);
        }
    }

    private static void warnUnknownKeys(JsonObject user, JsonObject defaults, String prefix, Set<String> known) {
        for (Map.Entry<String, JsonElement> e : defaults.entrySet()) {
            String key = e.getKey();
            if (key.startsWith("_")) {
                continue;
            }
            known.add(prefix + key);
            if (e.getValue().isJsonObject() && user.has(key) && user.get(key).isJsonObject()) {
                warnUnknownKeys(user.getAsJsonObject(key), e.getValue().getAsJsonObject(), prefix + key + ".", known);
            }
        }
        if (prefix.isEmpty()) {
            for (Map.Entry<String, JsonElement> e : user.entrySet()) {
                if (e.getKey().startsWith("_")) {
                    continue;
                }
                if (!known.contains(e.getKey())) {
                    LOG.warn("UniLogin config: unknown key '{}' ignored", e.getKey());
                }
            }
        } else {
            String parent = prefix.substring(0, prefix.length() - 1);
            if (parent.indexOf('.') < 0) {
                // nested unknown keys are reported relative to the top-level object
                JsonObject userDefault = null;
                // Reconstruct the default sub-object for this prefix from the known set is
                // overkill; report any user key under the parent that is not in known.
                for (Map.Entry<String, JsonElement> e : user.entrySet()) {
                    if (e.getKey().startsWith("_")) {
                        continue;
                    }
                    if (!known.contains(prefix + e.getKey())) {
                        LOG.warn("UniLogin config: unknown key '{}{}' ignored", prefix, e.getKey());
                    }
                }
            }
        }
    }

    private static int readConfigVersion(JsonObject root, List<String> errors) {
        JsonElement v = root.get("configVersion");
        if (v == null) {
            LOG.warn("UniLogin config: configVersion missing, assuming 1");
            return 1;
        }
        try {
            if (!v.isJsonPrimitive() || !v.getAsJsonPrimitive().isNumber()) {
                errors.add("configVersion is not a number");
                return -1;
            }
            double d = v.getAsDouble();
            int i = v.getAsInt();
            if (d != (double) i) {
                errors.add("configVersion is not an integer");
                return -1;
            }
            return i;
        } catch (RuntimeException e) {
            errors.add("configVersion is invalid");
            return -1;
        }
    }

    /**
     * Backward-compatible read of the pre-canonical {@code protocol.maxSubmitPayloadBytes}:
     * when {@code protocol.maxInboundMessageBytes} is absent the legacy value is moved to the
     * canonical field (same 512..4096 validation); the legacy key is removed so it is not
     * reported as an unknown key. When both exist the canonical value wins. Generated config
     * writes only the canonical key.
     */
    private static void migrateLegacyProtocolKeys(JsonObject root) {
        JsonElement protocolElem = root.get("protocol");
        if (protocolElem == null || !protocolElem.isJsonObject()) {
            return;
        }
        JsonObject protocol = protocolElem.getAsJsonObject();
        boolean hasCanonical = protocol.has("maxInboundMessageBytes");
        if (!protocol.has("maxSubmitPayloadBytes")) {
            return;
        }
        JsonElement legacy = protocol.remove("maxSubmitPayloadBytes");
        if (!hasCanonical) {
            if (legacy != null && legacy.isJsonPrimitive() && legacy.getAsJsonPrimitive().isNumber()) {
                protocol.add("maxInboundMessageBytes", legacy);
            } else {
                // Invalid legacy type: use a clearly out-of-range sentinel so normal
                // validation reports the canonical key and falls back (instead of failing the
                // whole config file on a type error).
                protocol.addProperty("maxInboundMessageBytes", 0);
            }
        }
    }

    private void writeDefaults(UniLoginConfig defaults) {
        File dir = configFile.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) {
            throw new IllegalStateException("cannot create config directory");
        }
        String json = gson.toJson(defaults);
        Writer writer = null;
        try {
            writer = new OutputStreamWriter(new FileOutputStream(configFile), StandardCharsets.UTF_8);
            writer.write(json);
            writer.write('\n');
            writer.flush();
        } catch (IOException e) {
            throw new IllegalStateException("cannot write default config", e);
        } finally {
            closeQuietly(writer);
        }
    }

    private static String readUtf8(File file) throws IOException {
        Reader reader = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8);
        try {
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[4096];
            int n;
            while ((n = reader.read(buf)) >= 0) {
                sb.append(buf, 0, n);
            }
            String s = sb.toString();
            if (s.length() > 0 && s.charAt(0) == '\uFEFF') {
                s = s.substring(1);
            }
            return s;
        } finally {
            closeQuietly(reader);
        }
    }

    private static void closeQuietly(java.io.Closeable c) {
        if (c != null) {
            try {
                c.close();
            } catch (IOException ignored) {
                // ignored
            }
        }
    }

    private static String join(List<String> keys) {
        StringBuilder sb = new StringBuilder();
        for (String k : keys) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(k);
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------
    // Validation (RUNTIME.md sections 1.3 / 2.x)
    // ------------------------------------------------------------------

    private interface IntGet {
        int get();
    }

    private interface IntSet {
        void set(int v);
    }

    private interface StrGet {
        String get();
    }

    private interface StrSet {
        void set(String v);
    }

    private static void intKey(String key, int min, int max, int fallback, IntGet get, IntSet set,
                               List<String> bad) {
        int v = get.get();
        if (v < min || v > max) {
            bad.add(key);
            set.set(fallback);
        }
    }

    private static void enumKey(String key, String[] allowed, String fallback, StrGet get, StrSet set,
                                List<String> bad) {
        String v = get.get();
        boolean ok = false;
        if (v != null) {
            for (String a : allowed) {
                if (a.equals(v)) {
                    ok = true;
                    break;
                }
            }
        }
        if (!ok) {
            bad.add(key);
            set.set(fallback);
        }
    }

    private static void pathKey(String key, String fallback, StrGet get, StrSet set, List<String> bad) {
        String v = get.get();
        if (!isSafeRelativePath(v)) {
            bad.add(key);
            set.set(fallback);
        }
    }

    private static boolean isSafeRelativePath(String p) {
        if (p == null || p.isEmpty() || p.length() > 256) {
            return false;
        }
        if (p.startsWith("/") || p.startsWith("\\") || p.indexOf(':') >= 0) {
            return false;
        }
        if (p.indexOf('\0') >= 0 || p.indexOf('\n') >= 0 || p.indexOf('\r') >= 0) {
            return false;
        }
        for (String seg : p.replace('\\', '/').split("/")) {
            if (seg.equals("..")) {
                return false;
            }
        }
        return true;
    }

    private static boolean isShortText(String s, int max) {
        if (s == null || s.length() > max) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                return false;
            }
        }
        return true;
    }

    /**
     * Per-key type tolerance for the new ui.loginMode/ui.chatLogin keys: wrong JSON types
     * are removed before Gson so only these keys fall back to their documented defaults
     * (AUTO / true / true / "" / "") and are reported in invalidKeys, instead of failing the
     * whole config file. String enum/text range checks still happen in {@link #validate}.
     */
    private static void sanitizeUiLoginTypes(JsonObject root, List<String> invalid) {
        JsonElement uiElem = root.get("ui");
        if (uiElem == null || !uiElem.isJsonObject()) {
            return;
        }
        JsonObject ui = uiElem.getAsJsonObject();
        JsonElement loginMode = ui.get("loginMode");
        if (loginMode != null && !(loginMode.isJsonPrimitive()
                && loginMode.getAsJsonPrimitive().isString())) {
            ui.remove("loginMode");
            invalid.add("ui.loginMode");
        }
        JsonElement chatElem = ui.get("chatLogin");
        if (chatElem == null) {
            return;
        }
        if (!chatElem.isJsonObject()) {
            ui.remove("chatLogin");
            invalid.add("ui.chatLogin.showTitle");
            invalid.add("ui.chatLogin.showChat");
            invalid.add("ui.chatLogin.titleText");
            invalid.add("ui.chatLogin.chatText");
            return;
        }
        JsonObject chat = chatElem.getAsJsonObject();
        JsonElement showTitle = chat.get("showTitle");
        if (showTitle != null && !(showTitle.isJsonPrimitive()
                && showTitle.getAsJsonPrimitive().isBoolean())) {
            chat.remove("showTitle");
            invalid.add("ui.chatLogin.showTitle");
        }
        JsonElement showChat = chat.get("showChat");
        if (showChat != null && !(showChat.isJsonPrimitive()
                && showChat.getAsJsonPrimitive().isBoolean())) {
            chat.remove("showChat");
            invalid.add("ui.chatLogin.showChat");
        }
        JsonElement titleText = chat.get("titleText");
        if (titleText != null && !(titleText.isJsonPrimitive()
                && titleText.getAsJsonPrimitive().isString())) {
            chat.remove("titleText");
            invalid.add("ui.chatLogin.titleText");
        }
        JsonElement chatText = chat.get("chatText");
        if (chatText != null && !(chatText.isJsonPrimitive()
                && chatText.getAsJsonPrimitive().isString())) {
            chat.remove("chatText");
            invalid.add("ui.chatLogin.chatText");
        }
    }

    private void validate(UniLoginConfig c, UniLoginConfig fb, List<String> bad) {
        // language
        String locale = normalizeLocale(c.language.defaultLocale);
        if (locale == null) {
            bad.add("language.defaultLocale");
            c.language.defaultLocale = fb.language.defaultLocale;
        } else {
            c.language.defaultLocale = locale;
        }
        pathKey("language.customLangDirectory", fb.language.customLangDirectory,
                () -> c.language.customLangDirectory, v -> c.language.customLangDirectory = v, bad);
        String ann = c.language.serverAnnouncement;
        if (ann == null || ann.length() > 256 || ann.indexOf('\n') >= 0 || ann.indexOf('\r') >= 0
                || hasControlChars(ann)) {
            bad.add("language.serverAnnouncement");
            c.language.serverAnnouncement = fb.language.serverAnnouncement;
        }

        // protocol
        intKey("protocol.challengeTtlMs", 5000, 120000, fb.protocol.challengeTtlMs,
                () -> c.protocol.challengeTtlMs, v -> c.protocol.challengeTtlMs = v, bad);
        intKey("protocol.noClientGraceTicks", 10, 200, fb.protocol.noClientGraceTicks,
                () -> c.protocol.noClientGraceTicks, v -> c.protocol.noClientGraceTicks = v, bad);
        intKey("protocol.authTimeoutSeconds", 10, 600, fb.protocol.authTimeoutSeconds,
                () -> c.protocol.authTimeoutSeconds, v -> c.protocol.authTimeoutSeconds = v, bad);
        intKey("protocol.minSubmitIntervalMs", 0, 10000, fb.protocol.minSubmitIntervalMs,
                () -> c.protocol.minSubmitIntervalMs, v -> c.protocol.minSubmitIntervalMs = v, bad);
        if (c.protocol.maxInFlightPerPlayer != 1) {
            bad.add("protocol.maxInFlightPerPlayer");
            c.protocol.maxInFlightPerPlayer = 1;
        }
        intKey("protocol.maxInboundMessageBytes", 512, 4096, fb.protocol.maxInboundMessageBytes,
                () -> c.protocol.maxInboundMessageBytes, v -> c.protocol.maxInboundMessageBytes = v, bad);
        if (c.protocol.maxUsernameBytes != 48) {
            bad.add("protocol.maxUsernameBytes");
            c.protocol.maxUsernameBytes = 48;
        }
        intKey("protocol.guiReopenCooldownMs", 0, 10000, fb.protocol.guiReopenCooldownMs,
                () -> c.protocol.guiReopenCooldownMs, v -> c.protocol.guiReopenCooldownMs = v, bad);
        intKey("protocol.chatReminderIntervalSeconds", 0, 300, fb.protocol.chatReminderIntervalSeconds,
                () -> c.protocol.chatReminderIntervalSeconds, v -> c.protocol.chatReminderIntervalSeconds = v, bad);
        // UX_STANDARD §1: invalid enum-like strings fall back to the documented default + WARN.
        String reminderDisplay = c.protocol.chatReminderDisplay == null ? ""
                : c.protocol.chatReminderDisplay.trim().toLowerCase(java.util.Locale.ROOT);
        if (!"title".equals(reminderDisplay) && !"chat".equals(reminderDisplay)) {
            LOG.warn("UniLogin config: protocol.chatReminderDisplay={} is invalid; falling back to 'title'",
                    String.valueOf(c.protocol.chatReminderDisplay));
            bad.add("protocol.chatReminderDisplay");
            reminderDisplay = "title";
        }
        c.protocol.chatReminderDisplay = reminderDisplay;
        String isolation = c.protocol.isolationMode == null ? ""
                : c.protocol.isolationMode.trim().toLowerCase(java.util.Locale.ROOT);
        if (!"lockdown".equals(isolation)) {
            if ("void".equals(isolation)) {
                // Honest, fail-visible limitation: the 1.12.2-Forge build does not implement
                // the custom void dimension; never silently pretend it is active.
                LOG.warn("UniLogin config: protocol.isolationMode=void is not supported by the 1.12.2-Forge build; "
                        + "falling back to 'lockdown'");
            } else {
                LOG.warn("UniLogin config: protocol.isolationMode={} is invalid; falling back to 'lockdown'",
                        String.valueOf(c.protocol.isolationMode));
            }
            bad.add("protocol.isolationMode");
            isolation = "lockdown";
        }
        c.protocol.isolationMode = isolation;

        // threads
        intKey("threads.authPoolSize", 0, 32, fb.threads.authPoolSize,
                () -> c.threads.authPoolSize, v -> c.threads.authPoolSize = v, bad);
        intKey("threads.authQueueCapacity", 16, 4096, fb.threads.authQueueCapacity,
                () -> c.threads.authQueueCapacity, v -> c.threads.authQueueCapacity = v, bad);
        intKey("threads.cryptoPoolSize", 0, 16, fb.threads.cryptoPoolSize,
                () -> c.threads.cryptoPoolSize, v -> c.threads.cryptoPoolSize = v, bad);
        intKey("threads.cryptoQueueCapacity", 8, 2048, fb.threads.cryptoQueueCapacity,
                () -> c.threads.cryptoQueueCapacity, v -> c.threads.cryptoQueueCapacity = v, bad);

        // security.password
        int min = c.security.password.minLength;
        int max = c.security.password.maxLength;
        if (min < 6 || min > 64 || max < 6 || max > 128 || min > max) {
            bad.add("security.password.minLength");
            bad.add("security.password.maxLength");
            c.security.password.minLength = fb.security.password.minLength;
            c.security.password.maxLength = fb.security.password.maxLength;
        }
        if (!PasswordPolicy.isValidWhitelistRegex(c.security.password.whitelistRegex)) {
            bad.add("security.password.whitelistRegex");
            c.security.password.whitelistRegex = fb.security.password.whitelistRegex;
        }
        List<String> weak = PasswordPolicy.sanitiseWeakList(c.security.password.weakPasswordBlacklist);
        if (c.security.password.weakPasswordBlacklist != null
                && weak.size() != c.security.password.weakPasswordBlacklist.size()) {
            LOG.warn("UniLogin config: security.password.weakPasswordBlacklist contains invalid entries; they were ignored");
        }
        c.security.password.weakPasswordBlacklist = new ArrayList<String>(weak);

        // security.hash
        if (!"bcrypt-sha256".equals(c.security.hash.algorithm)) {
            bad.add("security.hash.algorithm");
            c.security.hash.algorithm = fb.security.hash.algorithm;
        }
        if (!"sha256".equals(c.security.hash.prehash)) {
            bad.add("security.hash.prehash");
            c.security.hash.prehash = fb.security.hash.prehash;
        }
        intKey("security.hash.bcryptCost", 10, 14, fb.security.hash.bcryptCost,
                () -> c.security.hash.bcryptCost, v -> c.security.hash.bcryptCost = v, bad);

        // auth / lan
        intKey("auth.maxFailuresPerConnection", 1, 20, fb.auth.maxFailuresPerConnection,
                () -> c.auth.maxFailuresPerConnection, v -> c.auth.maxFailuresPerConnection = v, bad);

        // premium
        enumKey("premium.policy", new String[]{"PREMIUM_AUTO_PASS", "PREMIUM_OPTIONAL", "REQUIRE_ALL"},
                fb.premium.policy, () -> c.premium.policy, v -> c.premium.policy = v, bad);
        enumKey("premium.conflictPolicy", new String[]{"DENY_CONFLICT", "REQUIRE_MIGRATION"},
                fb.premium.conflictPolicy, () -> c.premium.conflictPolicy, v -> c.premium.conflictPolicy = v, bad);
        intKey("premium.migration.pendingTtlMinutes", 1, 1440, fb.premium.migration.pendingTtlMinutes,
                () -> c.premium.migration.pendingTtlMinutes, v -> c.premium.migration.pendingTtlMinutes = v, bad);

        // Unsupported optional protection features in this 1.12.2 build: refuse the
        // non-default value (keep the safe default/previous value) and log an explicit
        // error instead of silently ignoring it (lead ruling; see VERIFICATION).
        if (c.protection.inventoryBackup.enabled) {
            bad.add("protection.inventoryBackup.enabled");
            c.protection.inventoryBackup.enabled = fb.protection.inventoryBackup.enabled;
            LOG.error("UniLogin config: protection.inventoryBackup.enabled=true is NOT supported in this build "
                    + "(pending_restore runtime state machine is not implemented); the option was refused and stays disabled");
        }
        if (c.protection.safeSpawn.enabled) {
            bad.add("protection.safeSpawn.enabled");
            c.protection.safeSpawn.enabled = fb.protection.safeSpawn.enabled;
            LOG.error("UniLogin config: protection.safeSpawn.enabled=true is NOT supported in this build "
                    + "(pending_restore runtime state machine is not implemented); the option was refused and stays disabled");
        }
        if (c.protection.blindness.enabled) {
            bad.add("protection.blindness.enabled");
            c.protection.blindness.enabled = fb.protection.blindness.enabled;
            LOG.error("UniLogin config: protection.blindness.enabled=true is not implemented in this build; the option was refused and stays disabled");
        }

        // registration
        intKey("registration.maxAccountsPerIp", 0, 1000, fb.registration.maxAccountsPerIp,
                () -> c.registration.maxAccountsPerIp, v -> c.registration.maxAccountsPerIp = v, bad);
        c.registration.ipWhitelist = sanitiseList(c.registration.ipWhitelist);

        // bans
        intKey("bans.account.threshold", 1, 100, fb.bans.account.threshold,
                () -> c.bans.account.threshold, v -> c.bans.account.threshold = v, bad);
        intKey("bans.account.windowSeconds", 60, 86400, fb.bans.account.windowSeconds,
                () -> c.bans.account.windowSeconds, v -> c.bans.account.windowSeconds = v, bad);
        intKey("bans.account.banSeconds", 1, 604800, fb.bans.account.banSeconds,
                () -> c.bans.account.banSeconds, v -> c.bans.account.banSeconds = v, bad);
        intKey("bans.ip.threshold", 1, 1000, fb.bans.ip.threshold,
                () -> c.bans.ip.threshold, v -> c.bans.ip.threshold = v, bad);
        intKey("bans.ip.windowSeconds", 60, 86400, fb.bans.ip.windowSeconds,
                () -> c.bans.ip.windowSeconds, v -> c.bans.ip.windowSeconds = v, bad);
        intKey("bans.ip.banSeconds", 1, 604800, fb.bans.ip.banSeconds,
                () -> c.bans.ip.banSeconds, v -> c.bans.ip.banSeconds = v, bad);

        // session
        intKey("session.ipSession.ttlSeconds", 60, 86400, fb.session.ipSession.ttlSeconds,
                () -> c.session.ipSession.ttlSeconds, v -> c.session.ipSession.ttlSeconds = v, bad);

        // proxy
        enumKey("proxy.mode", new String[]{"NONE", "BUNGEE", "VELOCITY"}, fb.proxy.mode,
                () -> c.proxy.mode, v -> c.proxy.mode = v, bad);
        c.proxy.trustedProxies = sanitiseList(c.proxy.trustedProxies);
        if (c.proxy.velocitySecret == null || c.proxy.velocitySecret.length() > 256) {
            bad.add("proxy.velocitySecret");
            c.proxy.velocitySecret = fb.proxy.velocitySecret;
        }

        // ui
        enumKey("ui.defaultUiMode", new String[]{"GUI", "CHAT"}, fb.ui.defaultUiMode,
                () -> c.ui.defaultUiMode, v -> c.ui.defaultUiMode = v, bad);
        String loginMode = c.ui.loginMode == null ? ""
                : c.ui.loginMode.trim().toUpperCase(java.util.Locale.ROOT);
        if (!"AUTO".equals(loginMode) && !"GUI".equals(loginMode) && !"CHAT".equals(loginMode)) {
            LOG.warn("UniLogin config: ui.loginMode={} is invalid; falling back to 'AUTO'",
                    String.valueOf(c.ui.loginMode));
            bad.add("ui.loginMode");
            loginMode = "AUTO";
        }
        c.ui.loginMode = loginMode;
        String titleText = c.ui.chatLogin == null ? "" : c.ui.chatLogin.titleText;
        if (!isShortText(titleText, 128)) {
            LOG.warn("UniLogin config: ui.chatLogin.titleText is invalid; falling back to empty");
            bad.add("ui.chatLogin.titleText");
            titleText = "";
        }
        if (c.ui.chatLogin == null) {
            c.ui.chatLogin = new UniLoginConfig.Ui.ChatLogin();
        }
        c.ui.chatLogin.titleText = titleText;
        String chatText = c.ui.chatLogin.chatText;
        if (!isShortText(chatText, 256)) {
            LOG.warn("UniLogin config: ui.chatLogin.chatText is invalid; falling back to empty");
            bad.add("ui.chatLogin.chatText");
            chatText = "";
        }
        c.ui.chatLogin.chatText = chatText;

        // commands
        c.commands.aliases.login = aliasKey("commands.aliases.login", c.commands.aliases.login,
                fb.commands.aliases.login, bad);
        c.commands.aliases.register = aliasKey("commands.aliases.register", c.commands.aliases.register,
                fb.commands.aliases.register, bad);
        c.commands.aliases.changepassword = aliasKey("commands.aliases.changepassword",
                c.commands.aliases.changepassword, fb.commands.aliases.changepassword, bad);
        c.commands.aliases.logout = aliasKey("commands.aliases.logout", c.commands.aliases.logout,
                fb.commands.aliases.logout, bad);
        c.commands.aliases.unregister = aliasKey("commands.aliases.unregister", c.commands.aliases.unregister,
                fb.commands.aliases.unregister, bad);
        c.commands.aliases.unilogin = aliasKey("commands.aliases.unilogin", c.commands.aliases.unilogin,
                fb.commands.aliases.unilogin, bad);
        c.commands.preAuthWhitelist = sanitiseList(c.commands.preAuthWhitelist);
        intKey("commands.adminOpLevel", 0, 4, fb.commands.adminOpLevel,
                () -> c.commands.adminOpLevel, v -> c.commands.adminOpLevel = v, bad);
        intKey("commands.confirmTimeoutSeconds", 10, 600, fb.commands.confirmTimeoutSeconds,
                () -> c.commands.confirmTimeoutSeconds, v -> c.commands.confirmTimeoutSeconds = v, bad);
        intKey("commands.purge.minDays", 1, 36500, fb.commands.purge.minDays,
                () -> c.commands.purge.minDays, v -> c.commands.purge.minDays = v, bad);

        // audit
        pathKey("audit.path", fb.audit.path, () -> c.audit.path, v -> c.audit.path = v, bad);
        enumKey("audit.rotation", new String[]{"DAILY", "SIZE", "NONE"}, fb.audit.rotation,
                () -> c.audit.rotation, v -> c.audit.rotation = v, bad);
        intKey("audit.maxFileSizeMb", 1, 1024, fb.audit.maxFileSizeMb,
                () -> c.audit.maxFileSizeMb, v -> c.audit.maxFileSizeMb = v, bad);
        intKey("audit.maxBackupFiles", 0, 1000, fb.audit.maxBackupFiles,
                () -> c.audit.maxBackupFiles, v -> c.audit.maxBackupFiles = v, bad);

        // storage
        enumKey("storage.type", new String[]{"SQLITE", "MYSQL", "MARIADB", "POSTGRESQL", "H2"},
                fb.storage.type, () -> c.storage.type, v -> c.storage.type = v, bad);
        String prefix = c.storage.tablePrefix;
        if (prefix == null || !prefix.matches("^[a-z][a-z0-9_]{0,15}$")) {
            bad.add("storage.tablePrefix");
            c.storage.tablePrefix = fb.storage.tablePrefix;
        }
        pathKey("storage.sqlite.file", fb.storage.sqlite.file,
                () -> c.storage.sqlite.file, v -> c.storage.sqlite.file = v, bad);
        intKey("storage.sqlite.busyTimeoutMs", 1000, 30000, fb.storage.sqlite.busyTimeoutMs,
                () -> c.storage.sqlite.busyTimeoutMs, v -> c.storage.sqlite.busyTimeoutMs = v, bad);
        enumKey("storage.sqlite.synchronous", new String[]{"NORMAL", "FULL"}, fb.storage.sqlite.synchronous,
                () -> c.storage.sqlite.synchronous, v -> c.storage.sqlite.synchronous = v, bad);
        intKey("storage.sqlite.walAutocheckpointPages", 100, 100000,
                fb.storage.sqlite.walAutocheckpointPages,
                () -> c.storage.sqlite.walAutocheckpointPages,
                v -> c.storage.sqlite.walAutocheckpointPages = v, bad);
        pathKey("storage.h2.file", fb.storage.h2.file, () -> c.storage.h2.file, v -> c.storage.h2.file = v, bad);
        intKey("storage.pool.maximumPoolSize", 2, 32, fb.storage.pool.maximumPoolSize,
                () -> c.storage.pool.maximumPoolSize, v -> c.storage.pool.maximumPoolSize = v, bad);
        intKey("storage.pool.connectionTimeoutMs", 1000, 60000, fb.storage.pool.connectionTimeoutMs,
                () -> c.storage.pool.connectionTimeoutMs, v -> c.storage.pool.connectionTimeoutMs = v, bad);
        intKey("storage.pool.idleTimeoutMs", 0, 3600000, fb.storage.pool.idleTimeoutMs,
                () -> c.storage.pool.idleTimeoutMs, v -> c.storage.pool.idleTimeoutMs = v, bad);
        if (c.storage.pool.idleTimeoutMs != 0 && c.storage.pool.idleTimeoutMs < 10000) {
            bad.add("storage.pool.idleTimeoutMs");
            c.storage.pool.idleTimeoutMs = fb.storage.pool.idleTimeoutMs;
        }
        intKey("storage.pool.maxLifetimeMs", 30000, 86400000, fb.storage.pool.maxLifetimeMs,
                () -> c.storage.pool.maxLifetimeMs, v -> c.storage.pool.maxLifetimeMs = v, bad);
        if (c.storage.pool.maxLifetimeMs < c.storage.pool.idleTimeoutMs) {
            bad.add("storage.pool.maxLifetimeMs");
            c.storage.pool.maxLifetimeMs = fb.storage.pool.maxLifetimeMs;
        }
        intKey("storage.pool.keepaliveMs", 0, 3600000, fb.storage.pool.keepaliveMs,
                () -> c.storage.pool.keepaliveMs, v -> c.storage.pool.keepaliveMs = v, bad);
        if (c.storage.pool.keepaliveMs != 0 && c.storage.pool.keepaliveMs < 30000) {
            bad.add("storage.pool.keepaliveMs");
            c.storage.pool.keepaliveMs = fb.storage.pool.keepaliveMs;
        }
        if (c.storage.pool.minimumIdle < 0 || c.storage.pool.minimumIdle > c.storage.pool.maximumPoolSize) {
            bad.add("storage.pool.minimumIdle");
            c.storage.pool.minimumIdle = fb.storage.pool.minimumIdle;
        }
        intKey("storage.writeQueue.capacity", 64, 65536, fb.storage.writeQueue.capacity,
                () -> c.storage.writeQueue.capacity, v -> c.storage.writeQueue.capacity = v, bad);
        intKey("storage.writeQueue.offerTimeoutMs", 100, 30000, fb.storage.writeQueue.offerTimeoutMs,
                () -> c.storage.writeQueue.offerTimeoutMs, v -> c.storage.writeQueue.offerTimeoutMs = v, bad);
        intKey("storage.shutdownDrainTimeoutMs", 1000, 60000, fb.storage.shutdownDrainTimeoutMs,
                () -> c.storage.shutdownDrainTimeoutMs, v -> c.storage.shutdownDrainTimeoutMs = v, bad);
        intKey("storage.maintenanceIntervalHours", 1, 168, fb.storage.maintenanceIntervalHours,
                () -> c.storage.maintenanceIntervalHours, v -> c.storage.maintenanceIntervalHours = v, bad);
        intKey("storage.reconnect.initialDelayMs", 100, 60000, fb.storage.reconnect.initialDelayMs,
                () -> c.storage.reconnect.initialDelayMs, v -> c.storage.reconnect.initialDelayMs = v, bad);
        intKey("storage.reconnect.maxDelayMs", 100, 3600000, fb.storage.reconnect.maxDelayMs,
                () -> c.storage.reconnect.maxDelayMs, v -> c.storage.reconnect.maxDelayMs = v, bad);
        if (c.storage.reconnect.maxDelayMs < c.storage.reconnect.initialDelayMs) {
            bad.add("storage.reconnect.maxDelayMs");
            c.storage.reconnect.maxDelayMs = fb.storage.reconnect.maxDelayMs;
        }
    }

    private static String aliasKey(String key, String value, String fallback, List<String> bad) {
        if (value == null || value.length() > 32 || hasControlChars(value)) {
            bad.add(key);
            return fallback;
        }
        return value;
    }

    private static List<String> sanitiseList(List<String> in) {
        List<String> out = new ArrayList<String>();
        if (in != null) {
            for (String s : in) {
                if (s != null && !s.isEmpty() && s.length() <= 256 && !hasControlChars(s) && out.size() < 1024) {
                    out.add(s);
                }
            }
        }
        return out;
    }

    private static boolean hasControlChars(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                return true;
            }
        }
        return false;
    }

    private static String normalizeLocale(String raw) {
        if (raw == null) {
            return null;
        }
        String n = raw.toLowerCase(java.util.Locale.ROOT).replace('-', '_');
        if (n.isEmpty() || n.length() > 32 || !n.matches("^[a-z0-9_]+$")) {
            return null;
        }
        return n;
    }

    static {
        // keep Arrays referenced for clarity of allowed enum lists
        Arrays.asList();
    }
}
