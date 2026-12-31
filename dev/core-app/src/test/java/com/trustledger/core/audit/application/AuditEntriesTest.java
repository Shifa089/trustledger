package com.trustledger.core.audit.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.trustledger.core.audit.domain.AuditAction;
import com.trustledger.core.audit.domain.AuditEntityType;
import com.trustledger.core.audit.domain.AuditEntry;
import com.trustledger.core.identity.ConsentRecorded;
import com.trustledger.core.kyc.KycDocumentUploaded;
import com.trustledger.core.kyc.KycIdentityRevealed;
import com.trustledger.core.kyc.KycLevel;
import com.trustledger.core.kyc.KycLevelUpgraded;
import com.trustledger.core.kyc.KycSubmitted;
import com.trustledger.core.payments.TopupCaptured;
import com.trustledger.core.payments.TransferCompleted;
import com.trustledger.core.payments.TransferHeld;
import com.trustledger.core.privacy.PersonalDataErased;
import com.trustledger.core.privacy.PersonalDataExportRequested;
import com.trustledger.core.shared.EventMetadata;
import com.trustledger.core.shared.Money;
import com.trustledger.core.wallet.FreezeSource;
import com.trustledger.core.wallet.WalletCreated;
import com.trustledger.core.wallet.WalletFrozen;
import com.trustledger.core.wallet.WalletUnfrozen;
import com.trustledger.events.AmlCaseActionV1;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Every public domain event maps to one audit entry with what the event proves, and nothing personal. */
class AuditEntriesTest {

    private final UUID a = UUID.randomUUID();
    private final UUID b = UUID.randomUUID();
    private final UUID c = UUID.randomUUID();
    private final UUID d = UUID.randomUUID();
    private final EventMetadata metadata = new EventMetadata(UUID.randomUUID(), "corr");

    private static void is(AuditEntry entry, AuditAction action, AuditEntityType type, UUID id) {
        assertThat(entry.action()).isEqualTo(action);
        assertThat(entry.entityType()).isEqualTo(type);
        assertThat(entry.entityId()).isEqualTo(id);
    }

    @Test
    void kycLevelUpgraded() {
        AuditEntry entry = AuditEntries.of(new KycLevelUpgraded(a, KycLevel.FULL));

        is(entry, AuditAction.KYC_LEVEL_UPGRADED, AuditEntityType.USER, a);
        assertThat(entry.before()).isNull();
        assertThat(entry.after()).isEqualTo(Map.of("kycLevel", "FULL"));
    }

    @Test
    void walletCreated() {
        AuditEntry entry = AuditEntries.of(new WalletCreated(a, b));

        is(entry, AuditAction.WALLET_CREATED, AuditEntityType.WALLET, a);
        assertThat(entry.before()).isNull();
        assertThat(entry.after()).isEqualTo(Map.of("userId", b.toString(), "status", "ACTIVE"));
    }

    @Test
    void walletFrozen() {
        AuditEntry entry = AuditEntries.of(new WalletFrozen(a, b, FreezeSource.AML, Instant.EPOCH, metadata));

        is(entry, AuditAction.WALLET_FROZEN, AuditEntityType.WALLET, a);
        assertThat(entry.before()).isEqualTo(Map.of("status", "ACTIVE"));
        assertThat(entry.after()).isEqualTo(Map.of("status", "FROZEN", "freezeSource", "AML"));
    }

    @Test
    void personalDataErasedCarriesIdsAndStatesOnly() {
        UUID request = UUID.randomUUID();
        AuditEntry withWallet = AuditEntries.of(new PersonalDataErased(a, request, b, Instant.EPOCH));
        AuditEntry withoutWallet = AuditEntries.of(new PersonalDataErased(a, request, null, Instant.EPOCH));

        is(withWallet, AuditAction.PERSONAL_DATA_ERASED, AuditEntityType.USER, a);
        assertThat(withWallet.before()).isEqualTo(Map.of("status", "ACTIVE"));
        assertThat(withWallet.after()).isEqualTo(Map.of("status", "ERASED", "dataRequestId", request.toString(),
                "walletId", b.toString(), "walletStatus", "CLOSED"));
        assertThat(withoutWallet.after()).isEqualTo(Map.of("status", "ERASED", "dataRequestId", request.toString()));
    }

    @Test
    void transferHeld() {
        AuditEntry entry = AuditEntries.of(new TransferHeld(a, b, c, Money.of(5_000_000, Money.INR)));

        is(entry, AuditAction.TRANSFER_HELD, AuditEntityType.TRANSFER, a);
        assertThat(entry.after()).isEqualTo(Map.of("status", "HELD_FOR_REVIEW", "senderWalletId", b.toString(),
                "receiverWalletId", c.toString(), "amount", "50000.00", "currency", "INR"));
    }

