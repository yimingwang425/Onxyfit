package com.yxw1268.fyp.service.squad;

import static org.assertj.core.api.Assertions.assertThat;

import com.yxw1268.fyp.domain.Squad;
import com.yxw1268.fyp.service.squad.SquadReach.Days;
import com.yxw1268.fyp.service.squad.SquadReach.Written;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The promise about how often the squad writes first, one rule at a time. */
class SquadReachTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final LocalDate DAY = LocalDate.of(2026, 12, 29);
    private static final Days TRAINS = new Days(true, false, false, false, false);
    private static final Days RESTS = new Days(false, false, true, false, false);
    private static final Written NOTHING = new Written(0, 0);

    private static ZonedDateTime at(int hour) {
        return DAY.atTime(hour, 5).atZone(ZONE);
    }

    private static Squad squad() {
        Squad s = new Squad();
        s.setId(7L);
        s.setPartners("milo,kai");
        s.setZone(ZONE.getId());
        s.setProactive(true);
        s.setTrainHour(19);
        s.setCreatedAt(at(12).minusDays(10).toInstant());
        s.setSeenAt(at(8).minusDays(1).toInstant());
        return s;
    }

    @Test
    void onlyBetweenNineAndNineOnTheirClock() {
        Squad s = squad();
        for (int h = 0; h < 24; h++) assertThat(SquadReach.mayWrite(s, at(h))).as("at %d", h).isEqualTo(h >= 9 && h < 21);
    }

    @Test
    void notWhenTurnedOffAskedForQuietOrAlreadyDoneToday() {
        Squad off = squad();
        off.setProactive(false);
        Squad quiet = squad();
        quiet.setQuietDate(DAY);
        Squad done = squad();
        done.setReachDate(DAY);
        Squad away = squad();
        away.setAway(true);
        Squad born = squad();
        born.setCreatedAt(at(9).toInstant());
        for (Squad s : new Squad[] { off, quiet, done, away, born }) assertThat(SquadReach.mayWrite(s, at(12))).isFalse();
        quiet.setQuietDate(DAY.minusDays(1));
        assertThat(SquadReach.mayWrite(quiet, at(12))).isTrue();
    }

    @Test
    void anHourBeforeTrainingAndNeverOnceTheyStarted() {
        assertThat(SquadReach.kind(squad(), at(18), TRAINS, NOTHING)).isEqualTo("soon");
        assertThat(SquadReach.kind(squad(), at(17), TRAINS, NOTHING)).isNull();
        assertThat(SquadReach.kind(squad(), at(19), TRAINS, NOTHING)).isNull();
        assertThat(SquadReach.kind(squad(), at(18), new Days(false, true, false, false, false), NOTHING)).isNull();
        Squad noHour = squad();
        noHour.setTrainHour(null);
        for (int h = 9; h < 21; h++) assertThat(SquadReach.kind(noHour, at(h), TRAINS, NOTHING)).isNull();
    }

    @Test
    void threeAWeekAndFewerWhenNobodyAnswers() {
        assertThat(SquadReach.kind(squad(), at(18), TRAINS, new Written(2, 0))).isEqualTo("soon");
        assertThat(SquadReach.kind(squad(), at(18), TRAINS, new Written(3, 0))).isNull();
        assertThat(SquadReach.kind(squad(), at(18), TRAINS, new Written(1, 1))).isEqualTo("soon");
        assertThat(SquadReach.kind(squad(), at(18), TRAINS, new Written(1, 2))).isNull();
        assertThat(SquadReach.kind(squad(), at(18), TRAINS, new Written(0, 2))).isEqualTo("soon");
        assertThat(SquadReach.kind(squad(), at(18), TRAINS, new Written(0, 3))).isNull();
    }

    @Test
    void aMissedDayIsForTheCoachOnceAndNotTwiceInARow() {
        Days missed = new Days(false, false, true, true, false);
        assertThat(SquadReach.kind(squad(), at(10), missed, NOTHING)).isEqualTo("missed");
        assertThat(SquadReach.kind(squad(), at(9), missed, NOTHING)).isNotEqualTo("missed");
        assertThat(SquadReach.kind(squad(), at(10), new Days(false, false, true, true, true), NOTHING)).isNotEqualTo("missed");
        Squad told = squad();
        told.setMissedDate(DAY.minusDays(1));
        assertThat(SquadReach.kind(told, at(10), missed, NOTHING)).isNotEqualTo("missed");
        Squad muted = squad();
        muted.setMuted("coach");
        assertThat(SquadReach.kind(muted, at(10), missed, NOTHING)).isNotEqualTo("missed");
    }

    @Test
    void someRestDaysAtChangingHours() {
        int days = 0;
        Set<Integer> hours = new HashSet<>();
        for (int d = 0; d < 300; d++) {
            Squad s = squad();
            int times = 0;
            for (int h = 9; h < 21; h++) {
                ZonedDateTime local = at(h).plusDays(d);
                s.setSeenAt(local.minusHours(20).toInstant());
                if ("rest".equals(SquadReach.kind(s, local, RESTS, NOTHING))) {
                    times++;
                    hours.add(h);
                }
            }
            assertThat(times).isLessThanOrEqualTo(1);
            days += times;
        }
        assertThat(days).isBetween(60, 140);
        assertThat(hours).hasSizeGreaterThan(3).allMatch(h -> h >= 12 && h <= 18);
    }

    @Test
    void aUserWhoStoppedComingGetsOneMessageAndNothingInBetween() {
        Squad s = squad();
        s.setSeenAt(at(18).minus(Duration.ofDays(4)).toInstant());
        assertThat(SquadReach.kind(s, at(18), TRAINS, NOTHING)).isNull();
        s.setSeenAt(at(18).minus(Duration.ofDays(8)).toInstant());
        assertThat(SquadReach.kind(s, at(18), TRAINS, new Written(3, 5))).isEqualTo("away");
        s.setMuted("milo,kai");
        assertThat(SquadReach.kind(s, at(18), TRAINS, NOTHING)).isNull();
    }
}
