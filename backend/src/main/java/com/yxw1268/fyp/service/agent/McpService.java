package com.yxw1268.fyp.service.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yxw1268.fyp.domain.UserProfile;
import com.yxw1268.fyp.domain.WorkoutSet;
import com.yxw1268.fyp.repository.UserProfileRepository;
import com.yxw1268.fyp.repository.WorkoutSetRepository;
import com.yxw1268.fyp.service.AiConsentRequiredException;
import com.yxw1268.fyp.service.DailyCounter;
import com.yxw1268.fyp.service.TrainingService;
import com.yxw1268.fyp.service.billing.BillingService;
import com.yxw1268.fyp.service.coach.CoachService;
import com.yxw1268.fyp.service.coach.CoachTools;
import com.yxw1268.fyp.service.training.Exercise;
import com.yxw1268.fyp.service.training.ExerciseLibrary;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * OnyxFit as an MCP server: a general assistant (Claude, ChatGPT, Cursor...) reads and changes the
 * user's plan with the same tools the in-app coach uses, so the same validation, the same
 * confirm-before-changing rule and the same undo apply. The assistant's own model does the
 * talking; numbers and decisions still come from the plan engine.
 *
 * <p>Stateless Streamable HTTP: every JSON-RPC request gets a JSON response, no session, no
 * server-sent events. Arguments are taken the way people say them ("yesterday", "Friday", 150 lb,
 * 斤) and put in the form the coach tools take.
 */
@Service
public class McpService {

    private static final Logger LOG = LoggerFactory.getLogger(McpService.class);

    public static final String LATEST_PROTOCOL = "2025-06-18";
    static final List<String> PROTOCOLS = List.of("2025-06-18", "2025-03-26", "2024-11-05");

    static final double LB = 0.45359237;
    static final double JIN = 0.5;
    static final double INCH = 2.54;
    static final int MAX_SETS_PER_CALL = 10;
    /** Per user and UTC day: an assistant in a loop must not run up load or the model bill. */
    static final int MAX_CALLS_PER_DAY = 500;
    static final int MAX_MODEL_CALLS_PER_DAY = 40;
    /** The tools that make our own model work. */
    private static final Set<String> MODEL_TOOLS = Set.of("log_food", "swap_meal");

    static final String INSTRUCTIONS = """
        OnyxFit holds the user's training and meal plan, their logs and what the plan engine has learned from them. \
        Use these tools for anything about their plan, meals, workouts, weight or progress, and quote the numbers the tools \
        return: never estimate calories, loads or targets yourself, and do not do your own sums on their data.
        - What they ate or drank: log_food with their own words and amounts; OnyxFit works out the nutrition.
        - Weight, waist, mood, a workout done or skipped: log_checkin. Sets they did: log_sets, then finish_workout once \
        the session is over (it returns next time's targets).
        - Changing a meal, the rest of today's portions, this week's or today's training, or food preferences returns a \
        proposal (awaitingConfirmation: true, with a changeId). Show the user what would change and call confirm_change only \
        after they agree; cancel_change if they don't. Never say a proposal is done before it is confirmed.
        - Logs are applied at once and can be undone for a day with undo_change and their changeId.
        - Chest pain, dizziness, fainting, sharp or worsening pain, illness, medication, pregnancy, eating disorders or very \
        low calories need a doctor: do not change the plan for them.
        - Some features are part of OnyxFit Pro; a tool says so when it is needed.""";

    private static final Set<String> COACH_TOOLS = Set.of(
        "get_today",
        "get_week_plan",
        "get_progress",
        "explain_plan",
        "get_meal",
        "log_checkin",
        "log_food",
        "remember",
        "forget",
        "swap_meal",
        "rebalance_today",
        "set_week_constraint",
        "adjust_today",
        "set_equipment",
        "update_preferences"
    );

    private final CoachTools coachTools;
    private final CoachService coachService;
    private final TrainingService trainingService;
    private final BillingService billingService;
    private final UserProfileRepository userProfileRepository;
    private final WorkoutSetRepository setRepository;
    private final ObjectMapper objectMapper;
    private final List<Map<String, Object>> tools = definitions();

    public McpService(
        CoachTools coachTools,
        CoachService coachService,
        TrainingService trainingService,
        BillingService billingService,
        UserProfileRepository userProfileRepository,
        WorkoutSetRepository setRepository,
        ObjectMapper objectMapper
    ) {
        this.coachTools = coachTools;
        this.coachService = coachService;
        this.trainingService = trainingService;
        this.billingService = billingService;
        this.userProfileRepository = userProfileRepository;
        this.setRepository = setRepository;
        this.objectMapper = objectMapper;
    }

