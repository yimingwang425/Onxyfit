package com.yxw1268.fyp.service;

import com.yxw1268.fyp.domain.UserProfile;
import java.util.Optional;

/**
 * Proof that a user agreed to their data being sent to the AI model provider. Every method of
 * {@link MlServiceClient} that reaches a model takes one, and this is the only place to get one, so a
 * call that forgot to ask does not compile.
 */
public final class AiConsent {

    private static final AiConsent GIVEN = new AiConsent();

    private AiConsent() {}

    public static Optional<AiConsent> of(UserProfile profile) {
        return profile != null && profile.getAiConsentAt() != null ? Optional.of(GIVEN) : Optional.empty();
    }

    /** @throws AiConsentRequiredException when the user has not agreed, or has withdrawn it */
    public static AiConsent require(UserProfile profile) {
        return of(profile).orElseThrow(AiConsentRequiredException::new);
    }
}
