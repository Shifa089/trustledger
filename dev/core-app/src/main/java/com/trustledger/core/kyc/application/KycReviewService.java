package com.trustledger.core.kyc.application;

import com.trustledger.core.kyc.KycIdentityRevealed;
import com.trustledger.core.kyc.KycLevel;
import com.trustledger.core.kyc.KycLevelUpgraded;
import com.trustledger.core.kyc.domain.DocumentStorage.PresignedLink;
import com.trustledger.core.kyc.domain.DocumentStorage;
import com.trustledger.core.kyc.domain.DocumentType;
import com.trustledger.core.kyc.domain.KycCase;
import com.trustledger.core.kyc.domain.KycCaseRepository;
import com.trustledger.core.kyc.domain.KycDocument;
import com.trustledger.core.kyc.domain.KycDocumentRepository;
import com.trustledger.core.kyc.domain.KycStatus;
import com.trustledger.core.shared.ErrorCode;
import com.trustledger.core.shared.TrustLedgerException;
import com.trustledger.core.shared.paging.PagingProperties;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Compliance review of full KYC (FR-KYC-3, FR-KYC-4): the queue, the maker step (verify), the checker step
 * (approve, by a different officer) and rejection with a reason. The state rules live in {@link KycCase};
 * this service adds what needs other data: the required documents and the event.
 * <p>
 * Decisions lock the case row ({@code FOR UPDATE}): two officers acting at once are serialised, and the
 * second sees the first one's result (for example 409 when the case is already approved).
 */
@Service
public class KycReviewService {

    private static final Logger log = LoggerFactory.getLogger(KycReviewService.class);

    private final KycCaseRepository cases;
    private final KycDocumentRepository documents;
    private final DocumentStorage storage;
    private final KycDocumentProperties properties;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final PagingProperties paging;

    public KycReviewService(KycCaseRepository cases, KycDocumentRepository documents, DocumentStorage storage,
            KycDocumentProperties properties, ApplicationEventPublisher events, Clock clock,
            PagingProperties paging) {
        this.cases = cases;
        this.documents = documents;
        this.storage = storage;
        this.properties = properties;
        this.events = events;
        this.clock = clock;
        this.paging = paging;
    }

    /**
     * FULL cases in one status, oldest first (first in, first reviewed). A missing size uses the default.
     *
     * @param filter only cases with (or still without) every required document; {@code null} for all
     */
    @Transactional(readOnly = true)
    public KycQueuePage queue(KycStatus status, DocumentsFilter filter, int page, Integer requestedSize) {
        int size = paging.checkedSize(page, requestedSize);
        PageRequest pageable = PageRequest.of(page, size, Sort.by("createdAt").ascending().and(Sort.by("id")));
        Set<DocumentType> required = properties.requiredTypeSet();
        Page<KycCase> result = switch (filter) {
            case null -> cases.findByLevelAndStatus(KycLevel.FULL, status, pageable);
            case COMPLETE -> cases.findWithAllDocuments(KycLevel.FULL, status, required, required.size(), pageable);
            case WAITING -> cases.findMissingDocuments(KycLevel.FULL, status, required, required.size(), pageable);
        };
        List<UUID> ids = result.getContent().stream().map(KycCase::getId).toList();
        Map<UUID, List<KycDocument>> byCase = ids.isEmpty() ? Map.of()
                : documents.findByCaseIdIn(ids).stream().collect(Collectors.groupingBy(KycDocument::getCaseId));
        List<KycQueueItem> items = result.getContent().stream()
                .map(c -> {
                    List<KycDocument> uploaded = byCase.getOrDefault(c.getId(), List.of());
                    return KycQueueItem.of(c, uploaded, missing(uploaded));
                })
                .toList();
        return new KycQueuePage(items, page, size, result.getTotalElements(), result.getTotalPages());
    }

    @Transactional(readOnly = true)
    public KycReviewCaseView detail(UUID caseId) {
        KycCase kycCase = cases.findById(caseId).orElseThrow(KycReviewService::notFound);
        return view(kycCase);
    }

    /** Maker step: SUBMITTED -> VERIFIED, only with every required document type uploaded. */
    @Transactional
    public KycReviewCaseView verify(UUID caseId, UUID officerId) {
        KycCase kycCase = lock(caseId);
        if (kycCase.getLevel() == KycLevel.FULL && kycCase.getStatus() == KycStatus.SUBMITTED) {
            requireDocuments(kycCase);
        }
        kycCase.verify(officerId, clock.instant());
        cases.saveAndFlush(kycCase);
        log.info("KYC case {} verified by officer {}", caseId, officerId);
        return view(kycCase);
    }

