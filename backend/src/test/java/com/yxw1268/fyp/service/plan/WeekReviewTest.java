package com.yxw1268.fyp.service.plan;

import static org.assertj.core.api.Assertions.assertThat;

import com.yxw1268.fyp.domain.enumeration.Goal;
import com.yxw1268.fyp.service.plan.WeekReview.Day;
import com.yxw1268.fyp.service.plan.WeekReview.Finding;
import com.yxw1268.fyp.service.plan.WeekReview.Focus;
import com.yxw1268.fyp.service.plan.WeekReview.Input;
import com.yxw1268.fyp.service.plan.WeekReview.Result;
import com.yxw1268.fyp.service.plan.WeekReview.Slope;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;

class WeekReviewTest {

    /** A Saturday: the last day of the week reviewed. */
    static final LocalDate SAT = LocalDate.of(2026, 12, 19);
    private static final BodySignals HOLDING = new BodySignals(3, 0, 0, null, 0);

    private static Slope scale(Double change) {
        return change == null ? null : new Slope(change, 0.05);
    }

    private static Input input(Goal goal, Double change) {
        return new Input(goal, false, 80, change, scale(change), change == null ? 3 : 0, HOLDING, 3);
    }

    /** Six weeks of training on Monday, Wednesday and Friday, eating 2000 kcal of 2000 and 150 g of 150. */
    private static List<Day> days(UnaryOperator<Day> change) {
        List<Day> days = new ArrayList<>();
        for (int back = WeekReview.PATTERN_DAYS - 1; back >= 0; back--) {
            LocalDate date = SAT.minusDays(back);
            int dow = date.getDayOfWeek().getValue();
            boolean training = dow == 1 || dow == 3 || dow == 5;
            days.add(change.apply(new Day(date, training, training, 2000, 150, 2000.0, 150.0, null, false)));
        }
        return days;
    }

    private static Day eating(Day d, double kcal, double protein) {
        return new Day(d.date(), d.planned(), d.trained(), d.targetKcal(), d.targetProteinG(), kcal, protein, d.weightKg(), d.waist());
    }

    private static Day unlogged(Day d) {
        return new Day(d.date(), d.planned(), d.trained(), d.targetKcal(), d.targetProteinG(), null, null, d.weightKg(), d.waist());
    }

    private static Day trained(Day d, boolean trained) {
        return new Day(d.date(), d.planned(), trained, d.targetKcal(), d.targetProteinG(), d.loggedKcal(), d.loggedProteinG(), d.weightKg(), d.waist());
    }

    private static Result review(Input in, UnaryOperator<Day> change) {
        return WeekReview.of(in, days(change), SAT, null);
    }

    private static List<String> codes(Result r) {
        return r.findings().stream().map(Finding::code).toList();
    }

    @Test
    void theVerdictFollowsTheGoal() {
        assertThat(WeekReview.verdict(input(Goal.LOSE, null))).isEqualTo(WeekReview.EARLY);
        assertThat(WeekReview.verdict(input(Goal.LOSE, -0.4))).isEqualTo(WeekReview.WORKING);
        assertThat(WeekReview.verdict(input(Goal.LOSE, -0.9))).isEqualTo(WeekReview.FAST);
        assertThat(WeekReview.verdict(input(Goal.LOSE, -0.05))).isEqualTo(WeekReview.STALLED);
        assertThat(WeekReview.verdict(input(Goal.LOSE, 0.3))).isEqualTo(WeekReview.AWAY);
        assertThat(WeekReview.verdict(input(Goal.GAIN, 0.3))).isEqualTo(WeekReview.WORKING);
        assertThat(WeekReview.verdict(input(Goal.GAIN, 0.5))).isEqualTo(WeekReview.FAST);
        assertThat(WeekReview.verdict(input(Goal.GAIN, 0.0))).isEqualTo(WeekReview.STALLED);
        assertThat(WeekReview.verdict(input(Goal.MAINTAIN, 0.2))).isEqualTo(WeekReview.STEADY);
        assertThat(WeekReview.verdict(input(Goal.MAINTAIN, -0.4))).isEqualTo(WeekReview.DRIFTING);
    }

