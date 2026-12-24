package io.github.codfish789.unilogin.storage;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Parameterised SQL for accounts / ip_bans / pending_restore (SCHEMA.md §5). All statements use
 * PreparedStatement bindings; the table prefix comes from validated configuration only.
 */
public final class AccountDao {
    private AccountDao() {
    }

    public static final String ACCOUNT_COLUMNS =
            "id, username_lower, username_canonical, uuid, offline_uuid, auth_source, password_hash, "
                    + "register_ip, last_login_ip, register_time, last_login_time, password_updated_at, "
                    + "failed_attempts, first_fail_time, ban_until, session_ip, session_expire_time, session_epoch, updated_at";

    public static Account mapAccount(ResultSet rs) throws SQLException {
        Account a = new Account();
        a.id = rs.getLong("id");
        a.usernameLower = rs.getString("username_lower");
        a.usernameCanonical = rs.getString("username_canonical");
        a.uuid = rs.getString("uuid");
        a.offlineUuid = rs.getString("offline_uuid");
        a.authSource = rs.getString("auth_source");
        a.passwordHash = rs.getString("password_hash");
        a.registerIp = rs.getString("register_ip");
        a.lastLoginIp = rs.getString("last_login_ip");
        a.registerTime = rs.getLong("register_time");
        a.lastLoginTime = rs.getLong("last_login_time");
        a.passwordUpdatedAt = rs.getLong("password_updated_at");
        a.failedAttempts = rs.getInt("failed_attempts");
        a.firstFailTime = rs.getLong("first_fail_time");
        a.banUntil = rs.getLong("ban_until");
        a.sessionIp = rs.getString("session_ip");
        a.sessionExpireTime = rs.getLong("session_expire_time");
        a.sessionEpoch = rs.getLong("session_epoch");
        a.updatedAt = rs.getLong("updated_at");
        return a;
    }

    private static String lock(boolean forUpdate) {
        return forUpdate ? " FOR UPDATE" : "";
    }

