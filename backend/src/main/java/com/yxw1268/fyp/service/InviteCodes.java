package com.yxw1268.fyp.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Who may register while the app is only for people we know: whoever has one of the codes in INVITE_CODES (separated by
 * commas). Nothing set: anybody may. Upper and lower case, spaces and dashes do not matter, as people type these on a phone.
 */
@Component
public class InviteCodes {

    /** Shorter ones could be found by trying, so they do not count. */
    static final int MIN_LENGTH = 8;

    private static final Logger LOG = LoggerFactory.getLogger(InviteCodes.class);

    private final boolean required;
    private final List<String> codes;

    public InviteCodes(@Value("${app.registration.invite-codes:}") String setting) {
        List<String> given = Arrays.stream(setting.split("[,，]")).map(InviteCodes::plain).filter(c -> !c.isEmpty()).toList();
        codes = given.stream().filter(c -> c.length() >= MIN_LENGTH).toList();
        // a setting that is no good closes the door, it does not open it
        required = !setting.isBlank();
        if (codes.size() < given.size() || (required && codes.isEmpty())) {
            LOG.warn("INVITE_CODES: {} usable, {} too short (at least {} letters or digits)", codes.size(), given.size() - codes.size(), MIN_LENGTH);
        }
    }

    public boolean required() {
        return required;
    }

    public boolean admits(String code) {
        if (!required) {
            return true;
        }
        byte[] typed = plain(code).getBytes(StandardCharsets.UTF_8);
        boolean found = false;
        for (String known : codes) {
            found |= MessageDigest.isEqual(known.getBytes(StandardCharsets.UTF_8), typed);
        }
        return found;
    }

    private static String plain(String code) {
        return code == null ? "" : code.replaceAll("[\\s\\-_]", "").toLowerCase(Locale.ROOT);
    }
}
