package com.trustledger.aml.cases.domain;

import java.util.List;
import java.util.UUID;

/** Port for {@code aml.case_actions}: insert and read. Sending is the job of {@link PendingCaseActions}. */
public interface CaseActionRepository {

    CaseAction save(CaseAction action);

    List<CaseAction> findByCaseIdOrderByOccurredAtAscIdAsc(UUID caseId);
}