    // ------------------------------------------------------------------ JSON-RPC

    /** The response to one JSON-RPC message, or empty for a notification (no id). */
    public Optional<Map<String, Object>> handle(JsonNode message, String login) {
        if (message == null || !message.isObject() || !message.path("method").isTextual()) {
            return Optional.of(error(null, -32600, "Invalid request: expected a JSON-RPC 2.0 request object."));
        }
        JsonNode idNode = message.get("id");
        if (idNode == null || idNode.isNull()) {
            // notifications/initialized and the like: nothing to answer
            return Optional.empty();
        }
        Object id = idNode.isNumber() ? idNode.numberValue() : idNode.asText();
        String method = message.path("method").asText();
        JsonNode params = message.path("params");
        return Optional.of(
            switch (method) {
                case "initialize" -> result(id, initialize(params));
                case "ping" -> result(id, Map.of());
                case "tools/list" -> result(id, Map.of("tools", tools));
                case "tools/call" -> result(id, call(params.path("name").asText(""), params.path("arguments"), login));
                default -> error(id, -32601, "Method not found: " + method);
            }
        );
    }

    private Map<String, Object> initialize(JsonNode params) {
        String asked = params.path("protocolVersion").asText("");
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("name", "onyxfit");
        info.put("title", "OnyxFit");
        info.put("version", "1.0.0");
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("protocolVersion", PROTOCOLS.contains(asked) ? asked : LATEST_PROTOCOL);
        r.put("capabilities", Map.of("tools", Map.of("listChanged", false)));
        r.put("serverInfo", info);
        r.put("instructions", INSTRUCTIONS);
        return r;
    }

    // ------------------------------------------------------------------ tools/call

    private final DailyCounter daily = new DailyCounter();

    Map<String, Object> call(String name, JsonNode argsNode, String login) {
        if (!daily.allows(login, "", MAX_CALLS_PER_DAY) || (MODEL_TOOLS.contains(name) && !daily.allows(login, "model", MAX_MODEL_CALLS_PER_DAY))) {
            return toolError("That's the limit of requests from assistants for today. The OnyxFit app itself still works.");
        }
        Map<String, Object> args = argsNode != null && argsNode.isObject() ? objectMapper.convertValue(argsNode, Map.class) : Map.of();
        Optional<UserProfile> profileOpt = userProfileRepository.findOneByUserLogin(login);
        if (profileOpt.isEmpty()) {
            return toolError("This account has no profile yet. Ask the user to finish setting up in the OnyxFit app first.");
        }
        UserProfile profile = profileOpt.orElseThrow();
        LocalDate today = today(args.get("localDate"));
        try {
            return switch (name) {
                case "get_profile" -> toolResult(profileView(profile, today), false);
                case "log_sets" -> logSets(login, profile, today, args);
                case "finish_workout" -> toolResult(trainingService.finish(login, today), false);
                case "confirm_change" -> change(args, id -> coachService.confirm(login, id));
                case "cancel_change" -> change(args, id -> coachService.decline(login, id));
                case "undo_change" -> change(args, id -> coachService.undo(login, id));
                default -> COACH_TOOLS.contains(name) ? coachTool(name, args, profile, login, today) : toolError("There is no tool called " + name + ".");
            };
        } catch (AiConsentRequiredException e) {
            return toolError(e.getMessage());
        } catch (ResponseStatusException e) {
            return toolError(e.getReason() == null ? "That could not be done." : e.getReason());
        } catch (RuntimeException e) {
            LOG.warn("MCP tool {} failed: {}", name, e.getMessage());
            return toolError("That did not work. Tell the user it could not be done right now.");
        }
    }

    private Map<String, Object> coachTool(String name, Map<String, Object> raw, UserProfile profile, String login, LocalDate today) {
        Map<String, Object> args;
        try {
            args = normalize(name, raw, today);
        } catch (IllegalArgumentException e) {
            return toolError(e.getMessage());
        }
        // the same line the app draws: sparing a sore joint is free, rebuilding the day is Pro
        boolean repair = "rebalance_today".equals(name) ||
        ("adjust_today".equals(name) && !Boolean.TRUE.equals(args.get("clear")) && (args.containsKey("minutes") || args.containsKey("unavailable")));
        if (repair && !billingService.isPro(login)) {
            return toolError(
                "Rebuilding the day is part of OnyxFit Pro, and this account is on the free plan. Tell the user they can upgrade in the " +
                "app (Me, OnyxFit Pro); sparing a sore joint (adjust_today with only avoid) stays free."
            );
        }
        CoachTools.Outcome outcome = coachTools.execute(name, args, profile, today, "mcp-" + UUID.randomUUID(), true);
        Map<String, Object> result = new LinkedHashMap<>(outcome.result());
        boolean isError = result.containsKey("error") && result.size() == 1;
        if (outcome.action() != null) {
            result.put("changeId", outcome.action().getId());
            if (Boolean.TRUE.equals(result.get("awaitingConfirmation"))) {
                result.put(
                    "next",
                    "Nothing has changed yet. Tell the user what would change, and call confirm_change with this changeId only if they agree."
                );
            } else {
                result.put("next", "Applied. undo_change with this changeId reverses it within a day.");
            }
        }
        return toolResult(result, isError);
    }

