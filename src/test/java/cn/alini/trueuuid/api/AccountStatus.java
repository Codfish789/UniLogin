package cn.alini.trueuuid.api;

/** Test-only stub of the upstream TrueUUID AccountStatus enum (not shipped in the mod jar). */
public enum AccountStatus {
    PREMIUM_VERIFIED(true),
    ONLINE_MODE(true),
    OFFLINE_FALLBACK(false),
    UNKNOWN(false);

    private final boolean premium;

    AccountStatus(boolean premium) {
        this.premium = premium;
    }

    public boolean isPremium() {
        return premium;
    }
}
