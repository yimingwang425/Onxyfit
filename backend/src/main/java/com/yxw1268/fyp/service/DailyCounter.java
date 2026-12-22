package com.yxw1268.fyp.service;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;

/** Counts per user and UTC day, in memory: a restart forgets them, which is fine for a safety net. */
public class DailyCounter {

    private final Map<String, Integer> counts = new HashMap<>();
    private LocalDate day;

    /** Count one more, and say whether it is within the limit. */
    public boolean allows(String login, String kind, int limit) {
        return allows(login, kind, limit, LocalDate.now(ZoneOffset.UTC));
    }

    public synchronized boolean allows(String login, String kind, int limit, LocalDate today) {
        turnTo(today);
        return counts.merge(kind + ":" + login, 1, Integer::sum) <= limit;
    }

    /** How many were counted today. */
    public synchronized int used(String login, String kind) {
        turnTo(LocalDate.now(ZoneOffset.UTC));
        return counts.getOrDefault(kind + ":" + login, 0);
    }

    private void turnTo(LocalDate today) {
        if (!today.equals(day)) {
            counts.clear();
            day = today;
        }
    }
}
