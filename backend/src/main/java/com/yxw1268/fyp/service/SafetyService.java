package com.yxw1268.fyp.service;

import com.yxw1268.fyp.domain.UserProfile;
import com.yxw1268.fyp.repository.UserProfileRepository;
import com.yxw1268.fyp.service.plan.SafeGoal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** The health notice, the terms of use, and the two consents: to us using health data, and to AI processing. */
@Service
@Transactional
public class SafetyService {

    /**
     * @param noticeAt when the health notice was read, null if never
     * @param care the plan must not cut calories
     * @param privacyVersion the privacy policy under which the user agreed to us using their health data, null if not
     * @param termsVersion the terms of use the user agreed to, null if none
     * @param aiConsentAt when the user agreed to AI processing, null if not
     * @param weightLossOff why losing weight is off (age, care, underweight), or null
     */
    public record Safety(Instant noticeAt, boolean care, String privacyVersion, String termsVersion, Instant aiConsentAt, String weightLossOff) {}

    private final UserProfileRepository profiles;

    public SafetyService(UserProfileRepository profiles) {
        this.profiles = profiles;
    }

    /** Empty for a user with no profile yet. */
    @Transactional(readOnly = true)
    public Optional<Safety> get(String login) {
        return profiles.findOneByUserLogin(login).map(SafetyService::view);
    }

    /**
     * @param care the user's answer to the health notice, which also records that they read it; null leaves it
     * @param aiConsent agree (true) or withdraw (false); null leaves it
     * @param healthConsent the privacy policy version agreed to; null leaves it. Withdrawing is deleting the account.
     * @param terms the version of the terms of use agreed to; null leaves it
     */
    public Safety update(String login, Boolean care, Boolean aiConsent, String healthConsent, String terms) {
        UserProfile profile = profiles
            .findOneByUserLogin(login)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "Set up your profile first."));
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        if (care != null) {
            profile.setCareMode(care);
            profile.setHealthNoticeAt(now);
        }
        recordHealthConsent(profile, healthConsent);
        profile.getUser().acceptTerms(terms);
        if (aiConsent != null) {
            if (!aiConsent) {
                profile.setAiConsentAt(null);
            } else if (profile.getAiConsentAt() == null) {
                profile.setAiConsentAt(now);
            }
        }
        return view(profiles.save(profile));
    }

    /** Keeps the date of the first agreement to a version. */
    static void recordHealthConsent(UserProfile profile, String version) {
        if (version == null || version.isBlank() || version.equals(profile.getPrivacyVersion())) return;
        profile.setPrivacyVersion(version);
        profile.setHealthConsentAt(Instant.now().truncatedTo(ChronoUnit.SECONDS));
    }

    private static Safety view(UserProfile profile) {
        SafeGoal.Held held = SafeGoal.of(profile).held();
        return new Safety(
            profile.getHealthNoticeAt(),
            Boolean.TRUE.equals(profile.getCareMode()),
            profile.getPrivacyVersion(),
            profile.getUser().getTermsVersion(),
            profile.getAiConsentAt(),
            held == null ? null : held.name()
        );
    }
}
