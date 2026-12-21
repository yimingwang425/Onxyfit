package com.yxw1268.fyp.service.billing;

/** A Pro feature asked for by an account without Pro; answered with 402 and the feature's name. */
public class ProRequiredException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String feature;

    public ProRequiredException(String feature) {
        super("Pro required: " + feature);
        this.feature = feature;
    }

    public String getFeature() {
        return feature;
    }
}
