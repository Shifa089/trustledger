package com.trustledger.core.kyc.application;

import com.trustledger.core.kyc.domain.KycCase;
import com.trustledger.core.shared.masking.Masking;

/**
 * Who the customer said they are at minimum KYC, masked (FR-PR-1): enough to see that there is something to compare
 * with the documents. The clear values need {@link KycReviewService#reveal}.
 */
public record MaskedIdentityView(String fullName, String dateOfBirth, String pan) {

    static MaskedIdentityView of(KycCase minCase) {
        return new MaskedIdentityView(Masking.name(minCase.getFullName()), Masking.FULLY_MASKED,
                Masking.pan(minCase.getPan()));
    }
}