    private Map<String, Object> change(Map<String, Object> args, java.util.function.Function<Long, CoachService.ActionResult> op) {
        Object raw = args.get("changeId");
        Long id = raw instanceof Number n ? n.longValue() : raw instanceof String s && s.matches("\\d{1,18}") ? Long.parseLong(s) : null;
        if (id == null) {
            return toolError("changeId is the number a proposal or log returned.");
        }
        CoachService.ActionResult r = op.apply(id);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", r.ok());
        out.put("text", r.text());
        if (r.action() != null) {
            out.put("change", Map.of("id", r.action().id(), "status", r.action().status(), "title", r.action().title(), "lines", r.action().lines()));
        }
        return toolResult(out, !r.ok());
    }

    private Map<String, Object> profileView(UserProfile profile, LocalDate today) {
        Map<String, Object> context = coachTools.context(profile, today);
        Map<String, Object> out = new LinkedHashMap<>(context);
        out.remove("hasPlan");
        out.put("hasPlan", context.get("hasPlan"));
        return out;
    }

    // ------------------------------------------------------------------ log_sets

    private Map<String, Object> logSets(String login, UserProfile profile, LocalDate today, Map<String, Object> args) {
        LocalDate date;
        try {
            date = date(args.get("date"), today, 7);
        } catch (IllegalArgumentException e) {
            return toolError(e.getMessage());
        }
        Optional<Exercise> exercise = exercise(args.get("exercise"));
        if (exercise.isEmpty()) {
            return toolError("Unknown exercise. Use an exercise id from get_today, or its name as get_today shows it.");
        }
        Exercise e = exercise.orElseThrow();
        if (!(args.get("sets") instanceof List<?> sets) || sets.isEmpty() || sets.size() > MAX_SETS_PER_CALL) {
            return toolError("sets is a list of 1 to " + MAX_SETS_PER_CALL + " sets, each with reps (and weight) or seconds.");
        }
        int next = setRepository
            .findByProfileIdAndLogDateOrderByIdAsc(profile.getId(), date)
            .stream()
            .filter(s -> e.id().equals(s.getExerciseId()))
            .mapToInt(WorkoutSet::getSetIndex)
            .max()
            .orElse(-1) +
        1;
        List<Object> logged = new ArrayList<>();
        for (Object item : sets) {
            if (!(item instanceof Map<?, ?> set)) {
                return toolError("Each set is an object with reps, weight and weightUnit, or seconds.");
            }
            Double kg = null;
            if (set.get("weight") instanceof Number w) {
                kg = toKg(w.doubleValue(), set.get("weightUnit"));
            }
            Integer reps = set.get("reps") instanceof Number r ? r.intValue() : null;
            Integer seconds = set.get("seconds") instanceof Number s ? s.intValue() : null;
            logged.add(trainingService.logSet(login, new TrainingService.SetRequest(date, e.id(), next++, kg, reps, seconds)));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("date", date.toString());
        out.put("exerciseId", e.id());
        out.put("exercise", e.name());
        out.put("logged", logged);
        out.put("next", "Call finish_workout when the whole session is done: it saves it and returns next time's targets.");
        return toolResult(out, false);
    }

    static Optional<Exercise> exercise(Object value) {
        if (!(value instanceof String s) || s.isBlank()) {
            return Optional.empty();
        }
        String wanted = s.strip();
        Optional<Exercise> byId = ExerciseLibrary.find(wanted.toLowerCase(Locale.ROOT).replace(' ', '_'));
        if (byId.isPresent()) {
            return byId;
        }
        return ExerciseLibrary.all().stream().filter(x -> x.name().values().stream().anyMatch(n -> n.equalsIgnoreCase(wanted))).findFirst();
    }

    // ------------------------------------------------------------------ arguments

    /** The arguments as people give them, in the form the coach tools take. */
    static Map<String, Object> normalize(String name, Map<String, Object> a, LocalDate today) {
        Map<String, Object> out = new LinkedHashMap<>();
        switch (name) {
            case "get_progress" -> {
                int period = a.get("periodDays") instanceof Number n ? n.intValue() : 30;
                out.put("periodDays", period <= 15 ? 7 : period <= 60 ? 30 : 90);
            }
            case "get_meal", "swap_meal" -> {
                out.put("day", day(a.get("day"), today));
                out.put("slot", lower(a.get("slot")));
                if ("swap_meal".equals(name)) {
                    out.put("request", a.get("request") instanceof String r ? r.strip() : "");
                }
            }
            case "log_checkin" -> {
                out.put("date", date(a.get("date"), today, 7).toString());
                if (a.get("weight") instanceof Number w) {
                    out.put("weightKg", round1(toKg(w.doubleValue(), a.get("weightUnit"))));
                }
                if (a.get("waist") instanceof Number w) {
                    out.put("waistCm", round1(toCm(w.doubleValue(), a.get("waistUnit"))));
                }
                if (a.get("workoutDone") instanceof Boolean b) {
                    out.put("workoutDone", b);
                }
                if (a.get("mood") instanceof String m && !m.isBlank()) {
                    String mood = m.strip();
                    out.put("mood", mood.substring(0, 1).toUpperCase(Locale.ROOT) + mood.substring(1).toLowerCase(Locale.ROOT));
                }
            }
            case "log_food" -> {
                out.put("text", a.get("text") instanceof String t ? t.strip() : "");
                out.put("date", date(a.get("date"), today, 7).toString());
                if (a.get("slot") != null) {
                    out.put("slot", lower(a.get("slot")));
                }
            }
            case "remember" -> {
                out.put("category", upper(a.get("category")));
                out.put("text", a.get("text"));
            }
            case "forget" -> out.put("noteId", a.get("noteId"));
            case "rebalance_today" -> {
                if (a.get("skipped") instanceof List<?> l) {
                    out.put("skipped", l.stream().map(McpService::lower).distinct().toList());
                }
            }
            case "set_week_constraint" -> {
                if (Boolean.TRUE.equals(a.get("clear"))) {
                    out.put("clear", true);
                    break;
                }
                if (a.get("maxSessions") != null) out.put("maxSessions", a.get("maxSessions"));
                if (a.get("avoid") != null) out.put("avoid", upper(a.get("avoid")));
                if (a.get("moveFrom") != null || a.get("moveTo") != null) {
                    if (a.get("moveFrom") == null || a.get("moveTo") == null) {
                        throw new IllegalArgumentException("Give both moveFrom and moveTo.");
                    }
                    out.put("moveFrom", day(a.get("moveFrom"), today));
                    out.put("moveTo", day(a.get("moveTo"), today));
                }
            }
            case "adjust_today" -> {
                if (Boolean.TRUE.equals(a.get("clear"))) {
                    out.put("clear", true);
                    break;
                }
                if (a.get("minutes") != null) out.put("minutes", a.get("minutes"));
                if (a.get("avoid") != null) out.put("avoid", lower(a.get("avoid")));
                if (a.get("unavailable") instanceof List<?> l && !l.isEmpty()) {
                    out.put("unavailable", l.stream().map(McpService::lower).distinct().sorted().toList());
                }
            }
            case "set_equipment" -> {
                out.put("mode", lower(a.get("mode")));
                if (a.get("equipment") instanceof List<?> l) {
                    out.put("equipment", l.stream().map(McpService::lower).distinct().sorted().toList());
                }
            }
            case "update_preferences" -> {
                if (a.get("addDislikes") != null) out.put("addDislikes", a.get("addDislikes"));
                if (a.get("addAllergies") instanceof List<?> l) out.put("addAllergies", l.stream().map(McpService::upper).toList());
                if (a.get("cookingEffort") != null) out.put("cookingEffort", upper(a.get("cookingEffort")));
            }
            default -> {
                // get_today, get_week_plan, explain_plan: nothing to take
            }
        }
        return out;
    }

    /** The user's today: theirs if given and within a day of the server's, else the server's. */
    static LocalDate today(Object localDate) {
        LocalDate server = LocalDate.now(ZoneOffset.UTC);
        if (localDate instanceof String s) {
            try {
                LocalDate d = LocalDate.parse(s.strip());
                if (Math.abs(ChronoUnit.DAYS.between(server, d)) <= 1) {
                    return d;
                }
            } catch (java.time.format.DateTimeParseException e) {
                // fall through to the server's day
            }
        }
        return server;
    }

    /** "today", "yesterday", a weekday (the latest such day) or YYYY-MM-DD, within the last daysBack days. */
    static LocalDate date(Object value, LocalDate today, int daysBack) {
        String text = value instanceof String s ? s.strip().toLowerCase(Locale.ROOT) : "";
        LocalDate d;
        if (text.isEmpty() || "today".equals(text) || "今天".equals(text)) {
            d = today;
        } else if ("yesterday".equals(text) || "昨天".equals(text)) {
            d = today.minusDays(1);
        } else if (weekday(text) != null) {
            DayOfWeek w = weekday(text);
            d = today.minusDays(((today.getDayOfWeek().getValue() - w.getValue()) % 7 + 7) % 7);
        } else {
            try {
                d = LocalDate.parse(text);
            } catch (java.time.format.DateTimeParseException e) {
                throw new IllegalArgumentException("date is \"today\", \"yesterday\", a weekday name or YYYY-MM-DD.");
            }
        }
        if (d.isAfter(today)) {
            throw new IllegalArgumentException("That date is in the future: only what already happened can be logged.");
        }
        if (d.isBefore(today.minusDays(daysBack))) {
            throw new IllegalArgumentException("Only the last " + daysBack + " days can be logged.");
        }
        return d;
    }

    /** A day of the current plan week (Sunday 0 to Saturday 6). */
    static int day(Object value, LocalDate today) {
        int todayIndex = today.getDayOfWeek().getValue() % 7;
        String text = value instanceof String s ? s.strip().toLowerCase(Locale.ROOT) : "";
        if (value instanceof Number n && n.intValue() >= 0 && n.intValue() <= 6) {
            return n.intValue();
        }
        if ("today".equals(text) || "今天".equals(text)) {
            return todayIndex;
        }
        if ("tomorrow".equals(text) || "明天".equals(text)) {
            if (todayIndex == 6) {
                throw new IllegalArgumentException("Tomorrow is in next week, which has no plan yet.");
            }
            return todayIndex + 1;
        }
        DayOfWeek w = weekday(text);
        if (w != null) {
            return w.getValue() % 7;
        }
        try {
            LocalDate d = LocalDate.parse(text);
            LocalDate start = today.minusDays(todayIndex);
            if (d.isBefore(start) || d.isAfter(start.plusDays(6))) {
                throw new IllegalArgumentException(d + " is not in this plan week (Sunday " + start + " to Saturday " + start.plusDays(6) + ").");
            }
            return d.getDayOfWeek().getValue() % 7;
        } catch (java.time.format.DateTimeParseException e) {
            throw new IllegalArgumentException("day is an English weekday name, \"today\", \"tomorrow\" or a date of this plan week.");
        }
    }

    private static DayOfWeek weekday(String text) {
        for (DayOfWeek d : DayOfWeek.values()) {
            String full = d.name().toLowerCase(Locale.ROOT);
            if (text.equals(full) || (text.length() >= 3 && full.startsWith(text))) {
                return d;
            }
        }
        return null;
    }

    static double toKg(double value, Object unit) {
        String u = unit instanceof String s ? s.strip().toLowerCase(Locale.ROOT) : "kg";
        return switch (u) {
            case "lb", "lbs", "pound", "pounds" -> value * LB;
            case "jin", "斤" -> value * JIN;
            case "kg", "" -> value;
            default -> throw new IllegalArgumentException("weightUnit is kg, lb or jin.");
        };
    }

    static double toCm(double value, Object unit) {
        String u = unit instanceof String s ? s.strip().toLowerCase(Locale.ROOT) : "cm";
        return switch (u) {
            case "in", "inch", "inches" -> value * INCH;
            // 尺 (市尺) is a third of a metre: 二尺二 is 2.2
            case "chi", "尺" -> value * 100.0 / 3.0;
            case "cm", "" -> value;
            default -> throw new IllegalArgumentException("waistUnit is cm, in or chi.");
        };
    }

    private static String lower(Object v) {
        return v == null ? "" : String.valueOf(v).strip().toLowerCase(Locale.ROOT);
    }

    private static String upper(Object v) {
        return v == null ? "" : String.valueOf(v).strip().toUpperCase(Locale.ROOT);
    }

    private static double round1(double v) {
        return Math.round(v * 10) / 10.0;
    }

    // ------------------------------------------------------------------ results

    private Map<String, Object> toolResult(Object value, boolean isError) {
        Map<String, Object> structured = objectMapper.convertValue(value, Map.class);
        String text;
        try {
            text = objectMapper.writeValueAsString(structured);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            text = String.valueOf(structured);
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("content", List.of(Map.of("type", "text", "text", text)));
        r.put("structuredContent", structured);
        r.put("isError", isError);
        return r;
    }

    private static Map<String, Object> toolError(String message) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("content", List.of(Map.of("type", "text", "text", message)));
        r.put("isError", true);
        return r;
    }

    private static Map<String, Object> result(Object id, Object result) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("jsonrpc", "2.0");
        r.put("id", id);
        r.put("result", result);
        return r;
    }

