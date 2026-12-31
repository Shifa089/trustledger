package com.trustledger.core.audit.application;

import com.trustledger.core.audit.domain.AuditAction;
import com.trustledger.core.audit.domain.AuditEntityType;
import com.trustledger.core.audit.domain.AuditEntry;
import com.trustledger.core.identity.ConsentRecorded;
import com.trustledger.core.kyc.KycDocumentUploaded;
import com.trustledger.core.kyc.KycIdentityRevealed;
import com.trustledger.core.kyc.KycLevelUpgraded;
import com.trustledger.core.kyc.KycSubmitted;
import com.trustledger.core.payments.TopupCaptured;
import com.trustledger.core.payments.TransferCompleted;
import com.trustledger.core.payments.TransferHeld;
import com.trustledger.core.privacy.PersonalDataErased;
import com.trustledger.core.privacy.PersonalDataExportRequested;
import com.trustledger.core.shared.Money;
import com.trustledger.core.wallet.WalletCreated;
import com.trustledger.core.wallet.WalletFrozen;
import com.trustledger.core.wallet.WalletStatus;
import com.trustledger.core.wallet.WalletUnfrozen;
import com.trustledger.events.AmlCaseActionV1;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Maps each public domain event to the audit entry it stands for (static factories, ADR 0016). Before/after hold
 * only what the event proves; a state the event does not tell is left out rather than guessed. Amounts are decimal
 * strings (SPEC §6), so the canonical JSON never contains a fraction.
 */
final class AuditEntries {

    private AuditEntries() {
    }

    static AuditEntry of(KycLevelUpgraded event) {
        return new AuditEntry(AuditAction.KYC_LEVEL_UPGRADED, AuditEntityType.USER, event.userId(), null,
                Map.of("kycLevel", event.level().name()));
    }

    static AuditEntry of(WalletCreated event) {
        return new AuditEntry(AuditAction.WALLET_CREATED, AuditEntityType.WALLET, event.walletId(), null,
                Map.of("userId", event.userId().toString(), "status", WalletStatus.ACTIVE.name()));
    }

    static AuditEntry of(WalletFrozen event) {
        return new AuditEntry(AuditAction.WALLET_FROZEN, AuditEntityType.WALLET, event.walletId(),
                Map.of("status", WalletStatus.ACTIVE.name()),
                Map.of("status", WalletStatus.FROZEN.name(), "freezeSource", event.source().name()));
    }

    static AuditEntry of(WalletUnfrozen event) {
        return new AuditEntry(AuditAction.WALLET_UNFROZEN, AuditEntityType.WALLET, event.walletId(),
                Map.of("status", WalletStatus.FROZEN.name()), Map.of("status", WalletStatus.ACTIVE.name()));
    }

    static AuditEntry of(TopupCaptured event) {
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("status", "CAPTURED");
        after.put("walletId", event.walletId().toString());
        putAmount(after, event.amount());
        after.put("journalEntryId", event.journalEntryId().toString());
        return new AuditEntry(AuditAction.TOPUP_CAPTURED, AuditEntityType.TOPUP, event.topupId(), null, after);
    }

    static AuditEntry of(TransferCompleted event) {
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("status", "COMPLETED");
        after.put("senderWalletId", event.senderWalletId().toString());
        after.put("receiverWalletId", event.receiverWalletId().toString());
        putAmount(after, event.amount());
        after.put("journalEntryId", event.journalEntryId().toString());
        return new AuditEntry(AuditAction.TRANSFER_COMPLETED, AuditEntityType.TRANSFER, event.transferId(), null,
                after);
    }

    static AuditEntry of(TransferHeld event) {
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("status", "HELD_FOR_REVIEW");
        after.put("senderWalletId", event.senderWalletId().toString());
        after.put("receiverWalletId", event.receiverWalletId().toString());
        putAmount(after, event.amount());
        return new AuditEntry(AuditAction.TRANSFER_HELD, AuditEntityType.TRANSFER, event.transferId(), null, after);
    }

    static AuditEntry of(ConsentRecorded event) {
        List<Map<String, Object>> consents = event.decisions().stream()
                .map(d -> Map.<String, Object>of("purpose", d.purpose(), "policyVersion", d.policyVersion(),
                        "granted", d.granted()))
                .toList();
        return new AuditEntry(AuditAction.CONSENT_RECORDED, AuditEntityType.USER, event.userId(), null,
                Map.of("consents", consents));
    }

    static AuditEntry of(KycSubmitted event) {
        return new AuditEntry(AuditAction.KYC_SUBMITTED, AuditEntityType.KYC_CASE, event.caseId(), null,
                Map.of("userId", event.userId().toString(), "level", event.level().name()));
    }

    static AuditEntry of(KycDocumentUploaded event) {
        return new AuditEntry(AuditAction.KYC_DOCUMENT_UPLOADED, AuditEntityType.KYC_DOCUMENT, event.documentId(),
                null, Map.of("caseId", event.caseId().toString(), "documentType", event.documentType()));
    }

    static AuditEntry of(KycIdentityRevealed event) {
        return new AuditEntry(AuditAction.KYC_IDENTITY_REVEALED, AuditEntityType.KYC_CASE, event.caseId(), null,
                Map.of("userId", event.userId().toString()));
    }

    static AuditEntry of(PersonalDataExportRequested event) {
        return new AuditEntry(AuditAction.DATA_EXPORT_REQUESTED, AuditEntityType.DATA_REQUEST, event.dataRequestId(),
                null, Map.of("userId", event.userId().toString()));
    }

    /**
     * An officer's action in risk-aml-service.
     *
     * @throws IllegalArgumentException for an action this version doesn't know
     */
    static AuditEntry of(AmlCaseActionV1 event) {
        Map<String, Object> after = new LinkedHashMap<>();
        AuditAction action = switch (event.action()) {
            case "ASSIGNED" -> {
                after.put("status", "INVESTIGATING");
                yield AuditAction.AML_CASE_ASSIGNED;
            }
            case "CLOSED_FALSE_POSITIVE" -> {
                after.put("status", "CLOSED_FALSE_POSITIVE");
                yield AuditAction.AML_CASE_CLOSED;
            }
            case "ESCALATED" -> {
                after.put("status", "ESCALATED");
                yield AuditAction.AML_CASE_ESCALATED;
            }
            case "STR_DOWNLOADED" -> AuditAction.STR_REPORT_DOWNLOADED;
            default -> throw new IllegalArgumentException("Unknown AML case action");
        };
        after.put("walletId", event.walletId().toString());
        after.put("eventId", event.eventId().toString());
        return new AuditEntry(action, AuditEntityType.AML_CASE, event.caseId(), null, after);
    }

    /** Only IDs and states: the erased data is gone, and the audit trail must not become a copy of it. */
    static AuditEntry of(PersonalDataErased event) {
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("status", "ERASED");
        after.put("dataRequestId", event.dataRequestId().toString());
        if (event.walletId() != null) {
            after.put("walletId", event.walletId().toString());
            after.put("walletStatus", WalletStatus.CLOSED.name());
        }
        return new AuditEntry(AuditAction.PERSONAL_DATA_ERASED, AuditEntityType.USER, event.userId(),
                Map.of("status", "ACTIVE"), after);
    }

    private static void putAmount(Map<String, Object> state, Money amount) {
        state.put("amount", amount.toDecimalString());
        state.put("currency", amount.currency().getCurrencyCode());
    }
}
