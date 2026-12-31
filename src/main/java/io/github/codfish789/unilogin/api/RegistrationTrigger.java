package io.github.codfish789.unilogin.api;

/**
 * Trigger of a new account creation (event {@code UniLoginRegisterEvent}).
 *
 * @since 1.0.0
 */
public enum RegistrationTrigger {
    /** Player self-registration via command or GUI. */
    SELF_REGISTER,
    /** Administrator {@code /unilogin register <player> <password>}. */
    ADMIN_REGISTER,
    /** Strongly trusted premium first join auto-provisioned an account. */
    PREMIUM_AUTO_PROVISION
}