    @Test
    void consentRecordedKeepsEveryDecision() {
        AuditEntry entry = AuditEntries.of(new ConsentRecorded(a, List.of(
                new ConsentRecorded.Decision("TERMS", "2026-11-01", true),
                new ConsentRecorded.Decision("MARKETING", "2026-11-01", false))));

        is(entry, AuditAction.CONSENT_RECORDED, AuditEntityType.USER, a);
        assertThat(entry.after()).isEqualTo(Map.of("consents", List.of(
                Map.of("purpose", "TERMS", "policyVersion", "2026-11-01", "granted", true),
                Map.of("purpose", "MARKETING", "policyVersion", "2026-11-01", "granted", false))));
    }

    @Test
    void kycSubmittedAndDocumentUploaded() {
        AuditEntry submitted = AuditEntries.of(new KycSubmitted(a, b, KycLevel.FULL));
        AuditEntry uploaded = AuditEntries.of(new KycDocumentUploaded(c, a, "PAN_CARD"));

        is(submitted, AuditAction.KYC_SUBMITTED, AuditEntityType.KYC_CASE, a);
        assertThat(submitted.after()).isEqualTo(Map.of("userId", b.toString(), "level", "FULL"));
        is(uploaded, AuditAction.KYC_DOCUMENT_UPLOADED, AuditEntityType.KYC_DOCUMENT, c);
        assertThat(uploaded.after()).isEqualTo(Map.of("caseId", a.toString(), "documentType", "PAN_CARD"));
    }

    @Test
    void kycIdentityRevealedNamesTheCaseAndCustomerOnly() {
        AuditEntry entry = AuditEntries.of(new KycIdentityRevealed(a, b));

        is(entry, AuditAction.KYC_IDENTITY_REVEALED, AuditEntityType.KYC_CASE, a);
        assertThat(entry.after()).isEqualTo(Map.of("userId", b.toString()));
    }

    @Test
    void dataExportRequested() {
        AuditEntry entry = AuditEntries.of(new PersonalDataExportRequested(a, b));

        is(entry, AuditAction.DATA_EXPORT_REQUESTED, AuditEntityType.DATA_REQUEST, a);
        assertThat(entry.after()).isEqualTo(Map.of("userId", b.toString()));
    }

    @ParameterizedTest
    @CsvSource({"ASSIGNED,AML_CASE_ASSIGNED,INVESTIGATING", "CLOSED_FALSE_POSITIVE,AML_CASE_CLOSED,CLOSED_FALSE_POSITIVE",
            "ESCALATED,AML_CASE_ESCALATED,ESCALATED", "STR_DOWNLOADED,STR_REPORT_DOWNLOADED,"})
    void amlCaseAction(String action, AuditAction expected, String status) {
        AuditEntry entry = AuditEntries.of(new AmlCaseActionV1(a, Instant.EPOCH, b, c, action, d));

        is(entry, expected, AuditEntityType.AML_CASE, c);
        assertThat(entry.after().get("status")).isEqualTo(status);
        assertThat(entry.after().get("walletId")).isEqualTo(b.toString());
        assertThat(entry.after().get("eventId")).isEqualTo(a.toString());
    }

    @Test
    void anUnknownAmlActionIsRefused() {
        assertThatThrownBy(() -> AuditEntries.of(new AmlCaseActionV1(a, Instant.EPOCH, b, c, "SOMETHING_NEW", d)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void walletUnfrozen() {
        AuditEntry entry = AuditEntries.of(new WalletUnfrozen(a, b));

        is(entry, AuditAction.WALLET_UNFROZEN, AuditEntityType.WALLET, a);
        assertThat(entry.before()).isEqualTo(Map.of("status", "FROZEN"));
        assertThat(entry.after()).isEqualTo(Map.of("status", "ACTIVE"));
    }

    @Test
    void topupCaptured() {
        AuditEntry entry = AuditEntries.of(new TopupCaptured(a, b, Money.of(150_050, Money.INR), c, Instant.EPOCH,
                metadata));

        is(entry, AuditAction.TOPUP_CAPTURED, AuditEntityType.TOPUP, a);
        assertThat(entry.before()).isNull();
        assertThat(entry.after()).isEqualTo(Map.of("status", "CAPTURED", "walletId", b.toString(),
                "amount", "1500.50", "currency", "INR", "journalEntryId", c.toString()));
    }

    @Test
    void transferCompleted() {
        AuditEntry entry = AuditEntries.of(new TransferCompleted(a, b, c, Money.of(5, Money.INR), d, Instant.EPOCH,
                metadata));

        is(entry, AuditAction.TRANSFER_COMPLETED, AuditEntityType.TRANSFER, a);
        assertThat(entry.before()).isNull();
        assertThat(entry.after()).isEqualTo(Map.of("status", "COMPLETED", "senderWalletId", b.toString(),
                "receiverWalletId", c.toString(), "amount", "0.05", "currency", "INR",
                "journalEntryId", d.toString()));
    }
}
