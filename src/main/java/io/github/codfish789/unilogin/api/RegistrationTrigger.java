package io.github.codfish789.unilogin.api;

/**
 * What caused a new account row to be created.
 *
 * @since 1.0.0
 */
public enum RegistrationTrigger {
    /** Player {@code /register} or GUI registration. */
    SELF_REGISTER,
    /** Administrator {@code /unilogin register}. */
    ADMIN_REGISTER,
    /** First join of a strongly-trusted premium identity (auto-provisioned, no password). */
    PREMIUM_AUTO_PROVISION
}
