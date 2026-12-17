package com.yxw1268.fyp.service.plan;

import java.util.Locale;

/**
 * The language the server writes user-facing text in: the one the user's app runs in, saved on
 * their profile. Everything that is not Chinese is written in English.
 */
public enum Lang {
    EN,
    ZH;

    /** The language for a saved locale such as "zh", "zh-CN" or "en-GB"; null means English. */
    public static Lang of(String locale) {
        return locale != null && locale.toLowerCase(Locale.ROOT).startsWith("zh") ? ZH : EN;
    }

    /** The English or the Chinese text. */
    public String pick(String en, String zh) {
        return this == ZH ? zh : en;
    }

    /** The English or the Chinese template, formatted with the same arguments. */
    public String format(String en, String zh, Object... args) {
        return String.format(Locale.ROOT, pick(en, zh), args);
    }
}
