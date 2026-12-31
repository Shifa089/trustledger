package com.trustledger.aml.cases.infrastructure;

import com.trustledger.aml.cases.domain.CaseAction;
import com.trustledger.aml.cases.domain.CaseActionRepository;
import java.util.UUID;
import org.springframework.data.repository.Repository;

/** Spring Data implementation of {@link CaseActionRepository}; the bare {@link Repository}, so no delete. */
public interface JpaCaseActionRepository extends Repository<CaseAction, UUID>, CaseActionRepository {
}
