package com.yxw1268.fyp.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yxw1268.fyp.domain.FoodLog;
import com.yxw1268.fyp.domain.UserProfile;
import com.yxw1268.fyp.repository.FoodLogRepository;
import com.yxw1268.fyp.repository.UserProfileRepository;
import com.yxw1268.fyp.service.plan.DayTarget;
import com.yxw1268.fyp.service.plan.Lang;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.server.ResponseStatusException;

/**
 * What the user ate. A photo or a description is turned into a draft by the meal service (the
 * model names the foods and their weights; calories come from a nutrition table); nothing is saved
 * until the user has checked the draft. The planned meal can be logged in one tap, and the coach
 * logs what the user tells it.
 */
@Service
// A refused request throws before anything is written, so it need not roll back a caller's transaction (the coach's)
@Transactional(noRollbackFor = ResponseStatusException.class)
public class FoodLogService {

    private static final Logger LOG = LoggerFactory.getLogger(FoodLogService.class);

    public static final Set<String> SLOTS = Set.of("breakfast", "lunch", "dinner", "snack");
    static final int MAX_ITEMS = 12;
    static final int MAX_ENTRIES_PER_DAY = 30;
    /** Photos and descriptions read per user per day: each one is a paid model call. */
    static final int MAX_ESTIMATES_PER_DAY = 40;
    static final int MAX_IMAGE_CHARS = 3_000_000;
    static final int MAX_TEXT = 300;

    public record Item(String name, Double grams, int kcal, double proteinG, double carbG, double fatG, String source) {}

    public record Totals(int kcal, double proteinG, double carbG, double fatG) {
        static final Totals ZERO = new Totals(0, 0, 0, 0);
    }

    public record Entry(
        Long id,
        LocalDate date,
        String slot,
        String title,
        String source,
        int kcal,
        double proteinG,
        double carbG,
        double fatG,
        Double fromTable,
        List<Item> items,
        Instant createdAt
    ) {}

    /**
     * A day's log: entries, what they add up to, and the plan's targets for that day (null without
     * a plan). The targets follow what the user does: a planned training day they skip has a rest
     * day's targets, a rest day they train on a training day's.
     *
     * @param training whether the targets are a training day's
     * @param dayReason why: see {@link TrainingService.DayKind}
     */
    public record Day(LocalDate date, List<Entry> entries, Totals eaten, Totals target, boolean training, String dayReason) {
        public Day(LocalDate date, List<Entry> entries, Totals eaten, Totals target) {
            this(date, entries, eaten, target, false, TrainingService.DayKind.PLANNED);
        }
    }

    private final FoodLogRepository repository;
    private final UserProfileRepository userProfileRepository;
    private final PlanService planService;
    private final TrainingService trainingService;
    private final MlServiceClient mlServiceClient;
    private final ObjectMapper objectMapper;
    private final Map<String, AtomicInteger> estimatesToday = new ConcurrentHashMap<>();
    private volatile LocalDate countingDay = LocalDate.now(ZoneOffset.UTC);

    public FoodLogService(
        FoodLogRepository repository,
        UserProfileRepository userProfileRepository,
        PlanService planService,
        TrainingService trainingService,
        MlServiceClient mlServiceClient,
        ObjectMapper objectMapper
    ) {
        this.repository = repository;
        this.userProfileRepository = userProfileRepository;
        this.planService = planService;
        this.trainingService = trainingService;
        this.mlServiceClient = mlServiceClient;
        this.objectMapper = objectMapper;
    }

    // ------------------------------------------------------------------ drafts

