package com.yxw1268.fyp.service.squad;

import com.yxw1268.fyp.domain.Squad;
import com.yxw1268.fyp.domain.UserProfile;
import com.yxw1268.fyp.domain.WorkoutSet;
import com.yxw1268.fyp.repository.CoachNoteRepository;
import com.yxw1268.fyp.repository.WorkoutSetRepository;
import com.yxw1268.fyp.service.FoodLogService;
import com.yxw1268.fyp.service.TrainingService;
import com.yxw1268.fyp.service.TrainingService.DayView;
import com.yxw1268.fyp.service.TrainingService.ExerciseView;
import com.yxw1268.fyp.service.plan.Lang;
import com.yxw1268.fyp.service.training.ExerciseLibrary;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * What is true about the user's training today, for the squad to talk about. The partners get the training
 * only; what is under "dossier" is for the coach agent, who may look at it but is held to not saying it in
 * the group. Notes about anything but injuries, time and preferences are not sent at all.
 */
@Component
public class SquadFacts {

    private static final int LOOK_BACK_DAYS = 42;
    private static final Set<String> COACH_MAY_READ = Set.of("INJURY", "SCHEDULE", "PREFERENCE");

    private final TrainingService training;
    private final WorkoutSetRepository sets;
    private final FoodLogService food;
    private final CoachNoteRepository notes;

    public SquadFacts(TrainingService training, WorkoutSetRepository sets, FoodLogService food, CoachNoteRepository notes) {
        this.training = training;
        this.sets = sets;
        this.food = food;
        this.notes = notes;
    }

    public static ZonedDateTime local(Squad squad, Instant now) {
        try {
            return now.atZone(ZoneId.of(squad.getZone()));
        } catch (RuntimeException e) {
            return now.atZone(ZoneId.of("UTC"));
        }
    }

    @Transactional(readOnly = true)
    public Map<String, Object> of(Squad squad, UserProfile profile, ZonedDateTime local) {
        LocalDate date = local.toLocalDate();
        Lang lang = Lang.of(profile.getLocale());
        DayView today = training.day(profile, date);
        boolean lb = "lb".equals(today.unit());
        List<WorkoutSet> recent = sets.findByProfileIdAndLogDateBetweenOrderByLogDateAscIdAsc(profile.getId(), date.minusDays(LOOK_BACK_DAYS), date);
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("lang", lang == Lang.ZH ? "zh" : "en");
        facts.put("when", lang.day(local.getDayOfWeek().getValue() % 7) + " " + String.format("%02d:%02d", local.getHour(), local.getMinute()));
        facts.put("today", today.training() ? session(today, lang, lb, null) : null);
        facts.put("next", next(profile, date, lang, lb));
        facts.put("history", history(recent, date, lang, lb));
        long together = sessions(profile, squad, local.toInstant());
        facts.put("season", together == 0 ? "小队刚成立，还没一起练过" : "小队成立后用户练了 " + together + " 次");
        facts.put("seed", squad.getId() + "-" + date);
        if (date.equals(squad.getQuietDate())) {
            facts.put("mood", "quiet");
        } else if (today.adjust() != null && today.adjust().minutes() != null) {
            facts.put("mood", "short");
        }
        facts.put("logs", logs(today, recent, date, lang, lb));
        facts.put("dossier", dossier(profile, date));
        return facts;
    }

    /** On how many days the user has trained since the squad was formed. */
    long sessions(UserProfile profile, Squad squad, Instant until) {
        LocalDate since = local(squad, squad.getCreatedAt()).toLocalDate();
        return sets
            .findByProfileIdAndLogDateBetweenOrderByLogDateAscIdAsc(profile.getId(), since, local(squad, until).toLocalDate())
            .stream()
            .map(WorkoutSet::getLogDate)
            .distinct()
            .count();
    }

    private static Map<String, Object> session(DayView day, Lang lang, boolean lb, String when) {
        Map<String, Object> s = new LinkedHashMap<>();
        if (when != null) s.put("when", when);
        s.put("session", lang.session(day.session()));
        s.put("done", day.completed());
        s.put(
            "exercises",
            day
                .exercises()
                .stream()
                .filter(ExerciseView::planned)
                .map(e -> {
                    Map<String, Object> x = new LinkedHashMap<>();
                    x.put("name", name(e, lang));
                    x.put("sets", e.sets());
                    x.put("reps", e.seconds() == null ? Objects.requireNonNullElse(e.reps(), e.low()) : null);
                    x.put("weight", weight(e.weightKg(), lang, lb));
                    return x;
                })
                .toList()
        );
        return s;
    }

    private Map<String, Object> next(UserProfile profile, LocalDate date, Lang lang, boolean lb) {
        for (int d = 1; d <= 6; d++) {
            DayView day = training.day(profile, date.plusDays(d));
            if (day.training()) return session(day, lang, lb, lang.day(day.day()));
        }
        return null;
    }

