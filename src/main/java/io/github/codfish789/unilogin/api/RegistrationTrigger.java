package io.github.codfish789.unilogin.api;

/**
 * How a new account row was created.
 *
 * @since 1.0.0
 */
public enum RegistrationTrigger {
    /** Player self-registration ({@code /register} or GUI). */
    SELF_REGISTER,
    /** Administrator {@code /unilogin register}. */
    ADMIN_REGISTER,
    /** Automatic provisioning of a newly seen strongly trusted premium account. */
    PREMIUM_AUTO_PROVISION
}