    /**
     * A draft for the user to check: {"isFood", "items", "totals", "fromTable", "note", "traceId"}.
     * The photo is passed on to the meal service and not kept.
     */
    // No transaction: the model call takes seconds and must not hold a database connection
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public Map<String, Object> estimate(String login, String image, String text, String lang) {
        AiConsent consent = AiConsent.require(profile(login));
        boolean hasImage = image != null && !image.isBlank();
        String description = text == null ? null : text.strip();
        if (!hasImage && (description == null || description.isEmpty())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A photo or a description is needed.");
        }
        if (hasImage && image.length() > MAX_IMAGE_CHARS) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "The photo is too large.");
        }
        if (description != null && description.length() > MAX_TEXT) {
            description = description.substring(0, MAX_TEXT);
        }
        countEstimate(login);
        Map<String, Object> request = new LinkedHashMap<>();
        if (hasImage) {
            request.put("image", image);
        }
        if (description != null && !description.isEmpty()) {
            request.put("text", description);
        }
        if ("zh".equals(lang) || "en".equals(lang)) {
            request.put("lang", lang);
        }
        return draft(consent, request, UUID.randomUUID().toString());
    }

    /** Ask the meal service; a draft, or a 422 / 503 the app can explain. */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public Map<String, Object> draft(AiConsent consent, Map<String, Object> request, String traceId) {
        try {
            return mlServiceClient.foodEstimate(consent, request, traceId);
        } catch (HttpClientErrorException e) {
            if (e.getStatusCode().value() == 422) {
                throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Couldn't read a meal from that. Try another photo or describe it.");
            }
            LOG.warn("food estimate rejected: {} trace_id={}", e.getStatusCode(), traceId);
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The photo or description could not be used.");
        } catch (RuntimeException e) {
            LOG.warn("food estimate failed: {} trace_id={}", e.getMessage(), traceId);
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Food recognition is unavailable right now. Please try again.");
        }
    }

    private void countEstimate(String login) {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        if (!today.equals(countingDay)) {
            estimatesToday.clear();
            countingDay = today;
        }
        if (estimatesToday.computeIfAbsent(login, l -> new AtomicInteger()).incrementAndGet() > MAX_ESTIMATES_PER_DAY) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "That's the limit of photos and descriptions for today.");
        }
    }

    // ------------------------------------------------------------------ saving

    private static final Set<String> SAVED_SOURCES = Set.of(FoodLog.PHOTO, FoodLog.TEXT, FoodLog.MENU);

    /** Save a checked draft (from a photo or a description), or a dish ordered from a menu. */
    public Entry save(String login, LocalDate clientDate, String slot, String source, String title, List<Map<String, Object>> rawItems, Double fromTable) {
        UserProfile profile = profile(login);
        if (source == null || !SAVED_SOURCES.contains(source)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "source must be PHOTO, TEXT or MENU.");
        }
        List<Item> items = items(rawItems);
        Entry entry = view(store(profile, date(clientDate), slot(slot), source, title, items, fromTable));
        logPortionEdits(source, rawItems, entry.id());
        return entry;
    }

    /**
     * How far the suggested weights were from what the user saved: the real portion error, which no
     * offline set measures. Counts and ratios only, never food names.
     */
    static String portionEdits(List<Map<String, Object>> rawItems) {
        int suggested = 0;
        int changed = 0;
        List<Double> ratios = new ArrayList<>();
        for (Map<String, Object> r : rawItems) {
            if (r.get("estimatedGrams") instanceof Number e && e.doubleValue() > 0 && r.get("grams") instanceof Number g) {
                suggested++;
                double ratio = g.doubleValue() / e.doubleValue();
                ratios.add(ratio);
                if (Math.abs(ratio - 1) > 0.02) {
                    changed++;
                }
            }
        }
        if (suggested == 0) {
            return null;
        }
        ratios.sort(Double::compare);
        double median = ratios.size() % 2 == 1
            ? ratios.get(ratios.size() / 2)
            : (ratios.get(ratios.size() / 2 - 1) + ratios.get(ratios.size() / 2)) / 2;
        return String.format(java.util.Locale.ROOT, "items=%d changed=%d median_ratio=%.2f", suggested, changed, median);
    }

    private static void logPortionEdits(String source, List<Map<String, Object>> rawItems, Long entryId) {
        String edits = portionEdits(rawItems);
        if (edits != null) {
            LOG.info("food_draft_saved source={} {} entry={}", source, edits, entryId);
        }
    }

    /** Log the planned meal of a slot on that day, with the plan's own numbers. */
    public Entry logPlanned(String login, LocalDate clientDate, String slot) {
        UserProfile profile = profile(login);
        LocalDate date = date(clientDate);
        String s = slot(slot);
        if (s == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "slot must be breakfast, lunch, dinner or snack.");
        }
        Map<String, Object> meal = planService.currentMealsOfDay(profile, date.getDayOfWeek().getValue() % 7).get(s);
        if (meal == null || !(meal.get("name") instanceof String)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "There is no planned " + s + " for that day.");
        }
        return view(storePlanned(profile, date, s, meal));
    }

    /**
     * Log by exception: every planned meal of the day that has nothing logged in its slot is logged
     * as planned, in one tap. Returns the new entries (none if every slot already has one).
     */
    public List<Entry> logRestAsPlanned(String login, LocalDate clientDate) {
        UserProfile profile = profile(login);
        LocalDate date = date(clientDate);
        Set<String> logged = new HashSet<>();
        repository.findByProfileIdAndLogDateOrderByCreatedAtAscIdAsc(profile.getId(), date).forEach(l -> logged.add(l.getSlot()));
        Map<String, Map<String, Object>> meals = planService.currentMealsOfDay(profile, date.getDayOfWeek().getValue() % 7);
        List<Entry> added = new ArrayList<>();
        for (String slot : List.of("breakfast", "lunch", "dinner", "snack")) {
            Map<String, Object> meal = meals.get(slot);
            if (meal != null && meal.get("name") instanceof String && !logged.contains(slot)) {
                added.add(view(storePlanned(profile, date, slot, meal)));
            }
        }
        LOG.info("food_rest_logged slots={}", added.size());
        return added;
    }

    /** Record that a meal was skipped (once per slot and day). */
    public Entry logSkipped(String login, LocalDate clientDate, String slot) {
        return view(logSkipped(profile(login), date(clientDate), slot));
    }

    public FoodLog logSkipped(UserProfile profile, LocalDate date, String slot) {
        String s = slot(slot);
        if (s == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "slot must be breakfast, lunch, dinner or snack.");
        }
        return repository
            .findByProfileIdAndLogDateOrderByCreatedAtAscIdAsc(profile.getId(), date)
            .stream()
            .filter(l -> FoodLog.SKIPPED.equals(l.getSource()) && s.equals(l.getSlot()))
            .findFirst()
            .orElseGet(() -> store(profile, date, s, FoodLog.SKIPPED, Lang.of(profile.getLocale()).pick("Skipped", "没吃"), List.of(), null));
    }

    private FoodLog storePlanned(UserProfile profile, LocalDate date, String s, Map<String, Object> meal) {
        boolean zh = Lang.of(profile.getLocale()) == Lang.ZH;
        // logged in the user's language: the Chinese name and foods when the plan has them
        String name = zh && meal.get("name_zh") instanceof String nameZh && !nameZh.isBlank() ? nameZh : (String) meal.get("name");
        List<Item> items = plannedFoods(meal.get("foods"), zh);
        if (items.isEmpty()) {
            // a plan from before meals were built from the food table: one item with the meal's numbers
            Map<?, ?> macros = meal.get("macros") instanceof Map<?, ?> m ? m : Map.of();
            items = List.of(
                new Item(
                    name,
                    null,
                    (int) Math.round(number(meal.get("calories"))),
                    number(macros.get("p")),
                    number(macros.get("c")),
                    number(macros.get("f")),
                    "plan"
                )
            );
        }
        return store(profile, date, s, FoodLog.PLAN, name, items, items.size() > 1 || items.get(0).grams() != null ? 1.0 : null);
    }

    /** The foods of a planned meal, each with its weight and its numbers from the food table; empty if it has none. */
    static List<Item> plannedFoods(Object foods) {
        return plannedFoods(foods, false);
    }

    static List<Item> plannedFoods(Object foods, boolean zh) {
        List<Item> items = new ArrayList<>();
        if (!(foods instanceof List<?> list) || list.size() > MAX_ITEMS) {
            return items;
        }
        for (Object o : list) {
            if (!(o instanceof Map<?, ?> f) || !(f.get("food") instanceof String english) || !(f.get("grams") instanceof Number grams)) {
                return new ArrayList<>();
            }
            String food = zh && f.get("zh") instanceof String chinese && !chinese.isBlank() ? chinese : english;
            items.add(
                new Item(
                    food.length() > 60 ? food.substring(0, 60) : food,
                    round1(grams.doubleValue()),
                    (int) Math.round(number(f.get("kcal"))),
                    round1(number(f.get("proteinG"))),
                    round1(number(f.get("carbG"))),
                    round1(number(f.get("fatG"))),
                    "plan"
                )
            );
        }
        return items;
    }

    /** Save what the coach read from the user's words; returns the saved log. */
    public FoodLog saveFromCoach(UserProfile profile, LocalDate date, String slot, Map<String, Object> draft) {
        Object raw = draft.get("items");
        List<Map<String, Object>> rawItems = new ArrayList<>();
        if (raw instanceof List<?> list) {
            for (Object o : list) {
                if (o instanceof Map<?, ?> m) {
                    rawItems.add(objectMapper.convertValue(m, new TypeReference<Map<String, Object>>() {}));
                }
            }
        }
        Double fromTable = draft.get("fromTable") instanceof Number n ? n.doubleValue() : null;
        return store(profile, date, slot(slot), FoodLog.COACH, null, items(rawItems), fromTable);
    }

    private FoodLog store(UserProfile profile, LocalDate date, String slot, String source, String title, List<Item> items, Double fromTable) {
        if (repository.findByProfileIdAndLogDateOrderByCreatedAtAscIdAsc(profile.getId(), date).size() >= MAX_ENTRIES_PER_DAY) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "That day already has " + MAX_ENTRIES_PER_DAY + " entries.");
        }
        FoodLog log = new FoodLog();
        log.setProfile(profile);
        log.setLogDate(date);
        log.setSlot(slot);
        log.setSource(source);
        log.setTitle(title(title, items));
        log.setItemsJson(json(items));
        log.setKcal(items.stream().mapToInt(Item::kcal).sum());
        log.setProteinG(round1(items.stream().mapToDouble(Item::proteinG).sum()));
        log.setCarbG(round1(items.stream().mapToDouble(Item::carbG).sum()));
        log.setFatG(round1(items.stream().mapToDouble(Item::fatG).sum()));
        log.setFromTable(fromTable == null ? null : Math.max(0, Math.min(1, fromTable)));
        log.setCreatedAt(Instant.now());
        return repository.save(log);
    }

    // ------------------------------------------------------------------ reading and deleting

    @Transactional(readOnly = true)
    public Day day(String login, LocalDate clientDate) {
        UserProfile profile = profile(login);
        return day(profile, clientDate == null ? LocalDate.now(ZoneOffset.UTC) : clientDate);
    }

    @Transactional(readOnly = true)
    public Day day(UserProfile profile, LocalDate date) {
        List<Entry> entries = repository.findByProfileIdAndLogDateOrderByCreatedAtAscIdAsc(profile.getId(), date).stream().map(this::view).toList();
        TrainingService.DayKind kind = trainingService.dayKind(profile, date);
        Totals target = planService
            .currentDetails(profile)
            .flatMap(d -> TrainingService.targetFor(d, date.getDayOfWeek().getValue() % 7, kind.training()))
            .map(FoodLogService::totals)
            .orElse(null);
        return new Day(date, entries, sum(entries), target, kind.training(), kind.why());
    }

    public void delete(String login, Long id) {
        UserProfile profile = profile(login);
        FoodLog log = repository
            .findByIdAndProfileId(id, profile.getId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No such entry."));
        repository.delete(log);
    }

    /** Remove a log the coach made (undo); false if it is already gone. */
    public boolean deleteOwn(UserProfile profile, Long id) {
        Optional<FoodLog> log = repository.findByIdAndProfileId(id, profile.getId());
        log.ifPresent(repository::delete);
        return log.isPresent();
    }

    public void deleteAllOf(Long profileId) {
        repository.deleteAllByProfileId(profileId);
    }

    // ------------------------------------------------------------------ helpers

    private UserProfile profile(String login) {
        return userProfileRepository
            .findOneByUserLogin(login)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "Finish setting up your profile first."));
    }

    /** The user's date, if within a week back and a day ahead of the server's; else 400. */
    public static LocalDate date(LocalDate clientDate) {
        LocalDate server = LocalDate.now(ZoneOffset.UTC);
        if (clientDate == null) {
            return server;
        }
        long days = ChronoUnit.DAYS.between(server, clientDate);
        if (days > 1 || days < -7) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Food can be logged for the last 7 days only.");
        }
        return clientDate;
    }

    private static String slot(String slot) {
        if (slot == null || slot.isBlank()) {
            return null;
        }
        String s = slot.strip().toLowerCase();
        if (!SLOTS.contains(s)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "slot must be breakfast, lunch, dinner or snack.");
        }
        return s;
    }

    /** The items as sent, checked: names, sensible weights and numbers, at most 12. */
    List<Item> items(List<Map<String, Object>> raw) {
        if (raw == null || raw.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Add at least one food.");
        }
        if (raw.size() > MAX_ITEMS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "At most " + MAX_ITEMS + " foods per entry.");
        }
        List<Item> items = new ArrayList<>();
        for (Map<String, Object> r : raw) {
            String name = r.get("name") instanceof String n ? n.strip() : "";
            if (name.isEmpty()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Every food needs a name.");
            }
            Double grams = r.get("grams") instanceof Number g ? g.doubleValue() : null;
            if (grams != null && (grams < 0.1 || grams > 2000)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A weight must be between 0.1 g and 2 kg.");
            }
            double kcal = number(r.get("kcal"));
            double protein = number(r.get("proteinG"));
            double carb = number(r.get("carbG"));
            double fat = number(r.get("fatG"));
            if (kcal < 0 || kcal > 5000 || protein < 0 || protein > 500 || carb < 0 || carb > 1000 || fat < 0 || fat > 500) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Those numbers don't look right for " + name + ".");
            }
            String source = r.get("source") instanceof String s && Set.of("table", "estimate", "plan", "user").contains(s) ? s : "user";
            items.add(new Item(name.length() > 60 ? name.substring(0, 60) : name, grams == null ? null : round1(grams), (int) Math.round(kcal), round1(protein), round1(carb), round1(fat), source));
        }
        return items;
    }

    private static String title(String title, List<Item> items) {
        String t = title == null ? "" : title.strip();
        if (t.isEmpty()) {
            List<String> names = items.stream().map(Item::name).limit(3).toList();
            t = String.join(", ", names) + (items.size() > 3 ? " …" : "");
        }
        return t.length() > 120 ? t.substring(0, 119) + "…" : t;
    }

    public Entry view(FoodLog log) {
        List<Item> items;
        try {
            items = log.getItemsJson() == null ? List.of() : objectMapper.readValue(log.getItemsJson(), new TypeReference<List<Item>>() {});
        } catch (JsonProcessingException e) {
            items = List.of();
        }
        return new Entry(
            log.getId(),
            log.getLogDate(),
            log.getSlot(),
            log.getTitle(),
            log.getSource(),
            log.getKcal(),
            orZero(log.getProteinG()),
            orZero(log.getCarbG()),
            orZero(log.getFatG()),
            log.getFromTable(),
            items,
            log.getCreatedAt()
        );
    }

    static Totals sum(List<Entry> entries) {
        return new Totals(
            entries.stream().mapToInt(Entry::kcal).sum(),
            round1(entries.stream().mapToDouble(Entry::proteinG).sum()),
            round1(entries.stream().mapToDouble(Entry::carbG).sum()),
            round1(entries.stream().mapToDouble(Entry::fatG).sum())
        );
    }

    private static Totals totals(DayTarget t) {
        return new Totals(t.calories(), t.proteinG(), t.carbsG(), t.fatG());
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static double number(Object value) {
        return value instanceof Number n ? n.doubleValue() : 0;
    }

    private static double orZero(Double value) {
        return value == null ? 0 : value;
    }

    static double round1(double value) {
        return Math.round(value * 10) / 10.0;
    }
}
