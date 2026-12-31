package com.trustledger.core.payments;

import com.trustledger.core.shared.Money;
import java.util.Objects;
import java.util.UUID;

/**
 * A high-value transfer was put on hold for review (FR-P-3): the amount is reserved, no money has moved. Published in
 * the transfer's transaction for the audit trail (FR-A-1); not sent to Kafka, because nothing was posted. Approval
 * publishes {@link TransferCompleted}. IDs and amount only: no personal data, not even the customer's note.
 */
public record TransferHeld(UUID transferId, UUID senderWalletId, UUID receiverWalletId, Money amount) {

    public TransferHeld {
        Objects.requireNonNull(transferId, "transferId");
        Objects.requireNonNull(senderWalletId, "senderWalletId");
        Objects.requireNonNull(receiverWalletId, "receiverWalletId");
        Objects.requireNonNull(amount, "amount");
    }
}