    /** Checker step: VERIFIED -> APPROVED by a different officer; publishes {@link KycLevelUpgraded}(FULL). */
    @Transactional
    public KycReviewCaseView approve(UUID caseId, UUID officerId) {
        KycCase kycCase = lock(caseId);
        kycCase.approve(officerId, clock.instant());
        // Flush before publishing: if the database refuses (maker-checker check), no event goes out.
        cases.saveAndFlush(kycCase);
        events.publishEvent(new KycLevelUpgraded(kycCase.getUserId(), KycLevel.FULL));
        log.info("KYC case {} approved by officer {}", caseId, officerId);
        return view(kycCase);
    }

    @Transactional
    public KycReviewCaseView reject(UUID caseId, UUID officerId, String reason) {
        KycCase kycCase = lock(caseId);
        kycCase.reject(officerId, reason, clock.instant());
        cases.saveAndFlush(kycCase);
        log.info("KYC case {} rejected by officer {}", caseId, officerId); // the reason may quote personal data
        return view(kycCase);
    }

    /**
     * The customer's name, date of birth and PAN in clear, so the officer can compare them with the documents. Only
     * while the case waits for a decision: afterwards nobody needs them. The audit row is written in this transaction
     * ({@link KycIdentityRevealed}): if it can't be written, nothing is returned. The values are never logged.
     */
    @Transactional
    public RevealedIdentityView reveal(UUID caseId, UUID officerId) {
        KycCase kycCase = cases.findById(caseId).orElseThrow(KycReviewService::notFound);
        if (kycCase.getStatus() != KycStatus.SUBMITTED && kycCase.getStatus() != KycStatus.VERIFIED) {
            throw new TrustLedgerException(ErrorCode.INVALID_STATE_TRANSITION,
                    "Identity details can be revealed only while the case is under review.");
        }
        KycCase minCase = identityCase(kycCase.getUserId()).orElseThrow(() -> new TrustLedgerException(
                ErrorCode.NOT_FOUND, "No identity details are stored for this customer."));
        events.publishEvent(new KycIdentityRevealed(caseId, kycCase.getUserId()));
        log.info("Identity details of KYC case {} revealed to officer {}", caseId, officerId);
        return RevealedIdentityView.of(minCase);
    }

    /**
     * A presigned download link, valid for {@code view-link-ttl} (5 minutes). Signing is a local computation,
     * no call to S3. Every access is logged with the officer; it becomes an audit event in M10.
     */
    @Transactional(readOnly = true)
    public DocumentLinkView documentLink(UUID caseId, UUID documentId, UUID officerId) {
        KycDocument document = documents.findByIdAndCaseId(documentId, caseId)
                .orElseThrow(() -> new TrustLedgerException(ErrorCode.NOT_FOUND, "KYC document not found."));
        PresignedLink link = storage.presignGet(document.getS3Key(), document.getContentType(),
                properties.viewLinkTtl());
        log.info("KYC document {} of case {} opened by officer {}", documentId, caseId, officerId);
        return new DocumentLinkView(link.url(), link.expiresAt());
    }

    private void requireDocuments(KycCase kycCase) {
        List<DocumentType> missing = missing(documents.findByCaseIdOrderByCreatedAtAsc(kycCase.getId()));
        if (!missing.isEmpty()) {
            throw new TrustLedgerException(ErrorCode.KYC_DOCUMENTS_MISSING,
                    "Required documents missing: " + missing + ".");
        }
    }

    /** The required document types not uploaded yet, in enum order. */
    private List<DocumentType> missing(List<KycDocument> uploaded) {
        Set<DocumentType> missing = properties.requiredTypeSet();
        uploaded.forEach(d -> missing.remove(d.getType()));
        return List.copyOf(missing);
    }

    /** The approved MIN case with identity details; seeded demo users have a case without them. */
    private Optional<KycCase> identityCase(UUID userId) {
        return cases.findFirstByUserIdAndLevelAndStatus(userId, KycLevel.MIN, KycStatus.APPROVED)
                .filter(c -> c.getPan() != null);
    }

    private KycCase lock(UUID caseId) {
        return cases.lockById(caseId).orElseThrow(KycReviewService::notFound);
    }

    private KycReviewCaseView view(KycCase kycCase) {
        List<KycDocument> uploaded = documents.findByCaseIdOrderByCreatedAtAsc(kycCase.getId());
        return KycReviewCaseView.of(kycCase,
                identityCase(kycCase.getUserId()).map(MaskedIdentityView::of).orElse(null), uploaded, missing(uploaded));
    }

    private static TrustLedgerException notFound() {
        return new TrustLedgerException(ErrorCode.NOT_FOUND, "KYC case not found.");
    }
}