    public static Account findByName(Connection c, String prefix, String lower, boolean forUpdate) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT " + ACCOUNT_COLUMNS + " FROM " + prefix + "accounts WHERE username_lower = ?" + lock(forUpdate))) {
            ps.setString(1, lower);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? mapAccount(rs) : null;
            }
        }
    }

    public static Account findByUuid(Connection c, String prefix, String uuid, boolean forUpdate) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT " + ACCOUNT_COLUMNS + " FROM " + prefix + "accounts WHERE uuid = ?" + lock(forUpdate))) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? mapAccount(rs) : null;
            }
        }
    }

    public static Account findById(Connection c, String prefix, long id, boolean forUpdate) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT " + ACCOUNT_COLUMNS + " FROM " + prefix + "accounts WHERE id = ?" + lock(forUpdate))) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? mapAccount(rs) : null;
            }
        }
    }

    public static boolean existsByName(Connection c, String prefix, String lower) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT 1 FROM " + prefix + "accounts WHERE username_lower = ?")) {
            ps.setString(1, lower);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    public static int countByRegisterIp(Connection c, String prefix, String ip) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT COUNT(*) FROM " + prefix + "accounts WHERE register_ip = ? AND auth_source IN ('OFFLINE','UNKNOWN')")) {
            ps.setString(1, ip);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    public static boolean nameTakenByOther(Connection c, String prefix, String lower, long selfId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT id FROM " + prefix + "accounts WHERE username_lower = ?")) {
            ps.setString(1, lower);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getLong(1) != selfId;
            }
        }
    }

    public static boolean uuidTakenByOther(Connection c, String prefix, String uuid, long selfId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT id FROM " + prefix + "accounts WHERE uuid = ?")) {
            ps.setString(1, uuid);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getLong(1) != selfId;
            }
        }
    }

    public static boolean offlineUuidTakenByOther(Connection c, String prefix, String offlineUuid, long selfId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT id FROM " + prefix + "accounts WHERE offline_uuid = ?")) {
            ps.setString(1, offlineUuid);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getLong(1) != selfId;
            }
        }
    }

    /** Inserts a new account row and returns its generated id. */
    public static long insert(Connection c, String prefix, Account a) throws SQLException {
        String sql = "INSERT INTO " + prefix + "accounts (username_lower, username_canonical, uuid, offline_uuid, auth_source, "
                + "password_hash, register_ip, last_login_ip, register_time, last_login_time, password_updated_at, "
                + "failed_attempts, first_fail_time, ban_until, session_ip, session_expire_time, session_epoch, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, a.usernameLower);
            ps.setString(2, a.usernameCanonical);
            ps.setString(3, a.uuid);
            ps.setString(4, a.offlineUuid);
            ps.setString(5, a.authSource);
            ps.setString(6, a.passwordHash);
            ps.setString(7, a.registerIp);
            ps.setString(8, a.lastLoginIp);
            ps.setLong(9, a.registerTime);
            ps.setLong(10, a.lastLoginTime);
            ps.setLong(11, a.passwordUpdatedAt);
            ps.setInt(12, a.failedAttempts);
            ps.setLong(13, a.firstFailTime);
            ps.setLong(14, a.banUntil);
            ps.setString(15, a.sessionIp);
            ps.setLong(16, a.sessionExpireTime);
            ps.setLong(17, a.sessionEpoch);
            ps.setLong(18, a.updatedAt);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    return keys.getLong(1);
                }
            }
        }
        Account found = findByName(c, prefix, a.usernameLower, false);
        if (found == null) {
            throw new SQLException("inserted account could not be read back");
        }
        return found.id;
    }

    /** Full-column update of a mutated account row (except register_time which is immutable). */
    public static void update(Connection c, String prefix, Account a) throws SQLException {
        String sql = "UPDATE " + prefix + "accounts SET username_lower = ?, username_canonical = ?, uuid = ?, offline_uuid = ?, "
                + "auth_source = ?, password_hash = ?, last_login_ip = ?, last_login_time = ?, password_updated_at = ?, "
                + "failed_attempts = ?, first_fail_time = ?, ban_until = ?, session_ip = ?, session_expire_time = ?, "
                + "session_epoch = ?, updated_at = ? WHERE id = ?";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, a.usernameLower);
            ps.setString(2, a.usernameCanonical);
            ps.setString(3, a.uuid);
            ps.setString(4, a.offlineUuid);
            ps.setString(5, a.authSource);
            ps.setString(6, a.passwordHash);
            ps.setString(7, a.lastLoginIp);
            ps.setLong(8, a.lastLoginTime);
            ps.setLong(9, a.passwordUpdatedAt);
            ps.setInt(10, a.failedAttempts);
            ps.setLong(11, a.firstFailTime);
            ps.setLong(12, a.banUntil);
            ps.setString(13, a.sessionIp);
            ps.setLong(14, a.sessionExpireTime);
            ps.setLong(15, a.sessionEpoch);
            ps.setLong(16, a.updatedAt);
            ps.setLong(17, a.id);
            ps.executeUpdate();
        }
    }

    public static boolean deleteById(Connection c, String prefix, long id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("DELETE FROM " + prefix + "accounts WHERE id = ?")) {
            ps.setLong(1, id);
            return ps.executeUpdate() > 0;
        }
    }

    public static boolean deleteByName(Connection c, String prefix, String lower) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("DELETE FROM " + prefix + "accounts WHERE username_lower = ?")) {
            ps.setString(1, lower);
            return ps.executeUpdate() > 0;
        }
    }

    public static List<Long> idsByNamePrefix(Connection c, String prefix, String lower) throws SQLException {
        List<Long> out = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT id FROM " + prefix + "accounts WHERE username_lower = ?")) {
            ps.setString(1, lower);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(rs.getLong(1));
                }
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ failure counters

    /** Pure window/threshold algorithm shared by account and IP dimensions (SCHEMA.md §5.4). */
    public static long[] nextFailure(int failed, long firstFail, long banUntil, long now, long windowMs, int threshold, long banMs) {
        if (banUntil > now) {
            return new long[]{failed, firstFail, banUntil};
        }
        if (banUntil > 0) {
            failed = 0;
            firstFail = 0;
            banUntil = 0;
        }
        if (failed <= 0 || firstFail <= 0 || now - firstFail > windowMs) {
            failed = 1;
            firstFail = now;
        } else {
            failed = failed + 1;
        }
        if (failed >= threshold) {
            banUntil = now + banMs;
        }
        return new long[]{failed, firstFail, banUntil};
    }

    /** Result of a failure-counter transaction. */
    public static final class FailureState {
        public int accountFailedAttempts;
        public long accountBanUntil;
        public long accountFailedBefore;
        public long accountFirstFail;
        public String accountSource;
        public boolean ipPresent;
        public int ipFailedAttempts;
        public long ipBanUntil;
        public long ipFailedBefore;
        public long ipFirstFail;
    }

    /**
     * Applies a password/unknown-user failure to the account (if {@code countAccount}) and/or IP
     * (if {@code countIp}) counter, in the caller's transaction.
     */
    public static FailureState recordFailure(Connection c, String prefix, boolean forUpdate,
                                             long accountId, boolean countAccount, String ip, boolean countIp,
                                             long now, long accountWindowMs, int accountThreshold, long accountBanMs,
                                             long ipWindowMs, int ipThreshold, long ipBanMs) throws SQLException {
        FailureState st = new FailureState();
        if (countAccount && accountId > 0) {
            Account a = findById(c, prefix, accountId, forUpdate);
            if (a != null) {
                st.accountFailedBefore = a.failedAttempts;
                st.accountFirstFail = a.firstFailTime;
                st.accountSource = a.authSource;
                long[] n = nextFailure(a.failedAttempts, a.firstFailTime, a.banUntil, now, accountWindowMs, accountThreshold, accountBanMs);
                st.accountFailedAttempts = (int) n[0];
                st.accountFirstFail = n[1];
                st.accountBanUntil = n[2];
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE " + prefix + "accounts SET failed_attempts = ?, first_fail_time = ?, ban_until = ?, updated_at = ? WHERE id = ?")) {
                    ps.setInt(1, st.accountFailedAttempts);
                    ps.setLong(2, st.accountFirstFail);
                    ps.setLong(3, st.accountBanUntil);
                    ps.setLong(4, now);
                    ps.setLong(5, accountId);
                    ps.executeUpdate();
                }
            }
        }
        if (countIp && ip != null && !ip.isEmpty()) {
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT failed_attempts, first_fail_time, ban_until FROM " + prefix + "ip_bans WHERE ip_address = ?" + lock(forUpdate))) {
                ps.setString(1, ip);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        st.ipPresent = true;
                        int failed = rs.getInt(1);
                        long first = rs.getLong(2);
                        long ban = rs.getLong(3);
                        st.ipFailedBefore = failed;
                        st.ipFirstFail = first;
                        long[] n = nextFailure(failed, first, ban, now, ipWindowMs, ipThreshold, ipBanMs);
                        st.ipFailedAttempts = (int) n[0];
                        st.ipFirstFail = n[1];
                        st.ipBanUntil = n[2];
                        try (PreparedStatement up = c.prepareStatement(
                                "UPDATE " + prefix + "ip_bans SET failed_attempts = ?, first_fail_time = ?, ban_until = ?, updated_at = ? WHERE ip_address = ?")) {
                            up.setInt(1, st.ipFailedAttempts);
                            up.setLong(2, st.ipFirstFail);
                            up.setLong(3, st.ipBanUntil);
                            up.setLong(4, now);
                            up.setString(5, ip);
                            up.executeUpdate();
                        }
                    } else {
                        st.ipPresent = false;
                        st.ipFailedBefore = 0;
                        long[] n = nextFailure(0, 0, 0, now, ipWindowMs, ipThreshold, ipBanMs);
                        st.ipFailedAttempts = (int) n[0];
                        st.ipFirstFail = n[1];
                        st.ipBanUntil = n[2];
                        try (PreparedStatement ins = c.prepareStatement(
                                "INSERT INTO " + prefix + "ip_bans (ip_address, failed_attempts, first_fail_time, ban_until, updated_at) VALUES (?, ?, ?, ?, ?)")) {
                            ins.setString(1, ip);
                            ins.setInt(2, st.ipFailedAttempts);
                            ins.setLong(3, st.ipFirstFail);
                            ins.setLong(4, st.ipBanUntil);
                            ins.setLong(5, now);
                            ins.executeUpdate();
                        }
                    }
                }
            }
        }
        return st;
    }

    public static boolean hasActiveIpBan(Connection c, String prefix, String ip, long now) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT ban_until FROM " + prefix + "ip_bans WHERE ip_address = ?")) {
            ps.setString(1, ip);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getLong(1) > now;
            }
        }
    }

    public static long ipBanRemaining(Connection c, String prefix, String ip, long now) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT ban_until FROM " + prefix + "ip_bans WHERE ip_address = ?")) {
            ps.setString(1, ip);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    long until = rs.getLong(1);
                    return until > now ? until - now : 0L;
                }
                return 0L;
            }
        }
    }

    public static boolean unbanAccount(Connection c, String prefix, String lower, long now) throws SQLException {
        Account a = findByName(c, prefix, lower, false);
        if (a == null) {
            return false;
        }
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE " + prefix + "accounts SET failed_attempts = 0, first_fail_time = 0, ban_until = 0, updated_at = ? WHERE id = ?")) {
            ps.setLong(1, now);
            ps.setLong(2, a.id);
            ps.executeUpdate();
        }
        return true;
    }

    public static boolean unbanIp(Connection c, String prefix, String ip) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("DELETE FROM " + prefix + "ip_bans WHERE ip_address = ?")) {
            ps.setString(1, ip);
            return ps.executeUpdate() > 0;
        }
    }

    // ------------------------------------------------------------------ purge

    public static final class PurgeBatch {
        public int accountsDeleted;
        public int restoresDeleted;
        public int candidates;
    }

    /**
     * One purge batch (<=500 accounts): deletes accounts inactive before cutoff (excluding online and
     * actively banned) plus pending_restore rows referencing them, and restore rows updated before cutoff.
     */
    public static PurgeBatch purgeBatch(Connection c, String prefix, long cutoff, long now, Set<String> onlineLower, int limit) throws SQLException {
        PurgeBatch out = new PurgeBatch();
        StringBuilder sql = new StringBuilder("SELECT id, username_lower FROM " + prefix + "accounts "
                + "WHERE COALESCE(NULLIF(last_login_time, 0), register_time) < ? AND ban_until <= ?");
        List<String> online = new ArrayList<>();
        if (onlineLower != null) {
            for (String s : onlineLower) {
                if (online.size() < 300) {
                    online.add(s);
                }
            }
        }
        if (!online.isEmpty()) {
            sql.append(" AND username_lower NOT IN (");
            for (int i = 0; i < online.size(); i++) {
                sql.append(i == 0 ? "?" : ",?");
            }
            sql.append(")");
        }
        sql.append(" ORDER BY id LIMIT ").append(Math.max(1, limit));
        List<Long> ids = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql.toString())) {
            int idx = 1;
            ps.setLong(idx++, cutoff);
            ps.setLong(idx++, now);
            for (String s : online) {
                ps.setString(idx++, s);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.candidates++;
                    ids.add(rs.getLong(1));
                }
            }
        }
        if (!ids.isEmpty()) {
            StringBuilder del = new StringBuilder("DELETE FROM " + prefix + "pending_restore WHERE account_id IN (");
            for (int i = 0; i < ids.size(); i++) {
                del.append(i == 0 ? "?" : ",?");
            }
            del.append(")");
            try (PreparedStatement ps = c.prepareStatement(del.toString())) {
                for (int i = 0; i < ids.size(); i++) {
                    ps.setLong(i + 1, ids.get(i));
                }
                out.restoresDeleted += ps.executeUpdate();
            }
            StringBuilder delAcc = new StringBuilder("DELETE FROM " + prefix + "accounts WHERE id IN (");
            for (int i = 0; i < ids.size(); i++) {
                delAcc.append(i == 0 ? "?" : ",?");
            }
            delAcc.append(")");
            try (PreparedStatement ps = c.prepareStatement(delAcc.toString())) {
                for (int i = 0; i < ids.size(); i++) {
                    ps.setLong(i + 1, ids.get(i));
                }
                out.accountsDeleted += ps.executeUpdate();
            }
        }
        try (PreparedStatement ps = c.prepareStatement("DELETE FROM " + prefix + "pending_restore WHERE updated_at < ?")) {
            ps.setLong(1, cutoff);
            out.restoresDeleted += ps.executeUpdate();
        }
        return out;
    }
}
