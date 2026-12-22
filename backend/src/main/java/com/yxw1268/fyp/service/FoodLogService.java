package com.yxw1268.fyp.service;

import com.fasterxml.jackson.annotation.JsonInclude;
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
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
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

    /** How many of the latest readings of a food are looked at for what the user changed it to. */
    private static final int SWAP_READINGS = 5;
    private static final int MAX_KNOWN = 10;

    public static final Set<String> SLOTS = Set.of("breakfast", "lunch", "dinner", "snack");
    static final int MAX_ITEMS = 12;
    static final int MAX_ENTRIES_PER_DAY = 30;
    /** Photos and descriptions read per user per day: each one is a paid model call. */
    static final int MAX_ESTIMATES_PER_DAY = 40;
    static final int MAX_IMAGE_CHARS = 3_000_000;
    static final int MAX_TEXT = 300;
    /** How far back corrected weights are learned from, and repeated meals are looked for. */
    static final int PORTION_DAYS = 180;
    static final int USUAL_DAYS = 60;
    static final int MAX_USUAL = 12;
    private static final Set<String> USUAL_SOURCES = Set.of(FoodLog.PHOTO, FoodLog.TEXT, FoodLog.MENU, FoodLog.COACH, FoodLog.USUAL);

    /**
     * One food of an entry. Entries from a photo also keep what is needed to learn the user's portions:
     *
     * @param food the food's name in the nutrition table, when it has one
     * @param modelGrams the weight read from the photo, before the user's own portions were applied
     * @param corrected whether the user changed the weight they were shown
     * @param readAs what the photo was read as, when the user said it was this food instead
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Item(
        String name,
        Double grams,
        int kcal,
        double proteinG,
        double carbG,
        double fatG,
        String source,
        String food,
        Double modelGrams,
        Boolean corrected,
        String readAs
    ) {
        public Item(String name, Double grams, int kcal, double proteinG, double carbG, double fatG, String source) {
            this(name, grams, kcal, proteinG, carbG, fatG, source, null, null, null, null);
        }

        /** Without what is only of use for reading the next photo. */
        Item asEaten() {
            return new Item(name, grams, kcal, proteinG, carbG, fatG, source, food, null, null, null);
        }

        /** What the food is remembered by, in either language when the table has it. */
        String key() {
            return (food != null ? food : name).toLowerCase(java.util.Locale.ROOT);
        }
    }

    /**
     * A food the user has logged, with its numbers per 100 g.
     *
     * @param match its name in the nutrition table, or null
     * @param grams the weight of the last time
     */
    public record KnownFood(
        String name,
        String match,
        String source,
        double grams,
        double kcal,
        double proteinG,
        double carbG,
        double fatG,
        int times
    ) {}

    /** A meal the user has logged more than once, with the weights of the last time. */
    public record UsualMeal(String title, String slot, int times, int kcal, double proteinG, Double fromTable, List<Item> items) {}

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
        UserProfile profile = profile(login);
        AiConsent consent = AiConsent.require(profile);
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
        List<Item> earlier = hasImage ? photoItems(profile) : List.of();
        Map<String, Object> request = new LinkedHashMap<>();
        if (hasImage) {
            request.put("image", image);
            // used by our own service to adjust the weights; not sent to the model
            List<Map<String, Object>> portions = portions(earlier);
            if (!portions.isEmpty()) {
                request.put("portions", portions);
            }
        }
        if (description != null && !description.isEmpty()) {
            request.put("text", description);
        }
        if ("zh".equals(lang) || "en".equals(lang)) {
            request.put("lang", lang);
        }
        return withSwaps(draft(consent, request, UUID.randomUUID().toString()), earlier);
    }

    /**
     * What a food in the photo may be instead, when the user says it was read wrong: names from the
     * nutrition table. The photo is sent again from the phone; it is not kept here either.
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public List<String> alternatives(String login, String image, String wrong, List<String> others) {
        AiConsent consent = AiConsent.require(profile(login));
        if (image == null || image.isBlank() || wrong == null || wrong.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The photo and the food are needed.");
        }
        if (image.length() > MAX_IMAGE_CHARS) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "The photo is too large.");
        }
        countEstimate(login);
        List<String> rest = others == null ? List.of() : others.stream().filter(o -> o != null && !o.isBlank()).limit(MAX_ITEMS).toList();
        String traceId = UUID.randomUUID().toString();
        try {
            Object foods = mlServiceClient.foodAlternatives(consent, Map.of("image", image, "wrong", wrong, "others", rest), traceId).get("foods");
            return foods instanceof List<?> list ? list.stream().filter(String.class::isInstance).map(String.class::cast).toList() : List.of();
        } catch (RuntimeException e) {
            // the user can still search, so this is no reason to stop them
            LOG.warn("food alternatives failed: {} trace_id={}", e.getMessage(), traceId);
            return List.of();
        }
    }

    /**
     * Where the user recently said this reading was another food, the draft's item offers that food as
     * "swap". Only an offer: the same mistake need not be made twice. Five readings kept in a row end it.
     */
    private Map<String, Object> withSwaps(Map<String, Object> draft, List<Item> earlier) {
        if (!(draft.get("items") instanceof List<?> items) || earlier.stream().allMatch(i -> i.readAs() == null)) {
            return draft;
        }
        Map<String, List<Item>> readings = new LinkedHashMap<>();
        for (Item item : earlier) {
            if (item.readAs() != null || item.modelGrams() != null) {
                readings.computeIfAbsent(item.readAs() != null ? item.readAs() : item.key(), k -> new ArrayList<>()).add(item);
            }
        }
        List<Object> out = new ArrayList<>();
        for (Object o : items) {
            KnownFood swap = null;
            if (o instanceof Map<?, ?> m) {
                Object read = m.get("match") instanceof String match ? match : m.get("name");
                List<Item> past = readings.getOrDefault(String.valueOf(read).toLowerCase(java.util.Locale.ROOT), List.of());
                swap = past
                    .subList(Math.max(0, past.size() - SWAP_READINGS), past.size())
                    .stream()
                    .filter(i -> i.readAs() != null)
                    .reduce((first, second) -> second)
                    .map(i -> known(i, 1))
                    .orElse(null);
            }
            if (swap == null) {
                out.add(o);
            } else {
                Map<String, Object> item = objectMapper.convertValue(o, new TypeReference<LinkedHashMap<String, Object>>() {});
                item.put("swap", swap);
                out.add(item);
            }
        }
        Map<String, Object> result = new LinkedHashMap<>(draft);
        result.put("items", out);
        return result;
    }

    private static KnownFood known(Item i, int times) {
        double per100 = 100 / i.grams();
        return new KnownFood(
            i.name(), i.food(), i.source(), i.grams(), round1(i.kcal() * per100), round1(i.proteinG() * per100), round1(i.carbG() * per100), round1(i.fatG() * per100), times
        );
    }

    /** The foods the user logs most, to pick from when a photo was read wrong or missed one. */
    @Transactional(readOnly = true)
    public List<KnownFood> foods(String login) {
        Map<String, List<Item>> foods = new LinkedHashMap<>();
        for (FoodLog log : logs(profile(login), USUAL_SOURCES, USUAL_DAYS)) {
            for (Item item : itemsOf(log)) {
                if (item.grams() != null && item.grams() > 0) {
                    foods.computeIfAbsent(item.key(), k -> new ArrayList<>()).add(item);
                }
            }
        }
        return foods
            .values()
            .stream()
            .sorted(Comparator.comparingInt((List<Item> same) -> same.size()).reversed())
            .limit(MAX_KNOWN)
            .map(same -> known(same.get(0), same.size()))
            .toList();
    }

    /** The latest entries of these kinds, newest first. */
    private List<FoodLog> logs(UserProfile profile, Collection<String> sources, int days) {
        return repository.findTop200ByProfileIdAndSourceInAndLogDateGreaterThanEqualOrderByIdDesc(
            profile.getId(),
            sources,
            LocalDate.now(ZoneOffset.UTC).minusDays(days)
        );
    }

    /** Every food of the user's earlier photo meals, oldest first. */
    private List<Item> photoItems(UserProfile profile) {
        List<FoodLog> logs = new ArrayList<>(logs(profile, List.of(FoodLog.PHOTO), PORTION_DAYS));
        Collections.reverse(logs);
        return logs.stream().flatMap(l -> itemsOf(l).stream()).filter(i -> i.grams() != null && i.grams() > 0).toList();
    }

    /** The weights of the user's earlier photo meals, oldest first: read from the photo, saved, and whether they changed it. */
    private static List<Map<String, Object>> portions(List<Item> earlier) {
        return earlier
            .stream()
            .filter(i -> i.modelGrams() != null)
            .map(i -> Map.<String, Object>of("food", i.key(), "modelGrams", i.modelGrams(), "grams", i.grams(), "corrected", Boolean.TRUE.equals(i.corrected())))
            .toList();
    }

    /**
     * Meals the user has logged at least twice (the same foods, whatever the weights), most often first,
     * to log again without a photo or the model. Planned meals have their own one-tap button.
     */
    @Transactional(readOnly = true)
    public List<UsualMeal> usual(String login) {
        List<FoodLog> logs = logs(profile(login), USUAL_SOURCES, USUAL_DAYS);
        Map<Set<String>, List<FoodLog>> meals = new LinkedHashMap<>();
        for (FoodLog log : logs) {
            Set<String> foods = itemsOf(log).stream().map(Item::key).collect(Collectors.toSet());
            if (!foods.isEmpty()) {
                meals.computeIfAbsent(foods, f -> new ArrayList<>()).add(log);
            }
        }
        return meals
            .values()
            .stream()
            .filter(same -> same.size() >= 2)
            .sorted(Comparator.comparingInt((List<FoodLog> same) -> same.size()).reversed())
            .limit(MAX_USUAL)
            .map(same -> {
                FoodLog last = same.get(0);
                List<Item> items = itemsOf(last).stream().map(Item::asEaten).toList();
                return new UsualMeal(last.getTitle(), usualSlot(same), same.size(), last.getKcal(), orZero(last.getProteinG()), last.getFromTable(), items);
            })
            .toList();
    }

    /** The meal of the day it is most often logged for; null when it has none. */
    private static String usualSlot(List<FoodLog> same) {
        return same
            .stream()
            .filter(l -> l.getSlot() != null)
            .collect(Collectors.groupingBy(FoodLog::getSlot, LinkedHashMap::new, Collectors.counting()))
            .entrySet()
            .stream()
            .max(Map.Entry.comparingByValue())
            .map(Map.Entry::getKey)
            .orElse(null);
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

    private static final Set<String> SAVED_SOURCES = Set.of(FoodLog.PHOTO, FoodLog.TEXT, FoodLog.MENU, FoodLog.USUAL);

    /** Save a checked draft (from a photo or a description), a dish ordered from a menu, or a usual meal. */
    public Entry save(String login, LocalDate clientDate, String slot, String source, String title, List<Map<String, Object>> rawItems, Double fromTable) {
        UserProfile profile = profile(login);
        if (source == null || !SAVED_SOURCES.contains(source)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "source must be PHOTO, TEXT, MENU or USUAL.");
        }
        List<Item> items = items(rawItems, FoodLog.PHOTO.equals(source));
        Entry entry = view(store(profile, date(clientDate), slot(slot), source, title, items, fromTable));
        logPortionEdits(source, rawItems, entry.id());
        return entry;
    }

    /**
     * How far the suggested weights were from what the user saved: the real portion error, which no
     * offline set measures. For weights adjusted to the user's own portions it also says how far off the
     * photo's weight and the adjusted one were, which shows whether adjusting helps. Counts and ratios
     * only, never food names.
     */
    static String portionEdits(List<Map<String, Object>> rawItems) {
        int suggested = 0;
        int changed = 0;
        long swapped = rawItems.stream().filter(r -> r.get("readAs") instanceof String).count();
        List<Double> ratios = new ArrayList<>();
        List<Double> photoOff = new ArrayList<>();
        List<Double> shownOff = new ArrayList<>();
        for (Map<String, Object> r : rawItems) {
            if (r.get("estimatedGrams") instanceof Number e && e.doubleValue() > 0 && r.get("grams") instanceof Number g) {
                suggested++;
                double ratio = g.doubleValue() / e.doubleValue();
                ratios.add(ratio);
                if (Math.abs(ratio - 1) > 0.02) {
                    changed++;
                }
                if (r.get("learnedFrom") instanceof Number n && n.intValue() > 0 && r.get("modelGrams") instanceof Number m && g.doubleValue() > 0) {
                    photoOff.add(Math.abs(m.doubleValue() / g.doubleValue() - 1));
                    shownOff.add(Math.abs(e.doubleValue() / g.doubleValue() - 1));
                }
            }
        }
        if (suggested == 0) {
            return null;
        }
        String edits = String.format(java.util.Locale.ROOT, "items=%d changed=%d median_ratio=%.2f", suggested, changed, median(ratios));
        if (swapped > 0) {
            edits += " swapped=" + swapped;
        }
        return photoOff.isEmpty()
            ? edits
            : edits + String.format(java.util.Locale.ROOT, " personal=%d photo_off=%.2f shown_off=%.2f", photoOff.size(), median(photoOff), median(shownOff));
    }

    private static double median(List<Double> values) {
        List<Double> sorted = values.stream().sorted().toList();
        int middle = sorted.size() / 2;
        return sorted.size() % 2 == 1 ? sorted.get(middle) : (sorted.get(middle - 1) + sorted.get(middle)) / 2;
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
        return store(profile, date, slot(slot), FoodLog.COACH, null, items(rawItems, false), fromTable);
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

    /**
     * The items as sent, checked: names, sensible weights and numbers, at most 12.
     *
     * @param fromPhoto whether to keep the weight the photo was read as, to learn the user's portions
     */
    List<Item> items(List<Map<String, Object>> raw, boolean fromPhoto) {
        if (raw == null || raw.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Add at least one food.");
        }
        if (raw.size() > MAX_ITEMS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "At most " + MAX_ITEMS + " foods per entry.");
        }
        List<Item> items = new ArrayList<>();
        for (Map<String, Object> r : raw) {
            // no quotes or backslashes, so twelve of the longest names still fit the column
            String name = r.get("name") instanceof String n ? plain(n) : "";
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
            String food = cut(r.get("match"), 60);
            // a food the user put in place of what was read: its weight says nothing about reading either food
            String readAs = fromPhoto ? cut(r.get("readAs"), 60) : null;
            if (readAs != null) {
                readAs = readAs.toLowerCase(java.util.Locale.ROOT);
            }
            Double read = fromPhoto && grams != null && readAs == null ? weight(r.get("modelGrams")) : null;
            Double shown = weight(r.get("estimatedGrams"));
            items.add(
                new Item(
                    name.length() > 60 ? name.substring(0, 60) : name,
                    grams == null ? null : round1(grams),
                    (int) Math.round(kcal),
                    round1(protein),
                    round1(carb),
                    round1(fat),
                    source,
                    food,
                    read,
                    read == null || shown == null ? null : Math.abs(grams / shown - 1) > 0.02,
                    readAs
                )
            );
        }
        return items;
    }

    private static String plain(String text) {
        return text.replace('"', '\'').replace('\\', '/').strip();
    }

    /** The text, at most this long; null when there is none. */
    private static String cut(Object value, int most) {
        String text = value instanceof String s ? plain(s) : "";
        return text.isEmpty() ? null : text.substring(0, Math.min(most, text.length()));
    }

    private static Double weight(Object value) {
        return value instanceof Number n && n.doubleValue() >= 0.1 && n.doubleValue() <= 2000 ? round1(n.doubleValue()) : null;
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
            itemsOf(log),
            log.getCreatedAt()
        );
    }

    private List<Item> itemsOf(FoodLog log) {
        try {
            return log.getItemsJson() == null ? List.of() : objectMapper.readValue(log.getItemsJson(), new TypeReference<List<Item>>() {});
        } catch (JsonProcessingException e) {
            return List.of();
        }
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