    public static Map<String, Object> error(Object id, int code, String message) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("jsonrpc", "2.0");
        r.put("id", id);
        r.put("error", Map.of("code", code, "message", message));
        return r;
    }

    // ------------------------------------------------------------------ tool definitions

    private static final Map<String, Object> LOCAL_DATE = prop(
        "string",
        "The user's current date in their own time zone, YYYY-MM-DD, if you know it. Otherwise the server's date is used."
    );
    private static final Map<String, Object> DAY = prop(
        "string",
        "A day of the current plan week (Sunday to Saturday): English weekday name, \"today\", \"tomorrow\" or YYYY-MM-DD."
    );
    private static final Map<String, Object> RECENT_DATE = prop(
        "string",
        "\"today\" (default), \"yesterday\", an English weekday name (the latest such day) or YYYY-MM-DD. Within the last 7 days."
    );
    private static final Map<String, Object> SLOT = enumProp("Meal of the day.", "breakfast", "lunch", "dinner", "snack");

    static List<Map<String, Object>> definitions() {
        List<Map<String, Object>> t = new ArrayList<>();
        t.add(
            tool(
                "get_today",
                "Today",
                "Today's plan: the workout (exercises, sets, reps and the suggested load from the user's own log), calorie and macro targets, planned meals, what is logged as eaten so far, and today's check-in.",
                props("localDate", LOCAL_DATE),
                List.of(),
                true
            )
        );
        t.add(
            tool(
                "get_week_plan",
                "This week",
                "This plan week day by day (Sunday to Saturday): session, its exercises and calories for each day, sessions per week, and any constraint in force.",
                props("localDate", LOCAL_DATE),
                List.of(),
                true
            )
        );
        t.add(
            tool(
                "get_progress",
                "Progress",
                "Whether it is working: weigh-ins, trend weight (water swings filtered out) and its weekly change, measured maintenance (what the body really burns, a Pro feature), intake against target, waist, workouts done, moods.",
                props("periodDays", enumIntProp("How far back: 7, 30 or 90 days.", 7, 30, 90), "localDate", LOCAL_DATE),
                List.of(),
                true
            )
        );
        t.add(
            tool(
                "explain_plan",
                "Why this plan",
                "Why the plan looks the way it does: maintenance calories (formula, and what was learned from the user's weigh-ins), sessions, reasons for recent changes, last week's report.",
                props(),
                List.of(),
                true
            )
        );
        t.add(
            tool(
                "get_meal",
                "A meal",
                "One planned meal of this week in detail: ingredients with amounts, recipe steps, calories and macros.",
                props("day", DAY, "slot", SLOT, "localDate", LOCAL_DATE),
                List.of("day", "slot"),
                true
            )
        );
        t.add(
            tool(
                "get_profile",
                "Profile and notes",
                "The user's goal, diet, allergies, foods they avoid, latest weight, and the notes OnyxFit keeps about them (injuries, schedule, habits) with their ids for forget.",
                props("localDate", LOCAL_DATE),
                List.of(),
                true
            )
        );
        t.add(
            tool(
                "log_checkin",
                "Log weight, waist, mood or workout",
                "Record what the user reports about a day: weight, waist, whether they trained, mood. Only what they stated. Applied at once (an unusual weight is proposed first); undo with undo_change.",
                props(
                    "date",
                    RECENT_DATE,
                    "weight",
                    prop("number", "The number the user gave, in their unit."),
                    "weightUnit",
                    enumProp("kg if they gave no unit; jin for 斤.", "kg", "lb", "jin"),
                    "waist",
                    prop("number", "Waist at the navel, in their unit."),
                    "waistUnit",
                    enumProp("cm if they gave no unit; chi for 尺.", "cm", "in", "chi"),
                    "workoutDone",
                    prop("boolean", "Whether they did that day's workout. Only if they said."),
                    "mood",
                    enumProp("Only if they said how they feel.", "Energetic", "Neutral", "Tired", "Stressed"),
                    "localDate",
                    LOCAL_DATE
                ),
                List.of(),
                false
            )
        );
        t.add(
            tool(
                "log_food",
                "Log food",
                "Log food or drink the user says they had (not what they plan or ask about). OnyxFit works out calories and macros from a nutrition table and returns them with today's total against target; do not estimate them yourself. Applied at once; undo with undo_change.",
                props(
                    "text",
                    prop("string", "What they ate, in their own words and language, with every amount they gave. Several foods of one meal in one call."),
                    "date",
                    RECENT_DATE,
                    "slot",
                    SLOT,
                    "localDate",
                    LOCAL_DATE
                ),
                List.of("text"),
                false
            )
        );
        Map<String, Object> set = new LinkedHashMap<>();
        set.put("type", "object");
        set.put(
            "properties",
            props(
                "reps",
                prop("integer", "Reps done."),
                "weight",
                prop("number", "Load, in weightUnit. Leave out for bodyweight."),
                "weightUnit",
                enumProp("kg if not given.", "kg", "lb"),
                "seconds",
                prop("integer", "For timed exercises such as a plank, instead of reps.")
            )
        );
        set.put("additionalProperties", false);
        Map<String, Object> sets = new LinkedHashMap<>();
        sets.put("type", "array");
        sets.put("items", set);
        sets.put("minItems", 1);
        sets.put("maxItems", MAX_SETS_PER_CALL);
        sets.put("description", "The sets in the order done. Added after any already logged for this exercise that day.");
        t.add(
            tool(
                "log_sets",
                "Log sets",
                "Record sets of one exercise the user did. These are what the next session's suggested loads are worked out from.",
                props(
                    "exercise",
                    prop("string", "The exercise id from get_today (e.g. \"bench_press\"), or its name as get_today shows it."),
                    "sets",
                    sets,
                    "date",
                    RECENT_DATE,
                    "localDate",
                    LOCAL_DATE
                ),
                List.of("exercise", "sets"),
                false
            )
        );
        t.add(
            tool(
                "finish_workout",
                "Finish the workout",
                "Mark today's session done once the user has finished: returns sets, volume, personal records, harder variations unlocked and next time's targets.",
                props("localDate", LOCAL_DATE),
                List.of(),
                false
            )
        );
        t.add(
            tool(
                "remember",
                "Remember a fact",
                "Keep a lasting fact the user told you about themselves that should shape their plan: an injury, schedule, food habit or goal. Only what they stated. Applied at once; undo with undo_change.",
                props(
                    "category",
                    enumProp("What kind of fact.", "INJURY", "SCHEDULE", "PREFERENCE", "GOAL", "OTHER"),
                    "text",
                    prop("string", "The fact as a short note (at most 120 characters) in the user's language, without their name.")
                ),
                List.of("category", "text"),
                false
            )
        );
        t.add(
            tool(
                "forget",
                "Forget a note",
                "Delete one note (see get_profile) when the user says it no longer holds.",
                props("noteId", prop("integer", "The note's id from get_profile.")),
                List.of("noteId"),
                false
            )
        );
        t.add(
            tool(
                "swap_meal",
                "Propose a different meal",
                "Propose a different meal for one day and meal of this week. Returns a proposal: nothing changes until confirm_change.",
                props(
                    "day",
                    DAY,
                    "slot",
                    SLOT,
                    "request",
                    prop("string", "What the user wants instead or wants to avoid, in their words. Empty if they gave no reason."),
                    "localDate",
                    LOCAL_DATE
                ),
                List.of("day", "slot"),
                false
            )
        );
        t.add(
            tool(
                "rebalance_today",
                "Propose rebalancing today's meals",
                "After the user ate more or less than planned today (log it with log_food first), propose portions for the rest of today's meals so the day still lands near its target. Pro. Returns a proposal: nothing changes until confirm_change. Never suggest skipping meals to make up for it.",
                props("skipped", arrayOf(SLOT, "Meals of today the user said they skipped."), "localDate", LOCAL_DATE),
                List.of(),
                false
            )
        );
        t.add(
            tool(
                "set_week_constraint",
                "Propose changing this week's training",
                "Propose fewer sessions this week, resting the upper or lower body, moving a session to a rest day, or going back to normal. The day's calories move with the session. Returns a proposal: nothing changes until confirm_change.",
                props(
                    "maxSessions",
                    prop("integer", "Most sessions they can do this week, 0 to 7."),
                    "avoid",
                    enumProp("Body part to rest this week.", "UPPER", "LOWER"),
                    "moveFrom",
                    DAY,
                    "moveTo",
                    prop("string", "A rest day of this plan week, today or later (see get_week_plan), the session moves to."),
                    "clear",
                    prop("boolean", "true to go back to the normal week."),
                    "localDate",
                    LOCAL_DATE
                ),
                List.of(),
                false
            )
        );
        t.add(
            tool(
                "set_equipment",
                "Propose changing their equipment",
                "Change what the user trains with from now on (only dumbbells at home, a new kettlebell, joined a gym): every session is rebuilt from it. Returns a proposal: nothing changes until confirm_change. For equipment missing just today use adjust_today.",
                props(
                    "mode",
                    enumProp(
                        "only: the named equipment is all they have (an empty list means bodyweight). add or remove: a change to what they have. full_gym: a full gym.",
                        "only",
                        "add",
                        "remove",
                        "full_gym"
                    ),
                    "equipment",
                    arrayOf(
                        enumProp("Equipment.", "barbell", "rack", "bench", "dumbbells", "kettlebell", "cable", "machine", "pullup_bar", "band"),
                        "Only what they named. Leave out for full_gym."
                    ),
                    "localDate",
                    LOCAL_DATE
                ),
                List.of("mode"),
                false
            )
        );
        t.add(
            tool(
                "adjust_today",
                "Propose adjusting today's session",
                "Rebuild today's session for how today really is: less time, a joint that hurts (free), or equipment that is taken (time and equipment are Pro). The engine picks the cuts and replacements; do not name exercises. Returns a proposal: nothing changes until confirm_change. Sharp, swelling or worsening pain needs a doctor instead.",
                props(
                    "minutes",
                    prop("integer", "Minutes the user has today, 10 to 120."),
                    "avoid",
                    enumProp("Joint to spare today.", "knee", "lower_back", "shoulder", "wrist", "elbow"),
                    "unavailable",
                    arrayOf(
                        enumProp(
                            "Equipment taken or missing.",
                            "barbell",
                            "rack",
                            "bench",
                            "dumbbells",
                            "kettlebell",
                            "cable",
                            "machine",
                            "pullup_bar",
                            "band"
                        ),
                        "Equipment taken or missing today."
                    ),
                    "clear",
                    prop("boolean", "true to go back to today's planned session."),
                    "localDate",
                    LOCAL_DATE
                ),
                List.of(),
                false
            )
        );
        t.add(
            tool(
                "update_preferences",
                "Propose food preference changes",
                "Propose adding foods to avoid, adding allergies, or changing how much cooking the plan asks for. Allergies can only be added, never removed. Returns a proposal: nothing changes until confirm_change.",
                props(
                    "addDislikes",
                    arrayOf(prop("string", "A food, in English, lowercase."), "Foods to leave out."),
                    "addAllergies",
                    arrayOf(
                        enumProp(
                            "Lactose intolerance is DAIRY.",
                            "GLUTEN",
                            "DAIRY",
                            "EGG",
                            "PEANUT",
                            "TREE_NUT",
                            "SOY",
                            "FISH",
                            "SHELLFISH",
                            "SESAME"
                        ),
                        "Allergies or intolerances to add."
                    ),
                    "cookingEffort",
                    enumProp("How much cooking the plan asks for.", "MINIMAL", "SIMPLE", "ENTHUSIAST")
                ),
                List.of(),
                false
            )
        );
        Map<String, Object> changeId = props("changeId", prop("integer", "The changeId a proposal or log returned."));
        t.add(
            tool(
                "confirm_change",
                "Confirm a proposal",
                "Apply a proposal, only after the user has seen it and agreed.",
                changeId,
                List.of("changeId"),
                false
            )
        );
        t.add(tool("cancel_change", "Cancel a proposal", "Drop a proposal the user does not want.", changeId, List.of("changeId"), false));
        t.add(
            tool(
                "undo_change",
                "Undo a change",
                "Reverse a log or a confirmed change, within a day of making it.",
                changeId,
                List.of("changeId"),
                false
            )
        );
        return List.copyOf(t);
    }

    private static Map<String, Object> tool(
        String name,
        String title,
        String description,
        Map<String, Object> properties,
        List<String> required,
        boolean readOnly
    ) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", properties);
        if (!required.isEmpty()) {
            schema.put("required", required);
        }
        Map<String, Object> annotations = new LinkedHashMap<>();
        annotations.put("title", title);
        annotations.put("readOnlyHint", readOnly);
        annotations.put("destructiveHint", false);
        annotations.put("openWorldHint", false);
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("name", name);
        t.put("title", title);
        t.put("description", description);
        t.put("inputSchema", schema);
        t.put("annotations", annotations);
        return t;
    }

    private static Map<String, Object> props(Object... pairs) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            m.put((String) pairs[i], pairs[i + 1]);
        }
        return m;
    }

    private static Map<String, Object> prop(String type, String description) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", type);
        m.put("description", description);
        return m;
    }

    private static Map<String, Object> enumProp(String description, String... values) {
        Map<String, Object> m = prop("string", description);
        m.put("enum", List.of(values));
        return m;
    }

    private static Map<String, Object> enumIntProp(String description, int... values) {
        Map<String, Object> m = prop("integer", description);
        m.put("enum", java.util.Arrays.stream(values).boxed().toList());
        return m;
    }

    private static Map<String, Object> arrayOf(Map<String, Object> items, String description) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", "array");
        m.put("items", items);
        m.put("description", description);
        return m;
    }
}
