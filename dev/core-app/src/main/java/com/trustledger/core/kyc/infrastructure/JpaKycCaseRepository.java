package com.trustledger.core.kyc.infrastructure;

import com.trustledger.core.kyc.KycLevel;
import com.trustledger.core.kyc.domain.DocumentType;
import com.trustledger.core.kyc.domain.KycCase;
import com.trustledger.core.kyc.domain.KycCaseRepository;
import com.trustledger.core.kyc.domain.KycStatus;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data implementation of {@link KycCaseRepository}: derived queries on the indexed columns. */
public interface JpaKycCaseRepository extends JpaRepository<KycCase, UUID>, KycCaseRepository {

    /** How many of the wanted types the case has; two uploads of one type count once. */
    String DOCUMENT_TYPES_PRESENT =
            "(select count(distinct d.type) from KycDocument d where d.caseId = c.id and d.type in :types)";

    @Override
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from KycCase c where c.id = :id")
    Optional<KycCase> lockById(@Param("id") UUID id);

    @Override
    @Query("select c from KycCase c where c.level = :level and c.status = :status and "
            + DOCUMENT_TYPES_PRESENT + " = :typeCount")
    Page<KycCase> findWithAllDocuments(@Param("level") KycLevel level, @Param("status") KycStatus status,
            @Param("types") Collection<DocumentType> types, @Param("typeCount") long typeCount, Pageable pageable);

    @Override
    @Query("select c from KycCase c where c.level = :level and c.status = :status and "
            + DOCUMENT_TYPES_PRESENT + " < :typeCount")
    Page<KycCase> findMissingDocuments(@Param("level") KycLevel level, @Param("status") KycStatus status,
            @Param("types") Collection<DocumentType> types, @Param("typeCount") long typeCount, Pageable pageable);
}
