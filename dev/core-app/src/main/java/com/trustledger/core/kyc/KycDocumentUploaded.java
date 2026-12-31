package com.trustledger.core.kyc;

import java.util.Objects;
import java.util.UUID;

/**
 * A customer added a document to their KYC case (FR-KYC-2). Published in the transaction that records it, for the audit
 * trail (FR-A-1). Never the storage key or anything from the file itself.
 *
 * @param documentType the document type's name, such as {@code PAN_CARD}
 */
public record KycDocumentUploaded(UUID documentId, UUID caseId, String documentType) {

    public KycDocumentUploaded {
        Objects.requireNonNull(documentId, "documentId");
        Objects.requireNonNull(caseId, "caseId");
        Objects.requireNonNull(documentType, "documentType");
    }
}
