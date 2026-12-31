package com.yxw1268.fyp.service.training;

import static org.assertj.core.api.Assertions.assertThat;

import com.yxw1268.fyp.service.training.ProgramBuilder.Planned;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ProgramBuilderTest {

    private static final List<String> EQUIPMENT = List.of("barbell", "rack", "bench", "dumbbells", "kettlebell", "cable", "machine", "pullup_bar", "band");
    private static final Set<String> PATTERNS = Set.of(
        "squat", "hinge", "lunge", "glute", "hamstring", "quad", "calf", "h_push", "v_push", "h_pull", "v_pull",
        "biceps", "triceps", "lateral_delt", "rear_delt", "core"
    );
    private static final Set<String> LOWER = Set.of("squat", "hinge", "lunge", "glute", "hamstring", "quad");
    private static final Set<String> PUSH = Set.of("h_push", "v_push");
    private static final Set<String> PULL = Set.of("h_pull", "v_pull", "rear_delt");

    private static TrainingSetup setup(Set<String> equipment, int days, int minutes, int level, Set<String> injuries) {
        return new TrainingSetup(days, minutes, equipment, level, injuries, Map.of(), true, 75, 30, false);
    }

    @Test
    void theLibraryIsCompleteInBothLanguages() {
        assertThat(ExerciseLibrary.all()).hasSizeGreaterThan(60);
        for (Exercise e : ExerciseLibrary.all()) {
            assertThat(e.name().get("en")).as(e.id()).isNotBlank();
            assertThat(e.name().get("zh")).as(e.id()).isNotBlank();
            assertThat(e.cues().get("en")).as(e.id()).isNotBlank();
            assertThat(e.cues().get("zh")).as(e.id()).isNotBlank();
            assertThat(PATTERNS).as(e.id()).contains(e.pattern());
            assertThat(ExerciseLibrary.EQUIPMENT).as(e.id()).containsAll(e.equipment());
            assertThat(ExerciseLibrary.JOINTS).as(e.id()).containsAll(e.joints());
            assertThat(e.level()).as(e.id()).isBetween(1, 3);
            assertThat(e.load()).as(e.id()).isIn(Exercise.WEIGHT, Exercise.REPS, Exercise.TIME);
            if (e.weighted()) {
                assertThat(e.start()).as(e.id() + " needs a starting load").isPositive();
            }
            if (e.timed()) {
                assertThat(e.seconds()).as(e.id()).hasSize(2);
            }
            if (e.harder() != null) {
                Exercise harder = ExerciseLibrary.get(e.harder());
                assertThat(harder.pattern()).as(e.id()).isEqualTo(e.pattern());
                assertThat(e.equipment()).as(e.id() + ": the harder one needs nothing more").containsAll(harder.equipment());
                assertThat(harder.level()).as(e.id()).isGreaterThanOrEqualTo(e.level());
            }
        }
    }

    /**
     * Every combination of equipment (all 512), training days, time, experience and sore joints
     * gets a week in which every session has at least two exercises, all of them ones the user has
     * the equipment for, is at the level for and that spare the sore joint, none twice in a session,
     * and fits the time unless already cut to the minimum.
     */
    @Test
    void everySetupGetsAValidWeek() {
        List<Set<String>> injuryCases = List.of(Set.of(), Set.of("knee"), Set.of("shoulder"), Set.of("lower_back"), Set.of("knee", "lower_back", "shoulder", "wrist", "elbow"));
        int weeks = 0;
        for (int mask = 0; mask < 1 << EQUIPMENT.size(); mask++) {
            Set<String> equipment = new HashSet<>();
            for (int i = 0; i < EQUIPMENT.size(); i++) {
                if ((mask & (1 << i)) != 0) equipment.add(EQUIPMENT.get(i));
            }
            for (int days = 2; days <= 6; days++) {
                for (int minutes : new int[] { 20, 45, 75 }) {
                    for (int level = 1; level <= 3; level++) {
                        for (Set<String> injuries : injuryCases) {
                            TrainingSetup s = setup(equipment, days, minutes, level, injuries);
                            String[] schedule = ProgramBuilder.schedule(days);
                            assertThat(java.util.Arrays.stream(schedule).filter(d -> !d.equals(ProgramBuilder.REST)).count()).isEqualTo(days);
                            for (int day = 0; day < 7; day++) {
                                if (schedule[day].equals(ProgramBuilder.REST)) continue;
                                List<Planned> session = ProgramBuilder.session(schedule[day], ProgramBuilder.occurrence(schedule, day), s, 0.5);
                                String what = equipment + " " + days + "d " + minutes + "min L" + level + " " + injuries + " " + schedule[day];
                                assertThat(session).as(what).hasSizeGreaterThanOrEqualTo(2);
                                Set<String> ids = new HashSet<>();
                                for (Planned p : session) {
                                    assertThat(s.canDo(p.exercise())).as(what + " " + p.exercise().id()).isTrue();
                                    assertThat(p.exercise().level()).as(what + " " + p.exercise().id()).isLessThanOrEqualTo(level);
                                    assertThat(ids.add(p.exercise().id())).as(what + " repeats " + p.exercise().id()).isTrue();
                                    assertThat(p.sets()).isBetween(2, 4);
                                    assertThat(p.low()).isLessThanOrEqualTo(p.high());
                                }
                                boolean atMinimum = session.size() == 2 && session.stream().allMatch(p -> p.sets() == 2);
                                assertThat(ProgramBuilder.seconds(session) <= minutes * 60 || atMinimum).as(what + " takes " + ProgramBuilder.minutes(session) + " min").isTrue();
                            }
                            weeks++;
                        }
                    }
                }
            }
        }
        assertThat(weeks).isEqualTo(512 * 5 * 3 * 3 * 5);
    }

    /** With time to train and nothing sore, a week works the lower body, pushing and pulling, whatever the equipment. */
    @Test
    void aWeekCoversTheWholeBody() {
        List<Set<String>> equipments = List.of(ExerciseLibrary.GYM, Set.of("dumbbells", "bench"), Set.of("dumbbells"), Set.of(), Set.of("band"), Set.of("pullup_bar"), Set.of("kettlebell"));
        for (Set<String> equipment : equipments) {
            for (int days = 2; days <= 6; days++) {
                for (int level = 1; level <= 3; level++) {
                    TrainingSetup s = setup(equipment, days, 60, level, Set.of());
                    String[] schedule = ProgramBuilder.schedule(days);
                    Set<String> patterns = new HashSet<>();
                    for (int day = 0; day < 7; day++) {
                        if (schedule[day].equals(ProgramBuilder.REST)) continue;
                        ProgramBuilder.session(schedule[day], ProgramBuilder.occurrence(schedule, day), s, 0.5).forEach(p -> patterns.add(p.exercise().pattern()));
                    }
                    String what = equipment + " " + days + "d L" + level + " " + patterns;
                    assertThat(patterns).as(what).containsAnyElementsOf(LOWER).containsAnyElementsOf(PUSH).containsAnyElementsOf(PULL);
                }
            }
        }
    }

    @Test
    void aGymUserGetsBarbellLiftsOnceExperiencedAndMachinesAsABeginner() {
        List<Planned> beginner = ProgramBuilder.session("FullBody", 0, setup(ExerciseLibrary.GYM, 3, 60, 1, Set.of()), 0.5);
        List<Planned> experienced = ProgramBuilder.session("FullBody", 0, setup(ExerciseLibrary.GYM, 3, 60, 2, Set.of()), 0.5);
        assertThat(beginner.get(0).exercise().id()).isEqualTo("leg_press");
        assertThat(experienced.get(0).exercise().id()).isEqualTo("back_squat");
        assertThat(experienced.get(1).exercise().id()).isEqualTo("bench_press");
    }

    @Test
    void theTwoUpperSessionsOfAWeekDiffer() {
        TrainingSetup s = setup(ExerciseLibrary.GYM, 4, 60, 2, Set.of());
        List<String> a = ProgramBuilder.session("Upper", 0, s, 0.5).stream().map(p -> p.exercise().id()).toList();
        List<String> b = ProgramBuilder.session("Upper", 1, s, 0.5).stream().map(p -> p.exercise().id()).toList();
        assertThat(a).isNotEqualTo(b);
        assertThat(a.get(0)).isNotEqualTo(b.get(0));
    }

    @Test
    void aSoreKneeTakesOutSquatsAndLunges() {
        TrainingSetup s = setup(ExerciseLibrary.GYM, 4, 60, 2, Set.of("knee"));
        List<Planned> lower = ProgramBuilder.session("Lower", 0, s, 0.5);
        assertThat(lower).isNotEmpty();
        assertThat(lower).allSatisfy(p -> assertThat(p.exercise().joints()).doesNotContain("knee"));
        assertThat(lower.get(0).exercise().pattern()).isIn("glute", "hinge");
    }

    @Test
    void aSwapIsKeptWhenTheUserCanDoIt() {
        TrainingSetup home = setup(Set.of("dumbbells", "bench"), 3, 60, 2, Set.of());
        assertThat(ProgramBuilder.session("FullBody", 0, home, 0.5).get(1).exercise().id()).isEqualTo("db_bench_press");

        List<Planned> swapped = ProgramBuilder.session("FullBody", 0, home.withSwaps(Map.of("db_bench_press", "push_up")), 0.5);
        assertThat(swapped.get(1).exercise().id()).isEqualTo("push_up");

        // a swap to something they can't do (no barbell) is ignored
        List<Planned> impossible = ProgramBuilder.session("FullBody", 0, home.withSwaps(Map.of("db_bench_press", "bench_press")), 0.5);
        assertThat(impossible.get(1).exercise().id()).isEqualTo("db_bench_press");
    }

    @Test
    void lessTimeMeansFewerAccessoriesFirst() {
        TrainingSetup s = setup(ExerciseLibrary.GYM, 4, 75, 2, Set.of());
        List<Planned> full = ProgramBuilder.session("Upper", 0, s, 0.5);
        List<Planned> short20 = ProgramBuilder.session("Upper", 0, s.withMinutes(20), 0.5);
        assertThat(short20.size()).isLessThan(full.size());
        assertThat(short20.get(0).exercise().id()).isEqualTo(full.get(0).exercise().id());
        assertThat(short20).noneMatch(p -> p.role() == ProgramBuilder.Role.ACCESSORY);
        assertThat(ProgramBuilder.minutes(short20)).isLessThanOrEqualTo(20);
    }

    @Test
    void aCalorieDeficitMeansFewerSetsThanASurplus() {
        TrainingSetup s = setup(ExerciseLibrary.GYM, 3, 90, 2, Set.of());
        int deficit = ProgramBuilder.session("FullBody", 0, s, 0.2).stream().mapToInt(Planned::sets).sum();
        int surplus = ProgramBuilder.session("FullBody", 0, s, 0.75).stream().mapToInt(Planned::sets).sum();
        assertThat(deficit).isLessThan(surplus);
    }

    @Test
    void alternativesTrainTheSamePatternWithWhatTheUserHas() {
        TrainingSetup home = setup(Set.of("dumbbells"), 3, 60, 1, Set.of());
        List<String> ids = new ArrayList<>(ProgramBuilder.alternatives(ExerciseLibrary.get("db_standing_press"), home).stream().map(Exercise::id).toList());
        assertThat(ids).isNotEmpty().doesNotContain("ohp", "machine_shoulder_press", "db_standing_press");
        assertThat(ids).allSatisfy(id -> assertThat(ExerciseLibrary.get(id).pattern()).isEqualTo("v_push"));
    }

    // ------------------------------------------------------------------ one day adjusted

    @Test
    void aSoreKneeTodayLeavesOutEverythingThatLoadsTheKnee() {
        TrainingSetup gym = setup(ExerciseLibrary.GYM, 3, 60, 2, Set.of());
        TrainingSetup today = gym.forDay(new DayOverride(null, "knee", null));
        List<Planned> planned = ProgramBuilder.session("FullBody", 0, today, 0.5);
        assertThat(planned).hasSizeGreaterThanOrEqualTo(2);
        assertThat(planned).allSatisfy(p -> assertThat(p.exercise().joints()).as(p.exercise().id()).doesNotContain("knee"));
        assertThat(gym.injuries()).as("the setup itself is unchanged").isEmpty();
    }

    @Test
    void aTakenRackTodayMeansNoBarbellSquat() {
        TrainingSetup gym = setup(ExerciseLibrary.GYM, 3, 60, 2, Set.of());
        TrainingSetup today = gym.forDay(new DayOverride(null, null, List.of("rack")));
        List<Planned> planned = ProgramBuilder.session("FullBody", 0, today, 0.5);
        assertThat(planned).allSatisfy(p -> assertThat(p.exercise().equipment()).as(p.exercise().id()).doesNotContain("rack"));
        assertThat(planned.stream().map(p -> p.exercise().pattern())).as("still a lower-body session").anyMatch(LOWER::contains);
    }

    @Test
    void lessTimeTodayGivesAShorterSessionButNeverMoreThanPlanned() {
        TrainingSetup gym = setup(ExerciseLibrary.GYM, 3, 60, 2, Set.of());
        int planned = ProgramBuilder.minutes(ProgramBuilder.session("FullBody", 0, gym, 0.5));
        int shorter = ProgramBuilder.minutes(ProgramBuilder.session("FullBody", 0, gym.forDay(new DayOverride(25, null, null)), 0.5));
        assertThat(shorter).isLessThan(planned).isLessThanOrEqualTo(30);
        assertThat(gym.forDay(new DayOverride(120, null, null)).minutes()).isEqualTo(60);
    }

    @Test
    void adjustmentsAddUpNewValuesWinAndTakenEquipmentAccumulates() {
        DayOverride first = new DayOverride(30, "knee", List.of("rack"));
        DayOverride both = first.plus(new DayOverride(null, "shoulder", List.of("bench", "rack")));
        assertThat(both.minutes()).isEqualTo(30);
        assertThat(both.avoid()).isEqualTo("shoulder");
        assertThat(both.unavailable()).containsExactly("rack", "bench");
        assertThat(new DayOverride(null, null, null).isEmpty()).isTrue();
    }
}
