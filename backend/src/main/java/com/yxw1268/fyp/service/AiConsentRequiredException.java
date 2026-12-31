package com.yxw1268.fyp.service;

/** Something needs the AI model and the user has not agreed to their data being sent to it. */
public class AiConsentRequiredException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public AiConsentRequiredException() {
        super("This needs AI processing, which is off. It can be turned on in OnyxFit under Me > Health and privacy.");
    }
}
