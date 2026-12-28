package io.github.codfish789.unilogin.core.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import io.github.codfish789.unilogin.api.AuthState;
import io.github.codfish789.unilogin.core.audit.AuditLog;
import io.github.codfish789.unilogin.core.config.Config;
import io.github.codfish789.unilogin.core.config.ConfigLoader;
import io.github.codfish789.unilogin.core.i18n.I18n;
import io.github.codfish789.unilogin.core.protocol.Messages;
import io.github.codfish789.unilogin.core.protocol.Protocol;
import io.github.codfish789.unilogin.core.protocol.ProtocolCodec;
import io.github.codfish789.unilogin.core.storage.Storage;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** LOGIN_MODE_SPEC §2/§3 behaviour on the real AuthManager state machine + fake bridge. */
class LoginModeFlowTest {
    @TempDir
    Path tmp;

    private Storage storage;
    private AuthManager manager;
    private AuditLog audit;
    private AuthFlowTest.FakeBridge bridge;
    private Config cfg;
    private int dbSeq;
    private final String name = "ModeTester";
    private final UUID uuid = UUID.fromString(AuthManager.offlineUuid("ModeTester"));
    private final String password = "E2ePass!2345";

    @AfterEach
    void tearDown() {
        stop();
    }

    private void stop() {
        if (manager != null) {
            manager.kickAllUnauthenticatedForShutdown();
            manager.shutdown();
            manager.closeAudit();
            manager = null;
        }
        if (storage != null) {
            storage.close();
            storage = null;
        }
        audit = null;
        bridge = null;
    }

    private Config config(String loginMode, boolean showTitle, boolean showChat, String titleText, String chatText,
                          String announcement, int interval, String display, boolean allowRegistration) {
        Config d = Config.defaults();
        Config.Language lang = new Config.Language(d.language.defaultLocale, d.language.useClientLocale,
                d.language.customLangDirectory, announcement);
        Config.ProtocolCfg pc = new Config.ProtocolCfg(d.protocol.challengeTtlMs, d.protocol.noClientGraceTicks,
                d.protocol.authTimeoutSeconds, d.protocol.minSubmitIntervalMs, d.protocol.maxInFlightPerPlayer,
                d.protocol.maxInboundMessageBytes, d.protocol.maxUsernameBytes, 0, interval, display,
                d.protocol.isolationMode);
        Config.Registration reg = new Config.Registration(allowRegistration, d.registration.autoLoginOnRegister,
                d.registration.maxAccountsPerIp, d.registration.ipWhitelist);
        Config.Ui ui = new Config.Ui("GUI", loginMode, new Config.ChatLogin(showTitle, showChat, titleText, chatText));
        Config.Storage st = new Config.Storage("SQLITE", "unilogin_",
                new Config.Sqlite(tmp.resolve("flow" + (dbSeq++) + ".db").toString(), 5000, "NORMAL", 1000),
                d.storage.h2, d.storage.jdbc, d.storage.pool, d.storage.writeQueue, 10000, 24, d.storage.reconnect);
        Config.Commands cmds = new Config.Commands(d.commands.aliases, new Config.Toggle(true), d.commands.changepassword,
                d.commands.logout, d.commands.adminOpLevel, d.commands.preAuthWhitelist, d.commands.confirmTimeoutSeconds,
                d.commands.purge);
        return new Config(lang, pc, d.threads, d.logging, d.security, d.auth, d.lan, d.premium, reg, d.bans,
                d.session, d.proxy, d.protection, ui, cmds, d.audit, st);
    }

    private Config withUi(Config base, String loginMode, boolean showTitle, boolean showChat, String titleText,
                          String chatText, int interval, String display) {
        Config.Language lang = new Config.Language(base.language.defaultLocale, base.language.useClientLocale,
                base.language.customLangDirectory, base.language.serverAnnouncement);
        Config.ProtocolCfg pc = new Config.ProtocolCfg(base.protocol.challengeTtlMs, base.protocol.noClientGraceTicks,
                base.protocol.authTimeoutSeconds, base.protocol.minSubmitIntervalMs, base.protocol.maxInFlightPerPlayer,
                base.protocol.maxInboundMessageBytes, base.protocol.maxUsernameBytes, 0, interval, display,
                base.protocol.isolationMode);
        Config.Ui ui = new Config.Ui(base.ui.defaultUiMode, loginMode,
                new Config.ChatLogin(showTitle, showChat, titleText, chatText));
        return new Config(lang, pc, base.threads, base.logging, base.security, base.auth, base.lan, base.premium,
                base.registration, base.bans, base.session, base.proxy, base.protection, ui, base.commands,
                base.audit, base.storage);
    }

    private void start(Config c) {
        stop();
        cfg = c;
        I18n i18n = new I18n("en_us", tmp, null);
        storage = new Storage(cfg, tmp);
        storage.open();
        audit = new AuditLog(tmp, true, "logs/unilogin-audit.log", "NONE", 20, 30);
        bridge = new AuthFlowTest.FakeBridge(uuid, name);
        manager = new AuthManager(cfg, tmp.resolve("config.json"), tmp, i18n, audit, storage, bridge);
    }

