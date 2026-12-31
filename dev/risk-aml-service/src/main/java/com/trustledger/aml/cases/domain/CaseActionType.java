package com.trustledger.aml.cases.domain;

/** What an officer did to a case; the {@code action} of {@code AmlCaseActionV1}. */
public enum CaseActionType {
    ASSIGNED,
    CLOSED_FALSE_POSITIVE,
    ESCALATED,
    STR_DOWNLOADED
}