    @Test
    void aTrendTheScaleDoesNotBearOutIsNoVerdict() {
        assertThat(WeekReview.verdict(new Input(Goal.LOSE, false, 80, -0.3, new Slope(0.1, 0.2), 0, HOLDING, 3))).isEqualTo(WeekReview.UNSURE);
        assertThat(WeekReview.verdict(new Input(Goal.LOSE, false, 80, 0.0, new Slope(0.0, 0.5), 0, HOLDING, 3))).isEqualTo(WeekReview.UNSURE);
        assertThat(WeekReview.verdict(new Input(Goal.LOSE, false, 80, -0.3, new Slope(-0.4, 0.2), 0, HOLDING, 3))).isEqualTo(WeekReview.WORKING);
    }

    @Test
    void theSlopeComesWithHowFarOffItMayBe() {
        List<LogEntry> logs = new ArrayList<>();
        for (int back = 27; back >= 0; back -= 3) {
            logs.add(new LogEntry(SAT.minusDays(back), 80 + 0.1 * back / 7 * 5 + (back % 2 == 0 ? 0.5 : -0.5), false));
        }
        Slope s = WeekReview.slope(logs, SAT);
        assertThat(s.kgPerWeek()).isBetween(-0.7, -0.3);
        assertThat(s.sdKg()).isBetween(0.1, 0.2);
        assertThat(WeekReview.slope(logs.subList(0, 4), SAT)).isNull();
    }

    @Test
    void aStillScaleWithASmallerWaistAndHoldingLiftsIsWorking() {
        Input in = new Input(Goal.LOSE, false, 80, 0.0, scale(0.0), 0, HOLDING.withWaist(-1.5), 3);
        assertThat(WeekReview.verdict(in)).isEqualTo(WeekReview.RECOMP);
        Input weaker = new Input(Goal.LOSE, false, 80, 0.0, scale(0.0), 0, new BodySignals(3, 2, 0, null, 0, -1.5), 3);
        assertThat(WeekReview.verdict(weaker)).isEqualTo(WeekReview.STALLED);
    }

    @Test
    void aStallIsPutDownToTheEatingOrToThePlan() {
        Input stalled = input(Goal.LOSE, 0.0);
        assertThat(review(stalled, d -> d).cause()).isEqualTo(WeekReview.PLAN_OFF);
        assertThat(review(stalled, d -> eating(d, 2300, 150)).cause()).isEqualTo(WeekReview.ATE_OVER);
        assertThat(review(stalled, WeekReviewTest::unlogged).cause()).isEqualTo(WeekReview.UNLOGGED);
        assertThat(review(input(Goal.LOSE, -0.4), d -> d).cause()).isNull();
        // losing too fast is the other way round
        assertThat(review(input(Goal.LOSE, -1.2), d -> eating(d, 1700, 150)).cause()).isEqualTo(WeekReview.ATE_UNDER);
        assertThat(review(input(Goal.LOSE, -1.2), d -> eating(d, 2300, 150)).cause()).isEqualTo(WeekReview.PLAN_OFF);
        assertThat(review(input(Goal.GAIN, 0.0), d -> eating(d, 1700, 150)).cause()).isEqualTo(WeekReview.ATE_UNDER);
        assertThat(review(input(Goal.MAINTAIN, 0.5), d -> eating(d, 2300, 150)).cause()).isEqualTo(WeekReview.ATE_OVER);
        assertThat(review(input(Goal.MAINTAIN, -0.5), d -> eating(d, 1700, 150)).cause()).isEqualTo(WeekReview.ATE_UNDER);
    }

    @Test
    void weekendsOverTargetAreFoundAndPutFirstWhenTheyExplainTheStall() {
        UnaryOperator<Day> weekends = d -> eating(d, d.weekend() ? 2700 + 40 * (d.date().getDayOfMonth() % 3) : 1980 + 20 * (d.date().getDayOfMonth() % 3), 150);
        Result r = review(input(Goal.LOSE, 0.0), weekends);
        assertThat(r.cause()).isEqualTo(WeekReview.ATE_OVER);
        assertThat(codes(r)).contains("weekend_over");
        assertThat(r.options().get(0)).isEqualTo(new Focus(WeekReview.WEEKEND, 1));
        // gaining, a big weekend is no problem
        assertThat(codes(review(input(Goal.GAIN, 0.3), weekends))).doesNotContain("weekend_over", "weekend_under");
    }