    private void pumpUntil(BooleanSupplier condition, long timeoutMs) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            Runnable r;
            while ((r = bridge.main.poll()) != null) {
                r.run();
            }
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(10);
        }
        throw new AssertionError("timed out waiting for condition");
    }

    private void pumpFor(long ms) throws Exception {
        long deadline = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < deadline) {
            Runnable r;
            while ((r = bridge.main.poll()) != null) {
                r.run();
            }
            Thread.sleep(10);
        }
    }

    private AuthFlowTest.Sent last(int type, int from) {
        for (int i = bridge.sent.size() - 1; i >= from; i--) {
            if (bridge.sent.get(i).type == type) {
                return bridge.sent.get(i);
            }
        }
        return null;
    }

    private List<AuthFlowTest.Sent> frames(int type, int from) {
        List<AuthFlowTest.Sent> out = new ArrayList<>();
        for (int i = from; i < bridge.sent.size(); i++) {
            if (bridge.sent.get(i).type == type) {
                out.add(bridge.sent.get(i));
            }
        }
        return out;
    }

    private Messages.Challenge join() throws Exception {
        int from = bridge.sent.size();
        manager.onPlayerJoin(uuid, name, uuid, false, false);
        pumpUntil(() -> last(Protocol.S2C_AUTH_CHALLENGE, from) != null, 8000);
        return ProtocolCodec.parseChallenge(last(Protocol.S2C_AUTH_CHALLENGE, from).frame);
    }

    private Messages.ModeState sendHello(int from, int pref) throws Exception {
        manager.handleClientFrame(uuid, Protocol.C2S_CLIENT_HELLO,
                ProtocolCodec.clientHello("en_us", pref, "1.0.0"));
        pumpUntil(() -> last(Protocol.S2C_MODE_STATE, from) != null, 4000);
        return ProtocolCodec.parseModeState(last(Protocol.S2C_MODE_STATE, from).frame);
    }

    private static String plain(String legacy) {
        return I18n.stripFormatting(legacy);
    }

    private boolean chatContains(String needle) {
        for (String c : bridge.chats) {
            if (plain(c).contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private int countChats(String needle) {
        int n = 0;
        for (String c : bridge.chats) {
            if (plain(c).contains(needle)) {
                n++;
            }
        }
        return n;
    }

    private static Object field(Object target, String name) {
        try {
            java.lang.reflect.Field f = target.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return f.get(target);
        } catch (NoSuchFieldException e) {
            return null;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @SuppressWarnings("unchecked")
    private List<String> titles() {
        Object v = field(bridge, "reminderTitles");
        return v == null ? new ArrayList<String>() : (List<String>) v;
    }

    @SuppressWarnings("unchecked")
    private List<String> actionbars() {
        Object v = field(bridge, "actionbars");
        if (v == null) {
            v = field(bridge, "reminderActionbars");
        }
        return v == null ? new ArrayList<String>() : (List<String>) v;
    }

    private int clearCount() {
        Object list = field(bridge, "clearedReminders");
        if (list != null) {
            return ((List<?>) list).size();
        }
        Object clears = field(bridge, "reminderClears");
        if (clears != null) {
            return ((java.util.concurrent.atomic.AtomicInteger) clears).get();
        }
        Object titleClears = field(bridge, "titleClears");
        if (titleClears != null) {
            return ((java.util.concurrent.atomic.AtomicInteger) titleClears).get();
        }
        Object plain = field(bridge, "clears");
        return plain == null ? 0 : ((Integer) plain);
    }

    /** Title part before the separator used by branches whose FakeBridge combines title+subtitle. */
    private String lastTitleText() {
        List<String> t = titles();
        if (t.isEmpty()) {
            return "";
        }
        String v = t.get(t.size() - 1);
        int bar = v.indexOf('|');
        return bar >= 0 ? v.substring(0, bar) : v;
    }

    @SuppressWarnings("unchecked")
    private String lastTitleSubtitle() {
        List<String> t = titles();
        if (!t.isEmpty()) {
            String v = t.get(t.size() - 1);
            int bar = v.indexOf('|');
            if (bar >= 0) {
                return v.substring(bar + 1);
            }
        }
        Object subs = field(bridge, "reminderSubtitles");
        if (subs instanceof List && !((List<?>) subs).isEmpty()) {
            List<String> list = (List<String>) subs;
            return list.get(list.size() - 1);
        }
        return "";
    }

    private void writeUiConfig(Config c) throws Exception {
        Files.write(tmp.resolve("config.json"), ConfigLoader.toJson(c).toString().getBytes(StandardCharsets.UTF_8));
    }

    private void reload() {
        manager.handleAdminCommand(new AuthManager.Actor(null, "CONSOLE", null, true, 4), "reload");
    }

    private int sessionMode() throws Exception {
        java.lang.reflect.Field sessionsField = AuthManager.class.getDeclaredField("sessions");
        sessionsField.setAccessible(true);
        Object sessions = sessionsField.get(manager);
        Object session = ((java.util.Map<?, ?>) sessions).get(uuid);
        java.lang.reflect.Field modeField = session.getClass().getDeclaredField("mode");
        modeField.setAccessible(true);
        return modeField.getInt(session);
    }

    @Test
    void forcedGuiIgnoresPreferenceRejectsChatSwitchAndKeepsReauthGui() throws Exception {
        start(config("GUI", true, true, "", "", "&eGuiNews {player}", 10, "title", true));
        Messages.Challenge ch = join();
        assertEquals(Protocol.UI_MODE_GUI, ch.defaultUiMode, "forced GUI Challenge default mode");

        int h = bridge.sent.size();
        Messages.ModeState ms = sendHello(h, Protocol.UI_MODE_CHAT);
        assertEquals(Protocol.UI_MODE_GUI, ms.mode, "pref CHAT ignored by forced GUI");
        assertEquals(1, ms.guiOpen);
        assertEquals(Protocol.REASON_SERVER_DEFAULT, ms.reason);
        Messages.OpenGui og = ProtocolCodec.parseOpenGui(last(Protocol.S2C_OPEN_GUI, h).frame);
        assertEquals(Protocol.FORM_REGISTER, og.form, "fresh username opens the Register form");
        assertEquals(Protocol.GUI_REASON_INITIAL, og.reason);
        assertEquals(0, countChats("GuiNews ModeTester"),
                "forced GUI never sends the forced-CHAT announcement: " + bridge.chats);

        int dup = bridge.sent.size();
        manager.handleClientFrame(uuid, Protocol.C2S_CLIENT_HELLO,
                ProtocolCodec.clientHello("en_us", Protocol.UI_MODE_CHAT, "1.0.0"));
        pumpUntil(() -> last(Protocol.S2C_MODE_STATE, dup) != null, 3000);
        Messages.ModeState dupMs = ProtocolCodec.parseModeState(last(Protocol.S2C_MODE_STATE, dup).frame);
        assertEquals(Protocol.UI_MODE_GUI, dupMs.mode, "duplicate hello still forced GUI");
        assertEquals(Protocol.REASON_SERVER_DEFAULT, dupMs.reason, "duplicate hello forced reason");
        assertTrue(frames(Protocol.S2C_OPEN_GUI, dup).isEmpty(), "duplicate hello does not re-open GUI");

        int cmd = bridge.sent.size();
        bridge.chats.clear();
        manager.handleSelfCommand(uuid, "login", "gui");
        pumpUntil(() -> last(Protocol.S2C_OPEN_GUI, cmd) != null, 3000);
        Messages.ModeState cmdMs = ProtocolCodec.parseModeState(last(Protocol.S2C_MODE_STATE, cmd).frame);
        Messages.OpenGui cmdOg = ProtocolCodec.parseOpenGui(last(Protocol.S2C_OPEN_GUI, cmd).frame);
        assertEquals(Protocol.UI_MODE_GUI, cmdMs.mode);
        assertEquals(Protocol.REASON_SERVER_DEFAULT, cmdMs.reason);
        assertEquals(Protocol.GUI_REASON_COMMAND, cmdOg.reason);
        assertFalse(chatContains("disabled") || chatContains("wait"), "forced GUI /login gui is allowed: " + bridge.chats);

        int sw = bridge.sent.size();
        bridge.chats.clear();
        manager.handleClientFrame(uuid, Protocol.C2S_MODE_SWITCH, ProtocolCodec.modeSwitch(Protocol.UI_MODE_CHAT));
        pumpUntil(() -> last(Protocol.S2C_OPEN_GUI, sw) != null, 3000);
        Messages.ModeState swMs = ProtocolCodec.parseModeState(last(Protocol.S2C_MODE_STATE, sw).frame);
        Messages.OpenGui swOg = ProtocolCodec.parseOpenGui(last(Protocol.S2C_OPEN_GUI, sw).frame);
        assertEquals(Protocol.UI_MODE_GUI, swMs.mode, "forced GUI rejects CHAT switch");
        assertEquals(1, swMs.guiOpen);
        assertEquals(Protocol.REASON_SERVER_DEFAULT, swMs.reason);
        assertEquals(Protocol.GUI_REASON_CLIENT_REQUEST, swOg.reason);
        assertTrue(frames(Protocol.S2C_MODE_STATE, sw).size() == 1
                && ProtocolCodec.parseModeState(frames(Protocol.S2C_MODE_STATE, sw).get(0).frame).mode == Protocol.UI_MODE_GUI,
                "no CHAT ModeState in forced GUI rejection");
        assertFalse(chatContains("wait"), "rejection must not use the cooldown wait line: " + bridge.chats);

        // Reauth still lands in GUI after /logout.
        manager.handleSelfCommand(uuid, "register", password + " " + password);
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.AUTHENTICATED, 15000);
        int lo = bridge.sent.size();
        bridge.chats.clear();
        manager.handleSelfCommand(uuid, "logout", "");
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.UNAUTHENTICATED
                && last(Protocol.S2C_AUTH_CHALLENGE, lo) != null
                && last(Protocol.S2C_MODE_STATE, lo) != null
                && last(Protocol.S2C_OPEN_GUI, lo) != null, 12000);
        Messages.ModeState reMs = ProtocolCodec.parseModeState(last(Protocol.S2C_MODE_STATE, lo).frame);
        Messages.OpenGui reOg = ProtocolCodec.parseOpenGui(last(Protocol.S2C_OPEN_GUI, lo).frame);
        assertEquals(Protocol.UI_MODE_GUI, reMs.mode);
        assertEquals(Protocol.REASON_REAUTH, reMs.reason);
        assertEquals(Protocol.GUI_REASON_REAUTH, reOg.reason);
        assertEquals(Protocol.UI_MODE_GUI,
                ProtocolCodec.parseChallenge(last(Protocol.S2C_AUTH_CHALLENGE, lo).frame).defaultUiMode);
        // GUI-mode logout intentionally has no chat feedback line (existing behavior).
    }

    @Test
    void forcedChatHelloSwitchCommandsAndLogoutStayInChat() throws Exception {
        start(config("CHAT", true, true, "", "", "&eWelcome {player}{prefix}", 0, "chat", true));
        Messages.Challenge ch = join();
        assertEquals(Protocol.UI_MODE_CHAT, ch.defaultUiMode, "forced CHAT Challenge default mode");

        int h = bridge.sent.size();
        Messages.ModeState ms = sendHello(h, Protocol.UI_MODE_GUI);
        assertEquals(Protocol.UI_MODE_CHAT, ms.mode, "pref GUI ignored by forced CHAT");
        assertEquals(0, ms.guiOpen);
        assertEquals(Protocol.REASON_SERVER_DEFAULT, ms.reason);
        assertTrue(frames(Protocol.S2C_OPEN_GUI, h).isEmpty(), "forced CHAT hello never sends OpenGui");
        assertEquals("[UniLogin] Welcome ModeTester", plain(bridge.chats.get(0)),
                "serverAnnouncement is sent as the first chat line, before the guide");
        assertTrue(plain(bridge.chats.get(1)).contains("Not registered"),
                "first forced-CHAT guide follows the announcement: " + bridge.chats);
        assertEquals(1, countChats("Welcome ModeTester"), "announcement sent once on hello");
        assertTrue(chatContains("Not registered"), "forced CHAT hello sends chat guide: " + bridge.chats);
        assertFalse(chatContains("Window login"), "forced CHAT built-in guide has no GUI button: " + bridge.chats);
        assertFalse(titles().isEmpty(), "title appears even with interval=0 and display=chat");
        assertTrue(titles().get(titles().size() - 1).startsWith("Register"),
                "default built-in Register title: " + titles());
        assertFalse(actionbars().isEmpty(), "built-in actionbar accompanies forced CHAT title");

        int swChat = bridge.sent.size();
        int chatsBefore = bridge.chats.size();
        manager.handleClientFrame(uuid, Protocol.C2S_MODE_SWITCH, ProtocolCodec.modeSwitch(Protocol.UI_MODE_CHAT));
        pumpUntil(() -> last(Protocol.S2C_MODE_STATE, swChat) != null, 3000);
        Messages.ModeState swChatMs = ProtocolCodec.parseModeState(last(Protocol.S2C_MODE_STATE, swChat).frame);
        assertEquals(Protocol.UI_MODE_CHAT, swChatMs.mode);
        assertEquals(0, swChatMs.guiOpen);
        assertEquals(Protocol.REASON_SERVER_DEFAULT, swChatMs.reason);
        assertTrue(frames(Protocol.S2C_OPEN_GUI, swChat).isEmpty());
        assertTrue(bridge.chats.size() > chatsBefore, "forced CHAT ModeSwitch(CHAT) may re-send the guide");
        assertEquals(1, countChats("Welcome ModeTester"),
                "ModeSwitch(CHAT) guide re-entry must not repeat the announcement: " + bridge.chats);

        int swGui = bridge.sent.size();
        manager.handleClientFrame(uuid, Protocol.C2S_MODE_SWITCH, ProtocolCodec.modeSwitch(Protocol.UI_MODE_GUI));
        pumpUntil(() -> last(Protocol.S2C_MODE_STATE, swGui) != null, 3000);
        Messages.ModeState swGuiMs = ProtocolCodec.parseModeState(last(Protocol.S2C_MODE_STATE, swGui).frame);
        assertEquals(Protocol.UI_MODE_CHAT, swGuiMs.mode, "forced CHAT rejects GUI switch");
        assertEquals(0, swGuiMs.guiOpen);
        assertEquals(Protocol.REASON_SERVER_DEFAULT, swGuiMs.reason);
        assertTrue(frames(Protocol.S2C_OPEN_GUI, swGui).isEmpty(), "rejected GUI switch sends no OpenGui");
        assertTrue(chatContains("Not registered"), "showChat=true rejection may send the chat guide: " + bridge.chats);
        assertEquals(1, countChats("Welcome ModeTester"),
                "ModeSwitch(GUI) rejection must not repeat the announcement: " + bridge.chats);

        for (String root : new String[]{"login", "l"}) {
            int from = bridge.sent.size();
            bridge.chats.clear();
            manager.handleSelfCommand(uuid, root, "gui");
            assertTrue(chatContains("Window login is disabled"), root + " gui disabled feedback: " + bridge.chats);
            assertTrue(frames(Protocol.S2C_OPEN_GUI, from).isEmpty(), root + " gui sends no OpenGui");
            assertTrue(frames(Protocol.S2C_MODE_STATE, from).isEmpty(), root + " gui sends no ModeState");
        }
        int admin = bridge.sent.size();
        bridge.chats.clear();
        manager.handleAdminCommand(new AuthManager.Actor(uuid, name, "203.0.113.50", false, 4), "gui");
        assertTrue(chatContains("Window login is disabled"), "/unilogin gui disabled feedback: " + bridge.chats);
        assertTrue(frames(Protocol.S2C_OPEN_GUI, admin).isEmpty());
        assertTrue(frames(Protocol.S2C_MODE_STATE, admin).isEmpty());

        // Register (chat command still works) then /logout: no OpenGui, one logout line, no extra guide, title re-hooked.
        manager.handleSelfCommand(uuid, "register", password + " " + password);
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.AUTHENTICATED, 15000);
        int lo = bridge.sent.size();
        bridge.chats.clear();
        titles().clear();
        manager.handleSelfCommand(uuid, "logout", "");
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.UNAUTHENTICATED
                && last(Protocol.S2C_AUTH_CHALLENGE, lo) != null
                && !titles().isEmpty(), 12000);
        assertTrue(frames(Protocol.S2C_OPEN_GUI, lo).isEmpty(), "forced CHAT logout never opens GUI");
        assertTrue(chatContains("Logged out"), "logout line kept: " + bridge.chats);
        assertFalse(chatContains("Welcome ModeTester"), "logout relock must not repeat the announcement: " + bridge.chats);
        assertFalse(chatContains("Please log in") || chatContains("Not registered"),
                "logout must not add an extra initial guide: " + bridge.chats);
        assertTrue(titles().get(titles().size() - 1).startsWith("Login"),
                "logout re-hooks the Login title: " + titles());
        assertEquals(Protocol.UI_MODE_CHAT,
                ProtocolCodec.parseChallenge(last(Protocol.S2C_AUTH_CHALLENGE, lo).frame).defaultUiMode);

        // /unregister relock: guide follows showChat and title follows showTitle.
        manager.handleSelfCommand(uuid, "login", password);
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.AUTHENTICATED, 15000);
        int un = bridge.sent.size();
        bridge.chats.clear();
        titles().clear();
        manager.handleSelfCommand(uuid, "unregister", password);
        pumpUntil(() -> manager.getAuthState(uuid) == AuthState.UNAUTHENTICATED
                && last(Protocol.S2C_AUTH_CHALLENGE, un) != null
                && chatContains("Not registered"), 12000);
        assertTrue(chatContains("Not registered"), "unregister relock sends the register guide: " + bridge.chats);
        assertFalse(chatContains("Welcome ModeTester"),
                "unregister relock must not repeat the announcement: " + bridge.chats);
        assertTrue(titles().get(titles().size() - 1).startsWith("Register"),
                "unregister relock title uses Register form: " + titles());
        assertTrue(frames(Protocol.S2C_OPEN_GUI, un).isEmpty());
    }

    @Test
    void forcedChatShowChatFalseSuppressesGuideAnnouncementAndReminders() throws Exception {
        start(config("CHAT", true, false, "", "", "&eWelcome {player}", 10, "title", true));
        Messages.Challenge ch = join();
        assertEquals("", ch.welcome, "showChat=false suppresses serverAnnouncement in Challenge welcome");
        int h = bridge.sent.size();
        Messages.ModeState ms = sendHello(h, Protocol.UI_MODE_GUI);
        assertEquals(Protocol.UI_MODE_CHAT, ms.mode);
        assertTrue(frames(Protocol.S2C_OPEN_GUI, h).isEmpty());
        assertTrue(bridge.chats.isEmpty(), "showChat=false emits no guide: " + bridge.chats);
        assertEquals(0, countChats("Welcome ModeTester"), "showChat=false emits no announcement either");
        assertFalse(titles().isEmpty(), "title remains when showTitle=true");

        pumpFor(1100);
        manager.tick();
        assertTrue(bridge.chats.isEmpty(), "showChat=false emits no reminders either: " + bridge.chats);
        assertEquals(0, countChats("Welcome ModeTester"), "showChat=false reminders never add the announcement");

        bridge.chats.clear();
        int cmd = bridge.sent.size();
        manager.handleSelfCommand(uuid, "login", "gui");
        assertTrue(chatContains("Window login is disabled"),
                "command feedback still replies when showChat=false: " + bridge.chats);
        assertEquals(0, countChats("Welcome ModeTester"),
                "command feedback is not replaced by the announcement: " + bridge.chats);
        assertTrue(frames(Protocol.S2C_OPEN_GUI, cmd).isEmpty());
    }

    @Test
    void forcedChatShowTitleFalseAndCustomTextsRespectSwitches() throws Exception {
        start(config("CHAT", false, true, "&6Custom {player}", "&aIgnored {player}", "", 10, "title", true));
        join();
        int h = bridge.sent.size();
        Messages.ModeState ms = sendHello(h, Protocol.UI_MODE_GUI);
        assertEquals(Protocol.UI_MODE_CHAT, ms.mode);
        assertTrue(chatContains("Please log in") || chatContains("custom guide") || !bridge.chats.isEmpty(),
                "showChat=true guide should be present: " + bridge.chats);
        assertTrue(titles().isEmpty(), "showTitle=false must not start a title: " + titles());
        assertTrue(actionbars().isEmpty(), "showTitle=false must not send an actionbar: " + actionbars());
        pumpFor(200);
        manager.tick();
        assertTrue(titles().isEmpty(), "tick must not start a title when showTitle=false");

        // Both channels on, custom texts, interval=0, chatReminderDisplay=chat (title must still show).
        start(config("CHAT", true, true, "&6{player} &eReady {unknown}",
                "&b{player} &7{seconds}s {attempts} {min}-{max} {unknown}", "&eWelcome {player}", 0, "chat", true));
        Messages.Challenge ch = join();
        assertEquals("Welcome ModeTester", ch.welcome, "showChat=true keeps Challenge welcome projection");
        int hi = bridge.sent.size();
        bridge.chats.clear();
        titles().clear();
        Messages.ModeState m2 = sendHello(hi, Protocol.UI_MODE_GUI);
        assertEquals(Protocol.UI_MODE_CHAT, m2.mode);
        assertTrue(frames(Protocol.S2C_OPEN_GUI, hi).isEmpty());
        assertEquals(2, bridge.chats.size(), "announcement + one initial custom chat guide: " + bridge.chats);
        assertEquals("[UniLogin] Welcome ModeTester", plain(bridge.chats.get(0)),
                "serverAnnouncement precedes the custom chatText guide");
        String line = bridge.chats.get(1);
        String plainLine = plain(line);
        assertTrue(plainLine.startsWith("[UniLogin]"), "custom chat gets the standard prefix: " + plainLine);
        assertTrue(plainLine.contains("ModeTester") && plainLine.contains("s ") && plainLine.contains("6-64")
                && plainLine.contains("{unknown}"), "custom placeholders resolved only for known keys: " + plainLine);
        assertFalse(plainLine.contains("{player}") || plainLine.contains("{seconds}")
                || plainLine.contains("{attempts}") || plainLine.contains("{min}") || plainLine.contains("{max}"),
                "known placeholders must be resolved: " + plainLine);
        assertTrue(line.contains("&bModeTester"), "colour codes preserved: " + line);
        assertFalse(plainLine.contains("Window login"), "custom chatText has no automatic GUI button");
        String titleGroup = lastTitleText();
        assertEquals("&6ModeTester &eReady {unknown}", titleGroup,
                "custom title replaces the main title without brackets");
        assertTrue(lastTitleSubtitle().contains("/register"), "subtitle stays built-in: " + lastTitleSubtitle());
        assertFalse(actionbars().isEmpty(), "built-in actionbar still sent");
        assertTrue(plain(actionbars().get(actionbars().size() - 1)).contains("Time left:")
                && plain(actionbars().get(actionbars().size() - 1)).contains("Attempts left: 3"),
                "actionbar stays built-in: " + actionbars());

        int guides = bridge.chats.size();
        int titles = titles().size();
        pumpFor(1150);
        manager.tick();
        assertEquals(guides, bridge.chats.size(), "interval=0 sends no periodic reminder");
        assertEquals(titles, titles().size(), "per-second actionbar refresh does not reset the title");
        assertTrue(actionbars().size() >= 2, "actionbar refreshes even with interval=0/showChat=true");

        // interval>0 adds periodic custom reminders while the title remains live.
        start(config("CHAT", true, true, "", "&aRemind {player} {seconds}", "&ePing {player}{prefix}", 1, "chat", true));
        join();
        bridge.chats.clear();
        titles().clear();
        int hi2 = bridge.sent.size();
        sendHello(hi2, Protocol.UI_MODE_CHAT);
        int before = bridge.chats.size();
        pumpFor(1150);
        manager.tick();
        assertTrue(bridge.chats.size() > before, "interval=1 sends a periodic reminder: " + bridge.chats);
        assertTrue(plain(bridge.chats.get(bridge.chats.size() - 1)).contains("Remind ModeTester"),
                "periodic reminder uses custom chatText: " + bridge.chats);
        assertEquals(1, countChats("Ping ModeTester"),
                "periodic reminder must not repeat serverAnnouncement: " + bridge.chats);
        assertFalse(titles().isEmpty(), "title stays live across reminders");
    }

    @Test
    void forcedChatNoHelloGraceAndProtocolMismatchLegacy() throws Exception {
        start(config("CHAT", true, true, "&6Grace {player}", "&aGrace {player} {seconds}",
                "&eGraceNews {player}{prefix}", 10, "title", true));
        join();
        pumpUntil(() -> {
            manager.tick();
            return !bridge.chats.isEmpty() && !titles().isEmpty();
        }, 8000);
        assertTrue(bridge.chats.size() >= 2, "grace sends announcement then guide: " + bridge.chats);
        assertEquals("[UniLogin] GraceNews ModeTester", plain(bridge.chats.get(0)),
                "no-hello grace sends serverAnnouncement before the first guide");
        assertTrue(chatContains("Grace ModeTester"), "no-hello grace uses forced chatText: " + bridge.chats);
        String t = lastTitleText();
        assertEquals("&6Grace ModeTester", t, "no-hello grace uses forced titleText");
        assertTrue(frames(Protocol.S2C_OPEN_GUI, 0).isEmpty(), "grace fallback never opens GUI");

        // Protocol mismatch stays legacy: ignores forced CHAT switches/custom texts.
        start(config("CHAT", true, true, "&6Custom {player}", "&aCustom {player}", "&eAnnounce {player}",
                10, "title", true));
        join();
        byte[] bad = ProtocolCodec.clientHello("en_us", Protocol.UI_MODE_GUI, "1.0.0").clone();
        bad[4] = 0;
        bad[5] = 2;
        bridge.chats.clear();
        titles().clear();
        int from = bridge.sent.size();
        manager.handleClientFrame(uuid, Protocol.C2S_CLIENT_HELLO, bad);
        pumpUntil(() -> chatContains("not compatible") || chatContains("protocol"), 4000);
        assertEquals(0, countChats("Announce ModeTester"),
                "incompatible mismatch must not send the forced-CHAT announcement: " + bridge.chats);
        assertFalse(chatContains("Custom ModeTester"), "legacy mismatch must not use custom chatText: " + bridge.chats);
        for (String title : titles()) {
            assertFalse(title.startsWith("&6Custom"), "legacy mismatch must not use custom titleText: " + title);
        }
        assertTrue(frames(Protocol.S2C_OPEN_GUI, from).isEmpty());
    }

    @Test
    void reloadAppliesForcedChatChannelsImmediatelyAndReleasesToLegacy() throws Exception {
        Config c0 = config("CHAT", true, true, "&6Old {player}", "&aOld {player}", "&eReloadNews {player}",
                10, "title", true);
        start(c0);
        join();
        titles().clear();
        bridge.chats.clear();
        int h = bridge.sent.size();
        sendHello(h, Protocol.UI_MODE_CHAT);
        assertEquals("&6Old ModeTester", lastTitleText());
        assertTrue(chatContains("Old ModeTester"));
        assertEquals(1, countChats("ReloadNews ModeTester"), "announcement sent once on initial forced entry");

        // Turn both channels off: title cleared immediately, no new guide, reminders stop.
        Config c1 = withUi(cfg, "CHAT", false, false, "", "", 10, "title");
        writeUiConfig(c1);
        bridge.chats.clear();
        titles().clear();
        int clearsBefore = clearCount();
        reload();
        assertTrue(clearCount() > clearsBefore, "showTitle=false reload clears the title");
        assertTrue(titles().isEmpty(), "no new title after disabling");
        assertEquals(0, countChats("ReloadNews ModeTester"), "reload must not resend serverAnnouncement");
        assertFalse(chatContains("Old ModeTester") || chatContains("Please log in"),
                "reload itself does not emit custom guide/reminder lines: " + bridge.chats);
        cfg = c1;

        // Turn chat back on (no immediate guide) and title on with new custom text.
        Config c2 = withUi(cfg, "CHAT", true, true, "&6Reloaded {player}", "&aReloaded {player}", 2, "title");
        writeUiConfig(c2);
        bridge.chats.clear();
        titles().clear();
        reload();
        assertTrue(titles().size() > 0 && "&6Reloaded ModeTester".equals(lastTitleText()),
                "showTitle=true reload restarts title with new titleText: " + titles());
        assertEquals(0, countChats("ReloadNews ModeTester"), "reload must not resend serverAnnouncement");
        assertFalse(chatContains("Reloaded ModeTester"), "reload does not immediately send the custom guide");
        cfg = c2;

        // loginMode CHAT -> AUTO: current session mode stays CHAT, channels fall back to legacy.
        Config c3 = withUi(cfg, "AUTO", true, true, "&6Reloaded {player}", "&aReloaded {player}", 10, "title");
        writeUiConfig(c3);
        titles().clear();
        int clearsBeforeLegacy = clearCount();
        reload();
        assertTrue(clearCount() > clearsBeforeLegacy, "leaving forced CHAT clears the forced title first");
        manager.tick();
        pumpFor(50);
        assertTrue(titles().size() > 0, "legacy tick restarts the built-in title");
        assertTrue(titles().get(titles().size() - 1).startsWith("Register"),
                "AUTO reload uses the built-in localized title, not chatLogin.titleText: " + titles());
        assertFalse(chatContains("Reloaded ModeTester"), "AUTO legacy path ignores chatText");
        assertEquals(Protocol.UI_MODE_CHAT, sessionMode(), "loginMode reload does not switch the online mode");
    }

    @Test
    void autoRegressionAndChatLoginIgnoredWhenNotForcedChat() throws Exception {
        start(config("AUTO", false, false, "&6Never {player}", "&aNever {player}", "&eHello {player}", 10, "title", true));
        Messages.Challenge ch = join();
        assertEquals(Protocol.UI_MODE_GUI, ch.defaultUiMode);
        int h = bridge.sent.size();
        Messages.ModeState ms = sendHello(h, Protocol.UI_MODE_CHAT);
        assertEquals(Protocol.UI_MODE_CHAT, ms.mode, "AUTO respects pref CHAT");
        assertEquals(0, ms.guiOpen);
        assertEquals(Protocol.REASON_CLIENT_HELLO, ms.reason);
        assertEquals(0, countChats("Hello ModeTester"),
                "AUTO legacy sends no forced-CHAT announcement chat line: " + bridge.chats);
        assertTrue(chatContains("Not registered"), "legacy guide still sent under AUTO despite showChat=false");
        assertFalse(titles().isEmpty(), "legacy title still sent under AUTO despite showTitle=false");
        assertFalse(titles().get(titles().size() - 1).startsWith("&6Never"),
                "AUTO must not apply chatLogin.titleText");
        assertFalse(chatContains("Never ModeTester"), "AUTO must not apply chatLogin.chatText");

        int gui = bridge.sent.size();
        manager.handleClientFrame(uuid, Protocol.C2S_MODE_SWITCH, ProtocolCodec.modeSwitch(Protocol.UI_MODE_GUI));
        pumpUntil(() -> last(Protocol.S2C_OPEN_GUI, gui) != null, 3000);
        Messages.ModeState gm = ProtocolCodec.parseModeState(last(Protocol.S2C_MODE_STATE, gui).frame);
        assertEquals(Protocol.UI_MODE_GUI, gm.mode);
        assertEquals(Protocol.REASON_CLIENT_MODE_SWITCH, gm.reason, "AUTO keeps existing ModeSwitch reason");
    }

    @Test
    void forcedGuiRegistrationDisabledFallbackStaysChatLegacyButGuiCommandCanStillOpen() throws Exception {
        start(config("GUI", true, true, "&6Never {player}", "&aNever {player}", "&eFallbackNews {player}",
                10, "title", true));
        join(); // fresh unregistered user -> form=REGISTER (registration still enabled at join time)
        Config base = cfg;
        Config.Registration reg = new Config.Registration(false, base.registration.autoLoginOnRegister,
                base.registration.maxAccountsPerIp, base.registration.ipWhitelist);
        Config disabled = new Config(base.language, base.protocol, base.threads, base.logging, base.security,
                base.auth, base.lan, base.premium, reg, base.bans, base.session, base.proxy, base.protection,
                base.ui, base.commands, base.audit, base.storage);
        writeUiConfig(disabled);
        reload();
        cfg = disabled;
        int h = bridge.sent.size();
        Messages.ModeState ms = sendHello(h, Protocol.UI_MODE_GUI);
        assertEquals(Protocol.UI_MODE_CHAT, ms.mode, "allowRegistration=false + REGISTER keeps the CHAT fallback");
        assertEquals(0, ms.guiOpen);
        assertEquals(Protocol.REASON_SERVER_DEFAULT, ms.reason);
        assertTrue(frames(Protocol.S2C_OPEN_GUI, h).isEmpty(), "fallback must not open the GUI automatically");
        assertEquals(0, countChats("FallbackNews ModeTester"),
                "forced GUI fallback legacy sends no forced-CHAT announcement: " + bridge.chats);
        assertTrue(chatContains("Not registered"), "fallback uses the legacy chat guide: " + bridge.chats);
        assertFalse(chatContains("Never ModeTester"), "fallback does not apply forced chatText: " + bridge.chats);
        assertFalse(titles().isEmpty(), "legacy title remains active");
        assertTrue(titles().get(titles().size() - 1).startsWith("Register"),
                "fallback uses the built-in legacy title, not forced titleText: " + titles());

        int cmd = bridge.sent.size();
        manager.handleSelfCommand(uuid, "login", "gui");
        pumpUntil(() -> last(Protocol.S2C_OPEN_GUI, cmd) != null, 3000);
        Messages.ModeState gm = ProtocolCodec.parseModeState(last(Protocol.S2C_MODE_STATE, cmd).frame);
        Messages.OpenGui go = ProtocolCodec.parseOpenGui(last(Protocol.S2C_OPEN_GUI, cmd).frame);
        assertEquals(Protocol.UI_MODE_GUI, gm.mode, "forced GUI /login gui opens even from the CHAT fallback");
        assertEquals(Protocol.REASON_SERVER_DEFAULT, gm.reason);
        assertEquals(Protocol.GUI_REASON_COMMAND, go.reason);
    }
}
