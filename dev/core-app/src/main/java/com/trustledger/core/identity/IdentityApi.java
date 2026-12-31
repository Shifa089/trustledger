package com.trustledger.core.identity;

import java.util.Optional;
import java.util.UUID;

/**
 * The identity module's public API (Spring Modulith: only types in this base package are visible to
 * other modules). Other modules never see the {@code User} entity or any plaintext personal data.
 */
public interface IdentityApi {

    /**
     * Our user ID for a Keycloak token subject ({@code sub}). Empty if the user has never called the API
     * (provisioning happens on the first authenticated request, so a current caller always has one).
     */
    Optional<UUID> findUserId(String keycloakSubject);

    /**
     * Our user ID for a Keycloak user we heard about from elsewhere: an officer who acted in risk-aml-service and may
     * never have called core-app. Creates the user row if there is none, as their first request would (e-mail and name
     * stay empty). Safe to call concurrently.
     */
    UUID ensureUserId(String keycloakSubject);

    /**
     * FR-ID-3: has the user accepted the current versions of the required policies (TERMS and PRIVACY)? False again
     * after a new version is published, until they accept it.
     */
    boolean hasRequiredConsents(UUID userId);

    /**
     * Looks a user up by mobile number through the blind index, e.g. the recipient of a P2P transfer
     * (FR-P-1). Accepts common formats ({@code 9876543210}, {@code +91 98765 43210}, {@code 09876543210}).
     * Empty for an unknown or malformed number; it never says which.
     */
    Optional<UserView> findByPhone(String phone);

    /** A user by our ID, with masked display values only (e.g. a transfer counterparty in a notification). */
    Optional<UserView> findUser(UUID userId);

    /**
     * Where to e-mail the user (FR-N-1). The <b>only</b> way a plaintext e-mail address leaves this module, and it
     * exists for addressing a notification: callers must not log or store it. Empty for an unknown or erased user
     * and for a user without an e-mail address.
     */
    Optional<NotificationContact> findNotificationContact(UUID userId);

    /**
     * The user's own profile in clear plus their full consent history, for their data export (FR-PR-2). Besides
     * {@link #findNotificationContact}, the only way plaintext personal data leaves this module: it must go into
     * the user's export file and nowhere else. Empty for an unknown user.
     */
    Optional<PersonalDataExport> exportPersonalData(UUID userId);

    /**
     * FR-PR-2 erasure: removes the user's e-mail, phone and name with their blind indexes, blanks the IP address on
     * their consent records and marks them ERASED. The user ID stays valid (ledger, transfers and audit events refer
     * to it). Joins the caller's transaction ({@code MANDATORY}), so it commits or rolls back with the rest of the
     * erasure.
     *
     * @throws com.trustledger.core.shared.TrustLedgerException {@code NOT_FOUND} for an unknown user;
     *         {@code INVALID_STATE_TRANSITION} if the user is already erased
     */
    void erasePersonalData(UUID userId);

    /**
     * Stores the mobile number verified by minimum KYC (FR-KYC-1) on the user, encrypted, with its blind
     * index. Joins the caller's transaction, so a later failure in the KYC step rolls this back too.
     * Recording the number the user already has is a no-op.
     *
     * @throws com.trustledger.core.shared.TrustLedgerException {@code PHONE_ALREADY_REGISTERED} if another
     *         user has this number; {@code NOT_FOUND} for an unknown user; {@code VALIDATION_FAILED} for a
     *         malformed number
     */
    void recordVerifiedPhone(UUID userId, String phone);
}
