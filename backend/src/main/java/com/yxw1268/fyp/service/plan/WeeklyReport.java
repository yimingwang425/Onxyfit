package com.yxw1268.fyp.service.plan;

import com.yxw1268.fyp.domain.enumeration.Goal;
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
        return compose(week, changes, thisWeek, lang, null, BodySignals.NONE, 0);
    }

    /**
     * As above, adding what strength and food say: that muscle is being kept while weight comes
     * off, and how the protein eaten compares with the target.
     *
     * @param goal the user's goal, or null
     * @param weightKg body weight, for protein per kg; 0 leaves the protein line out
     */
    public static String compose(
        WeekSummary week,
        List<String> changes,
        PlanTargets thisWeek,
        Lang lang,
        Goal goal,
        BodySignals signals,
        double weightKg
    ) {
        String report = base(week, changes, thisWeek, lang);
        StringBuilder more = new StringBuilder();
        Double trend = week.weightTrendKgPerWeek();
        if (goal == Goal.LOSE && trend != null && trend < -0.1 && signals.strengthHolding()) {
            append(
                more,
                lang.pick(
                    "Weight is coming off while your main lifts hold or rise: you are keeping your muscle.",
                    "体重在下降，主项力量保持住或还在涨：说明肌肉在保住。"
                )
            );
        }
        if (signals.waistChangeCm() != null) {
            double w = signals.waistChangeCm();
            append(
                more,
                Math.abs(w) < BodySignals.WAIST_CHANGE_CM
                    ? lang.pick("Your waist has held steady over four weeks.", "四周来腰围基本没变。")
                    : lang.format("Your waist is %+.1f cm over four weeks.", "四周腰围 %+.1f cm。", w)
            );
        }
        if (signals.proteinPerKg() != null && weightKg > 0) {
            double target = Math.round(thisWeek.proteinG() / weightKg * 10) / 10.0;
            append(
                more,
                signals.proteinPerKg() < target - 0.2
                    ? lang.format(
                        "On the %d days you logged food, protein averaged %.1f g per kg against a target of %.1f: it's the part of eating that keeps muscle.",
                        "记录饮食的 %d 天里，蛋白质平均每公斤体重 %.1f g，目标是 %.1f g：这是保住肌肉最关键的一项。",
                        signals.proteinDays(),
                        signals.proteinPerKg(),
                        target
                    )
                    : lang.format(
                        "On the %d days you logged food, protein averaged %.1f g per kg: on target.",
                        "记录饮食的 %d 天里，蛋白质平均每公斤体重 %.1f g：达标。",
                        signals.proteinDays(),
                        signals.proteinPerKg()
                    )
            );
        }
        if (more.length() == 0) {
            return report;
        }
        // the closing "this week" sentence stays last
        StringBuilder out = new StringBuilder(report);
        String closing = lastSentence(report, lang);
        out.setLength(report.length() - closing.length());
        String head = out.toString().stripTrailing();
        StringBuilder joined = new StringBuilder(head);
        append(joined, more.toString());
        append(joined, closing);
        return joined.toString();
    }

    private static String lastSentence(String report, Lang lang) {
        String marker = lang.pick("This week:", "本周：");
        int i = report.lastIndexOf(marker);
        return i >= 0 ? report.substring(i) : "";
    }

    private static String base(WeekSummary week, List<String> changes, PlanTargets thisWeek, Lang lang) {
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
