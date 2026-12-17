package com.yxw1268.fyp.service.plan;

import java.util.Locale;
import java.util.Map;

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

    private static final String[] DAYS_EN = { "Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday" };
    private static final String[] DAYS_ZH = { "周日", "周一", "周二", "周三", "周四", "周五", "周六" };
    private static final Map<String, String> SLOTS_ZH = Map.of("breakfast", "早餐", "lunch", "午餐", "dinner", "晚餐", "snack", "加餐");
    private static final Map<String, String> SESSIONS_ZH = Map.of(
        "FullBody",
        "全身",
        "Upper",
        "上肢",
        "Lower",
        "下肢",
        "Push",
        "推",
        "Pull",
        "拉",
        "Legs",
        "腿",
        "Rest",
        "休息"
    );

    /** A weekday by index, 0 = Sunday: "Monday" or "周一". */
    public String day(int index) {
        return (this == ZH ? DAYS_ZH : DAYS_EN)[index];
    }

    /** A meal slot such as "lunch": "lunch" or "午餐". */
    public String slot(String slot) {
        return this == ZH ? SLOTS_ZH.getOrDefault(slot, slot) : slot;
    }

    /** A training session such as "FullBody": "Full body" or "全身". */
    public String session(String session) {
        if (this == ZH) {
            return SESSIONS_ZH.getOrDefault(session, session);
        }
        return "FullBody".equals(session) ? "Full body" : session;
    }
}
