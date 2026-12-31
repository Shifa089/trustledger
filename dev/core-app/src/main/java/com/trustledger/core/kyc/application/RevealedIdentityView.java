package com.trustledger.core.kyc.application;

import com.trustledger.core.kyc.domain.KycCase;
import com.trustledger.core.shared.masking.Masking;
import java.time.LocalDate;

/** Name, date of birth and PAN in clear, for the officer who compares them with the documents. Never log or cache. */
public record RevealedIdentityView(String fullName, LocalDate dateOfBirth, String pan) {

    static RevealedIdentityView of(KycCase minCase) {
        return new RevealedIdentityView(minCase.getFullName(), minCase.getDateOfBirth(), minCase.getPan());
    }

    @Override
    public String toString() {
        return "RevealedIdentityView[" + Masking.FULLY_MASKED + "]";
    }
}
