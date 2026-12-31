package com.trustledger.core.kyc.application;

/** Queue filter: does the case have every required document type yet? Without them it can't be verified. */
public enum DocumentsFilter {
    COMPLETE,
    WAITING
}