    /** Today's sets by exercise, each with the last time it was done. */
    private static List<Map<String, Object>> logs(DayView today, List<WorkoutSet> recent, LocalDate date, Lang lang, boolean lb) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (ExerciseView e : today.exercises()) {
            List<TrainingService.SetView> done = e.done().stream().filter(s -> s.reps() != null).toList();
            if (done.isEmpty()) continue;
            Map<String, Object> log = entry(done.stream().map(TrainingService.SetView::weightKg).toList(), done.stream().map(TrainingService.SetView::reps).toList(), lang, lb);
            log.put("name", name(e, lang));
            log.put("target", e.reps() == null ? e.low() : e.reps());
            TreeMap<LocalDate, List<WorkoutSet>> before = recent
                .stream()
                .filter(s -> s.getLogDate().isBefore(date) && s.getExerciseId().equals(e.id()) && s.getReps() != null)
                .collect(Collectors.groupingBy(WorkoutSet::getLogDate, TreeMap::new, Collectors.toList()));
            if (!before.isEmpty()) {
                List<WorkoutSet> last = before.lastEntry().getValue();
                log.put("last", entry(last.stream().map(SquadFacts::kg).toList(), last.stream().map(WorkoutSet::getReps).toList(), lang, lb));
            }
            out.add(log);
        }
        return out;
    }

    private static Map<String, Object> entry(List<Double> kgs, List<Integer> reps, Lang lang, boolean lb) {
        Double kg = kgs.stream().filter(Objects::nonNull).max(Double::compare).orElse(null);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("weight", weight(kg, lang, lb));
        m.put("kg", kg);
        m.put("reps", reps);
        return m;
    }

    private List<Map<String, Object>> history(List<WorkoutSet> recent, LocalDate date, Lang lang, boolean lb) {
        Map<String, List<WorkoutSet>> byDayAndExercise = recent
            .stream()
            .filter(s -> s.getLogDate().isBefore(date) && s.getReps() != null)
            .collect(Collectors.groupingBy(s -> s.getLogDate() + "|" + s.getExerciseId(), TreeMap::new, Collectors.toList()));
        List<Map<String, Object>> out = new ArrayList<>();
        byDayAndExercise.forEach((key, day) -> {
            Map<String, Object> e = entry(day.stream().map(SquadFacts::kg).toList(), day.stream().map(WorkoutSet::getReps).toList(), lang, lb);
            long ago = day.get(0).getLogDate().until(date, ChronoUnit.DAYS);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("when", ago + " 天前，" + lang.day(day.get(0).getLogDate().getDayOfWeek().getValue() % 7));
            row.put("exercise", exercise(day.get(0).getExerciseId(), lang));
            row.put("用户", e.get("weight") + " " + e.get("reps") + "次");
            out.add(row);
        });
        return out.subList(Math.max(0, out.size() - 12), out.size());
    }

    private Map<String, Object> dossier(UserProfile profile, LocalDate date) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("profile", "目标 " + profile.getGoal() + "，每周练 " + training.setupOf(profile).days() + " 天");
        double protein = 0;
        double target = 0;
        int days = 0;
        for (int i = 1; i <= 3; i++) {
            FoodLogService.Day day = food.day(profile, date.minusDays(i));
            if (day.target() == null || day.entries().size() < 2) continue;
            protein += day.eaten().proteinG();
            target += day.target().proteinG();
            days++;
        }
        d.put("food", days == 0 ? "最近没有完整的饮食记录" : "最近 " + days + " 天蛋白质平均吃到目标的 " + Math.round(100 * protein / Math.max(1, target)) + "%");
        d.put(
            "recovery",
            notes
                .findCurrent(profile.getId(), Instant.now())
                .stream()
                .filter(n -> COACH_MAY_READ.contains(n.getCategory()))
                .map(n -> n.getContent())
                .toList()
        );
        return d;
    }

    private static String exercise(String id, Lang lang) {
        return ExerciseLibrary.find(id).map(e -> e.name().getOrDefault(lang == Lang.ZH ? "zh" : "en", id)).orElse(id);
    }

    private static Double kg(WorkoutSet s) {
        return s.getWeightKg();
    }

    private static String name(ExerciseView e, Lang lang) {
        return e.name().getOrDefault(lang == Lang.ZH ? "zh" : "en", e.id());
    }

    private static String weight(Double kg, Lang lang, boolean lb) {
        if (kg == null || kg == 0) return lang.pick("bodyweight", "自重");
        double v = lb ? Math.round(kg / 0.45359237 * 2) / 2.0 : Math.round(kg * 10) / 10.0;
        String n = v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v);
        return n + (lb ? lang.pick(" lb", "磅") : lang.pick(" kg", "公斤"));
    }
}