    @Test
    void aWeekdayMissedTimeAfterTimeIsFoundUnlessItWasMadeUp() {
        UnaryOperator<Day> noFridays = d -> d.index() == 5 ? trained(d, d.date().equals(SAT.minusDays(1))) : d;
        Finding f = review(input(Goal.LOSE, -0.4), noFridays).findings().stream().filter(x -> x.code().equals("missed_weekday")).findFirst().orElseThrow();
        assertThat(f.params()).containsEntry("day", 5).containsEntry("planned", 6).containsEntry("otherPlanned", 12).containsEntry("otherDone", 12);
        assertThat(codes(review(input(Goal.LOSE, -0.4), d -> d.index() == 5 ? trained(d, false) : d.index() == 6 ? trained(d, true) : d))).doesNotContain(
            "missed_weekday"
        );
        // missing everything is no pattern
        assertThat(codes(review(input(Goal.LOSE, -0.4), d -> trained(d, false)))).doesNotContain("missed_weekday");
    }

    @Test
    void eatingTooLittleComesBeforeAnythingElse() {
        Result r = review(input(Goal.LOSE, -0.4), d -> trained(eating(d, 1500, 100), false));
        assertThat(codes(r)).contains("ate_little", "protein_low");
        assertThat(r.options()).extracting(Focus::kind).containsExactly(WeekReview.EAT_ENOUGH, WeekReview.SESSIONS, WeekReview.PROTEIN);
    }

    @Test
    void theNextStepIsOneMoreThanLastWeekAndSmallerAfterAMiss() {
        UnaryOperator<Day> onlyMondays = d -> trained(d, d.index() == 1);
        assertThat(review(input(Goal.LOSE, -0.4), onlyMondays).options().get(0)).isEqualTo(new Focus(WeekReview.SESSIONS, 2));
        Result missed = WeekReview.of(input(Goal.LOSE, null), days(d -> d), SAT, new Focus(WeekReview.WEIGH, 3));
        assertThat(missed.last().met()).isFalse();
        assertThat(missed.options()).contains(new Focus(WeekReview.WEIGH, 1));
        Result met = WeekReview.of(input(Goal.LOSE, -0.4), days(d -> d), SAT, new Focus(WeekReview.SESSIONS, 3));
        assertThat(met.last().met()).isTrue();
        assertThat(met.options().get(0)).isEqualTo(new Focus(WeekReview.SESSIONS, 3));
    }

    @Test
    void nothingAboutLimitingFoodOrTheScaleForThoseItCouldHarm() {
        for (Double change : new Double[] { null, 0.5, -0.5 }) {
            Input gentle = new Input(Goal.MAINTAIN, true, 60, change, scale(change), 3, HOLDING.withWaist(-2.0), 3);
            Result r = review(gentle, d -> eating(d, d.weekend() ? 2900 : 2100, 90));
            assertThat(r.options()).extracting(Focus::kind).doesNotContain(WeekReview.WEEKEND, WeekReview.ON_TARGET, WeekReview.WEIGH, WeekReview.WAIST);
            assertThat(codes(r)).doesNotContain("weekend_over", "waist_down");
        }
    }

    @Test
    void anEmptyWeekHasNoNumbersToCompareWith() {
        Result r = WeekReview.of(new Input(Goal.LOSE, false, 80, null, null, 6, BodySignals.NONE, 3), List.of(), SAT, null);
        assertThat(r.verdict()).isEqualTo(WeekReview.EARLY);
        assertThat(r.before()).isNull();
        assertThat(r.week().avgKcal()).isNull();
        assertThat(r.findings()).isEmpty();
        assertThat(r.options()).isNotEmpty();
    }

    @Test
    void fishersTestOnAKnownTable() {
        // 3 of 4 marked in a draw of 4 out of 8: (4*4 + 1) / 70
        assertThat(WeekReview.atLeast(3, 4, 4, 8)).isEqualTo(17 / 70.0, org.assertj.core.api.Assertions.within(1e-9));
    }
}
