package com.yxw1268.fyp.service.plan;

import java.util.List;

/**
 * Writes the short weekly report shown to the user: what they did last week, what it changed,
 * and what this week looks like. Every number comes straight from the plan and the logs.
 */
public final class WeeklyReport {

    private WeeklyReport() {}

    /**
     * @param changes the explanations of what adaptation changed this week, possibly empty
     */
    public static String compose(WeekSummary week, List<String> changes, PlanTargets thisWeek) {
        return compose(week, changes, thisWeek, Lang.EN);
    }

    /** As above, written in the given language; the changes are expected in that language already. */
    public static String compose(WeekSummary week, List<String> changes, PlanTargets thisWeek, Lang lang) {
        StringBuilder report = new StringBuilder();
        // A change can also come from something the summary doesn't count, like how the user felt
        boolean checkedIn = week.sessionsCompleted() > 0 || week.weighIns() > 0 || !changes.isEmpty();

        if (!checkedIn) {
            report.append(
                lang.pick(
                    "No check-ins last week, so there was nothing new to learn from. Log your weight and workouts and your plan will adapt to you.",
                    "上周没有打卡，计划没有新信息可以参考。记录体重和训练，计划就会根据你调整。"
                )
            );
        } else {
            if (week.sessionsCompleted() > 0) {
                report.append(
                    lang.format(
                        "Last week you completed %d of %d planned workouts.",
                        "上周计划 %2$d 次训练，你完成了 %1$d 次。",
                        week.sessionsCompleted(),
                        week.sessionsPlanned()
                    )
                );
            }
            if (week.weightTrendKgPerWeek() != null) {
                double trend = week.weightTrendKgPerWeek();
                if (Math.abs(trend) < 0.05) {
                    append(report, lang.pick("Your weight is holding steady.", "体重保持平稳。"));
                } else {
                    append(
                        report,
                        trend < 0
                            ? lang.format("Your weight is trending down about %.1f kg a week.", "体重每周下降约 %.1f kg。", -trend)
                            : lang.format("Your weight is trending up about %.1f kg a week.", "体重每周上升约 %.1f kg。", trend)
                    );
                }
            } else if (week.weighIns() > 0) {
                append(
                    report,
                    lang.pick(
                        "Keep logging your weight a few times a week: once there is enough to see a trend, your calories will adapt to it.",
                        "每周记几次体重：数据够看出趋势后，热量目标会跟着调整。"
                    )
                );
            }

            if (changes.isEmpty()) {
                append(report, lang.pick("Your plan carries on unchanged.", "计划保持不变。"));
            } else {
                changes.forEach(change -> append(report, change));
            }
        }

        append(
            report,
            lang.format(
                "This week: about %d kcal a day and %d workouts.",
                "本周：每天约 %d kcal，训练 %d 次。",
                thisWeek.caloriesKcal(),
                thisWeek.details().sessionsPerWeek()
            )
        );
        return report.toString();
    }

    private static void append(StringBuilder report, String sentence) {
        // Chinese sentences end in a full-width stop and need no space between them.
        if (report.length() > 0 && report.charAt(report.length() - 1) != '。') {
            report.append(' ');
        }
        report.append(sentence);
    }
}
