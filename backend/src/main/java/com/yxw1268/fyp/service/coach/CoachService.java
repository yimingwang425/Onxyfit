package com.yxw1268.fyp.service.coach;

import com.yxw1268.fyp.domain.CoachAction;
import com.yxw1268.fyp.domain.CoachMessage;
import com.yxw1268.fyp.domain.CoachNote;
import com.yxw1268.fyp.domain.ProgressLog;
import com.yxw1268.fyp.domain.UserProfile;
import com.yxw1268.fyp.domain.enumeration.AiFeature;
import com.yxw1268.fyp.repository.CoachActionRepository;
import com.yxw1268.fyp.repository.CoachMessageRepository;
import com.yxw1268.fyp.repository.CoachNoteRepository;
import com.yxw1268.fyp.repository.ProgressLogRepository;
import com.yxw1268.fyp.repository.UserProfileRepository;
import com.yxw1268.fyp.service.AiConsent;
import com.yxw1268.fyp.service.AiFeedbackService;
import com.yxw1268.fyp.service.MlServiceClient;
import com.yxw1268.fyp.service.PlanService;
import com.yxw1268.fyp.service.billing.BillingService;
import com.yxw1268.fyp.service.dto.PlanDTO;
import com.yxw1268.fyp.service.plan.Lang;
import com.yxw1268.fyp.service.plan.DayTarget;
import com.yxw1268.fyp.service.plan.PlanDetails;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The coach: a conversation about the user's own plan and progress, in their language.
 *
 * <p>Each message is one turn. The meal service decides the next step with the model; this service
 * runs every tool call through {@link CoachTools}, which checks it and decides what may change at
 * once, and loops until the model replies (at most {@link #MAX_STEPS} steps). The conversation,
 * every change, and the notes are stored, so the coach remembers across sessions and devices, and
 * every change can be traced and undone.
 */
@Service
@Transactional
public class CoachService {

    private static final Logger LOG = LoggerFactory.getLogger(CoachService.class);

    public static final int MAX_MESSAGE_LENGTH = 500;
    public static final int DAILY_MESSAGE_LIMIT = 60;
    /** The kind of a reply that stands in for one the free plan does not include. */
    public static final String PRO_REQUIRED = "pro_required";
    static final int MAX_STEPS = 4;
    static final int HISTORY_MESSAGES = 12;
    static final Duration HISTORY_WINDOW = Duration.ofDays(2);
    static final Duration RETENTION = Duration.ofDays(90);
    static final int HISTORY_PAGE = 60;

    static final String NO_PROFILE = "Please complete your profile first.";

    /** A change shown under a reply, with what the user can still do about it. */
    public record ActionView(
        Long id,
        String tool,
        String status,
        String title,
        List<String> lines,
        Object meal,
        boolean confirmable,
        boolean undoable,
        String traceId
    ) {}

    public record MessageView(
        Long id,
        String sender,
        String text,
        String kind,
        List<String> suggestions,
        String page,
        List<ActionView> actions,
        String traceId,
        Instant createdAt
    ) {}

    /** What confirming, declining or undoing did. */
    public record ActionResult(boolean ok, String text, ActionView action, PlanDTO plan) {}

    public record NoteView(Long id, String category, String text, Instant createdAt, Instant expiresAt) {}

    /** A prompt shown on the home screen, from fixed rules: no model involved. */
    public record Nudge(String id, String text, List<String> suggestions) {}

    private final CoachTools tools;
    private final MlServiceClient mlServiceClient;
    private final UserProfileRepository userProfileRepository;
    private final CoachMessageRepository messageRepository;
    private final CoachActionRepository actionRepository;
    private final CoachNoteRepository noteRepository;
    private final ProgressLogRepository progressLogRepository;
    private final PlanService planService;
    private final AiFeedbackService aiFeedbackService;
    private final BillingService billingService;

    public CoachService(
        CoachTools tools,
        MlServiceClient mlServiceClient,
        UserProfileRepository userProfileRepository,
        CoachMessageRepository messageRepository,
        CoachActionRepository actionRepository,
        CoachNoteRepository noteRepository,
        ProgressLogRepository progressLogRepository,
        PlanService planService,
        AiFeedbackService aiFeedbackService,
        BillingService billingService
    ) {
        this.billingService = billingService;
        this.tools = tools;
        this.mlServiceClient = mlServiceClient;
        this.userProfileRepository = userProfileRepository;
        this.messageRepository = messageRepository;
        this.actionRepository = actionRepository;
        this.noteRepository = noteRepository;
        this.progressLogRepository = progressLogRepository;
        this.planService = planService;
        this.aiFeedbackService = aiFeedbackService;
    }

    // ------------------------------------------------------------------ a turn

    /**
     * Handle one message from the user and return the coach's reply.
     *
     * @param clientDate the user's local date, so "today" is theirs; ignored if more than a day from the server's
     */
    public MessageView send(String login, String text, LocalDate clientDate) {
        String message = text == null ? "" : text.strip();
        boolean zh = isChinese(message);
        if (message.isEmpty()) {
            return transientReply(zh ? "想聊点什么？" : "What would you like to talk about?", "clarify");
        }
        if (message.length() > MAX_MESSAGE_LENGTH) {
            return transientReply(zh ? "这条消息太长了，用一两句话说就好。" : "That message is too long. Please say it in a sentence or two.", "clarify");
        }
        Optional<UserProfile> profileOpt = userProfileRepository.findOneByUserLogin(login);
        if (profileOpt.isEmpty()) {
            return transientReply(NO_PROFILE, "decline");
        }
        UserProfile profile = profileOpt.orElseThrow();
        AiConsent consent = AiConsent.require(profile);
        Instant dayStart = LocalDate.now(ZoneOffset.UTC).atStartOfDay(ZoneOffset.UTC).toInstant();
        if (messageRepository.countByProfileIdAndSenderAndCreatedAtAfter(profile.getId(), CoachMessage.USER, dayStart) >= DAILY_MESSAGE_LIMIT) {
            return transientReply(
                zh ? "今天的消息数已经用完了，明天会重置。打卡和计划页面照常可用。" : "You've reached today's message limit. It resets tomorrow; the rest of the app works as usual.",
                "limit"
            );
        }
        int free = billingService.freeCoachMessagesPerDay();
        if (
            !billingService.isPro(login) &&
            messageRepository.countByProfileIdAndSenderAndCreatedAtAfter(profile.getId(), CoachMessage.USER, dayStart) >= free
        ) {
            return transientReply(
                zh
                    ? "免费版每天可以和教练聊 " + free + " 条，今天的已经用完了。打卡、记录和计划照常可用；升级 Pro 可以不限次数。"
                    : "The free plan includes " + free + " coach messages a day, and today's are used. Logging and your plan work as usual; Pro has no limit.",
                PRO_REQUIRED
            );
        }

        LocalDate today = localDate(clientDate);
        List<Map<String, Object>> history = recentHistory(profile);
        saveMessage(profile, CoachMessage.USER, message, null, null, null);

        String traceId = UUID.randomUUID().toString();
        Map<String, Object> context = tools.context(profile, today);
        List<Map<String, Object>> steps = new ArrayList<>();
        List<CoachAction> actions = new ArrayList<>();
        Map<String, Object> reply = null;
        String page = null;
        boolean proposed = false;
        long started = System.nanoTime();

        for (int step = 0; step < MAX_STEPS && reply == null; step++) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("context", context);
            body.put("history", history);
            body.put("message", message);
            body.put("steps", steps);
            body.put("final", step == MAX_STEPS - 1);
            Map<String, Object> next;
            try {
                next = mlServiceClient.coachStep(consent, body, traceId);
            } catch (RuntimeException e) {
                LOG.warn("Coach step failed: {}", e.getMessage());
                break;
            }
            if ("reply".equals(next.get("type"))) {
                reply = next;
                break;
            }
            if (!"tool_calls".equals(next.get("type")) || !(next.get("calls") instanceof List<?> calls) || calls.isEmpty()) {
                break;
            }
            List<Map<String, Object>> made = new ArrayList<>();
            Map<String, Object> results = new LinkedHashMap<>();
            boolean allApplied = true;
            for (Object raw : calls) {
                if (!(raw instanceof Map<?, ?> call) || !(call.get("id") instanceof String id) || !(call.get("name") instanceof String name)) {
                    continue;
                }
                @SuppressWarnings("unchecked")
                Map<String, Object> args = call.get("arguments") instanceof Map<?, ?> a ? (Map<String, Object>) a : Map.of();
                CoachTools.Outcome outcome = tools.execute(name, args, profile, today, traceId, !proposed);
                if (outcome.action() != null) {
                    actions.add(outcome.action());
                    proposed |= CoachAction.PENDING.equals(outcome.action().getStatus());
                }
                if (outcome.page() != null) {
                    page = outcome.page();
                }
                allApplied &= outcome.action() != null && CoachAction.APPLIED.equals(outcome.action().getStatus());
                made.add(Map.of("id", id, "name", name, "arguments", args));
                results.put(id, outcome.result());
            }
            steps.add(Map.of("calls", made, "results", results));
            // the model already wrote its reply alongside changes that applied as expected
            if (allApplied && next.get("reply") instanceof Map<?, ?> attached) {
                @SuppressWarnings("unchecked")
                Map<String, Object> attachedReply = (Map<String, Object>) attached;
                reply = attachedReply;
            }
        }

        String kind;
        String replyText;
        List<String> suggestions = List.of();
        if (reply != null && reply.get("text") instanceof String t && !t.isBlank()) {
            kind = reply.get("kind") instanceof String k ? k : "answer";
            replyText = t;
            suggestions = reply.get("suggestions") instanceof List<?> list
                ? list.stream().filter(String.class::isInstance).map(String.class::cast).limit(3).toList()
                : List.of();
            if (page == null && reply.get("page") instanceof String p && CoachTools.PAGES.contains(p)) {
                page = p;
            }
        } else {
            kind = "unavailable";
            replyText = actions.isEmpty()
                ? (zh ? "教练暂时连不上，请稍后再试。" : "The coach isn't available right now. Please try again in a moment.")
                : (zh ? "教练暂时连不上，不过下面这些已经处理好了。" : "The coach isn't available right now, but the changes below went through.");
        }
        LOG.info(
            "coach_turn trace_id={} steps={} kind={} actions={} ms={}",
            traceId,
            steps.size() + (reply != null ? 1 : 0),
            kind,
            actions.stream().map(a -> a.getTool() + ":" + a.getStatus()).collect(Collectors.joining(",")),
            (System.nanoTime() - started) / 1_000_000
        );

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("suggestions", suggestions);
        payload.put("page", page);
        payload.put("actionIds", actions.stream().map(CoachAction::getId).toList());
        CoachMessage saved = saveMessage(profile, CoachMessage.COACH, replyText, kind, tools.json(payload), traceId);
        for (CoachAction action : actions) {
            action.setMessageId(saved.getId());
            actionRepository.save(action);
        }
        return view(saved, actions);
    }

    private List<Map<String, Object>> recentHistory(UserProfile profile) {
        List<CoachMessage> recent = new ArrayList<>(
            messageRepository.findByProfileIdAndCreatedAtAfterOrderByCreatedAtDescIdDesc(
                profile.getId(),
                Instant.now().minus(HISTORY_WINDOW),
                PageRequest.of(0, HISTORY_MESSAGES)
            )
        );
        Collections.reverse(recent);
        List<Map<String, Object>> history = new ArrayList<>();
        for (CoachMessage m : recent) {
            if ("limit".equals(m.getKind()) || "unavailable".equals(m.getKind())) {
                continue;
            }
            history.add(Map.of("role", CoachMessage.USER.equals(m.getSender()) ? "user" : "assistant", "text", m.getContent()));
        }
        return history;
    }

    // ------------------------------------------------------------------ the conversation and notes

    @Transactional(readOnly = true)
    public List<MessageView> history(String login) {
        Optional<UserProfile> profile = userProfileRepository.findOneByUserLogin(login);
        if (profile.isEmpty()) {
            return List.of();
        }
        List<CoachMessage> messages = new ArrayList<>(
            messageRepository.findByProfileIdAndCreatedAtAfterOrderByCreatedAtDescIdDesc(
                profile.orElseThrow().getId(),
                Instant.now().minus(RETENTION),
                PageRequest.of(0, HISTORY_PAGE)
            )
        );
        Collections.reverse(messages);
        List<Long> ids = messages.stream().map(CoachMessage::getId).toList();
        Map<Long, List<CoachAction>> byMessage = ids.isEmpty()
            ? Map.of()
            : actionRepository.findByMessageIdIn(ids).stream().collect(Collectors.groupingBy(CoachAction::getMessageId));
        return messages.stream().map(m -> view(m, byMessage.getOrDefault(m.getId(), List.of()))).toList();
    }

    @Transactional(readOnly = true)
    public List<NoteView> notes(String login) {
        return userProfileRepository
            .findOneByUserLogin(login)
            .map(profile -> noteRepository.findCurrent(profile.getId(), Instant.now()).stream().map(CoachService::noteView).toList())
            .orElse(List.of());
    }

    public boolean deleteNote(String login, Long id) {
        Optional<CoachNote> note = userProfileRepository.findOneByUserLogin(login).flatMap(p -> noteRepository.findByIdAndProfileId(id, p.getId()));
        note.ifPresent(noteRepository::delete);
        return note.isPresent();
    }

    // ------------------------------------------------------------------ what the user does with a change

    public ActionResult confirm(String login, Long actionId) {
        Optional<UserProfile> profileOpt = userProfileRepository.findOneByUserLogin(login);
        Optional<CoachAction> actionOpt = profileOpt.flatMap(p -> actionRepository.findByIdAndProfileId(actionId, p.getId()));
        Lang l = profileOpt.map(p -> Lang.of(p.getLocale())).orElse(Lang.EN);
        if (actionOpt.isEmpty()) {
            return new ActionResult(false, l.pick("That suggestion is no longer available.", "这个建议已失效。"), null, null);
        }
        CoachAction action = actionOpt.orElseThrow();
        UserProfile profile = profileOpt.orElseThrow();
        if (!isConfirmable(action)) {
            if (CoachAction.PENDING.equals(action.getStatus())) {
                action.setStatus(CoachAction.EXPIRED);
                actionRepository.save(action);
            }
            return new ActionResult(false, l.pick("That suggestion is no longer available. Please ask again.", "这个建议已失效，请再问一次。"), actionView(action), null);
        }
        CoachTools.Applied applied = tools.apply(action, profile);
        action.setStatus(applied.ok() ? CoachAction.CONFIRMED : CoachAction.FAILED);
        if (applied.ok() && "log_checkin".equals(action.getTool())) {
            action.setExpiresAt(Instant.now().plus(CoachTools.UNDO_WINDOW));
        }
        actionRepository.save(action);
        if (applied.ok()) {
            recordOutcome(profile, action, true);
        }
        return new ActionResult(applied.ok(), applied.text(), actionView(action), applied.plan());
    }

    public ActionResult decline(String login, Long actionId) {
        Optional<UserProfile> profileOpt = userProfileRepository.findOneByUserLogin(login);
        Optional<CoachAction> actionOpt = profileOpt.flatMap(p -> actionRepository.findByIdAndProfileId(actionId, p.getId()));
        Lang l = profileOpt.map(p -> Lang.of(p.getLocale())).orElse(Lang.EN);
        if (actionOpt.isEmpty()) {
            return new ActionResult(false, l.pick("Nothing was changed.", "没有任何改动。"), null, null);
        }
        CoachAction action = actionOpt.orElseThrow();
        if (CoachAction.PENDING.equals(action.getStatus())) {
            action.setStatus(CoachAction.DECLINED);
            actionRepository.save(action);
            // how often proposals are turned down is the clearest sign of how good they are
            recordOutcome(profileOpt.orElseThrow(), action, false);
        }
        return new ActionResult(true, l.pick("No problem, nothing was changed.", "好的，没有改动。"), actionView(action), null);
    }

    public ActionResult undo(String login, Long actionId) {
        Optional<UserProfile> profileOpt = userProfileRepository.findOneByUserLogin(login);
        Optional<CoachAction> actionOpt = profileOpt.flatMap(p -> actionRepository.findByIdAndProfileId(actionId, p.getId()));
        Lang l = profileOpt.map(p -> Lang.of(p.getLocale())).orElse(Lang.EN);
        String tooLate = l.pick("That can no longer be undone.", "已经无法撤销了。");
        if (actionOpt.isEmpty()) {
            return new ActionResult(false, l.pick("There is nothing to undo.", "没有可以撤销的。"), null, null);
        }
        CoachAction action = actionOpt.orElseThrow();
        if (!isUndoable(action)) {
            return new ActionResult(false, tooLate, actionView(action), null);
        }
        UserProfile profile = profileOpt.orElseThrow();
        if (!tools.undo(action, profile)) {
            return new ActionResult(false, tooLate, actionView(action), null);
        }
        action.setStatus(CoachAction.UNDONE);
        actionRepository.save(action);
        try {
            aiFeedbackService.recordUndo(
                profile,
                switch (action.getTool()) {
                    case "log_checkin" -> AiFeature.CHECKIN;
                    case "log_food" -> AiFeature.FOOD_LOG;
                    case "rebalance_today" -> AiFeature.PLAN_REPAIR;
                    case "adjust_today" -> AiFeature.TRAINING_REPAIR;
                    default -> AiFeature.MEMORY;
                },
                action.getTool(),
                String.valueOf(action.getId()),
                action.getTraceId()
            );
        } catch (RuntimeException e) {
            LOG.warn("Could not record undo: {}", e.getMessage());
        }
        return new ActionResult(true, l.pick("Undone.", "已撤销。"), actionView(action), null);
    }

    private void recordOutcome(UserProfile profile, CoachAction action, boolean accepted) {
        AiFeature feature =
            switch (action.getTool()) {
                case "swap_meal" -> AiFeature.MEAL_SWAP;
                case "set_week_constraint" -> AiFeature.WEEK_CONSTRAINT;
                case "log_checkin" -> AiFeature.CHECKIN;
                case "rebalance_today" -> AiFeature.PLAN_REPAIR;
                case "adjust_today" -> AiFeature.TRAINING_REPAIR;
                default -> AiFeature.PREFERENCES;
            };
        Map<String, Object> preview = tools.map(action.getPreviewJson());
        String subject = preview.get("meal") instanceof Map<?, ?> meal && meal.get("name") instanceof String name
            ? name
            : String.valueOf(preview.getOrDefault("title", action.getTool()));
        try {
            aiFeedbackService.recordOutcome(profile, feature, accepted, subject, String.valueOf(action.getId()), action.getTraceId());
        } catch (RuntimeException e) {
            // feedback is for measuring, never a reason for the user's action to fail
            LOG.warn("Could not record proposal outcome: {}", e.getMessage());
        }
    }

    // ------------------------------------------------------------------ the home screen

    /**
     * One thing worth raising today, or nothing. Fixed rules, most useful first: ask after an
     * injury the user mentioned a while ago, remind them to weigh in after a few days without,
     * then today's workout if it is not logged yet.
     */
    @Transactional(readOnly = true)
    public Optional<Nudge> nudge(String login, LocalDate clientDate) {
        Optional<UserProfile> profileOpt = userProfileRepository.findOneByUserLogin(login);
        if (profileOpt.isEmpty()) {
            return Optional.empty();
        }
        // following up unprompted is part of Pro
        if (!billingService.isPro(login)) {
            return Optional.empty();
        }
        UserProfile profile = profileOpt.orElseThrow();
        LocalDate today = localDate(clientDate);
        Instant now = Instant.now();
        Lang lang = Lang.of(profile.getLocale());

        for (CoachNote note : noteRepository.findCurrent(profile.getId(), now)) {
            long days = ChronoUnit.DAYS.between(note.getCreatedAt(), now);
            if ("INJURY".equals(note.getCategory()) && days >= 7) {
                return Optional.of(
                    new Nudge(
                        "injury-" + note.getId() + "-" + today,
                        lang.format("It's been %d days since you mentioned: \"%s\". How is it now?", "%d 天前你提到：「%s」。现在怎么样了？", days, note.getContent()),
                        List.of(lang.pick("It's better now, you can forget it", "已经好了，可以忘掉了"), lang.pick("Still not right", "还没好"))
                    )
                );
            }
        }

        List<ProgressLog> logs = progressLogRepository.findAllByProfileIdAndLogDateGreaterThanEqualOrderByLogDateAsc(profile.getId(), today.minusDays(60));
        Optional<Nudge> missed = missedSession(profile, today, logs, lang);
        if (missed.isPresent()) {
            return missed;
        }
        Optional<LocalDate> lastWeighIn = logs.stream().filter(l -> l.getWeightKg() != null && !l.getLogDate().isAfter(today)).map(ProgressLog::getLogDate).reduce((a, b) -> b);
        if (lastWeighIn.isPresent()) {
            long days = ChronoUnit.DAYS.between(lastWeighIn.orElseThrow(), today);
            if (days >= 3) {
                return Optional.of(
                    new Nudge(
                        "weigh-" + today,
                        lang.format(
                            "Your last weigh-in was %d days ago. A quick one keeps your plan accurate.",
                            "上次称重是 %d 天前。称一下，计划会更准。",
                            days
                        ),
                        List.of(lang.pick("Log my weight", "记录体重"))
                    )
                );
            }
        }

        Optional<PlanDetails> details = planService.currentDetails(profile);
        if (details.isPresent() && details.orElseThrow().days() != null) {
            int index = CoachTools.dayIndex(today);
            Optional<DayTarget> day = details.orElseThrow().days().stream().filter(d -> d.day() == index).findFirst();
            boolean done = logs.stream().anyMatch(l -> l.getLogDate().equals(today) && Boolean.TRUE.equals(l.getCompletedWorkout()));
            if (day.isPresent() && day.orElseThrow().training() && !done) {
                return Optional.of(
                    new Nudge(
                        "workout-" + today,
                        lang.format(
                            "Today is %s day. Tell me when it's done, or if today doesn't work.",
                            "今天是%s训练日。练完告诉我，今天练不了也说一声。",
                            lang.session(day.orElseThrow().session())
                        ),
                        List.of(
                            lang.pick("Done with today's workout", "今天练完了"),
                            lang.pick("Only 30 minutes today", "今天只有 30 分钟"),
                            lang.pick("I can't train today", "今天练不了")
                        )
                    )
                );
            }
        }
        return Optional.empty();
    }

    /**
     * Yesterday had a session the user neither did nor called off: offer to move it to the next
     * rest day of this plan week, or let it go. Only within the week (Sunday to Saturday), since
     * next week's plan is built fresh.
     */
    public Optional<Nudge> missedSession(UserProfile profile, LocalDate today, List<ProgressLog> logs, Lang lang) {
        int todayIndex = CoachTools.dayIndex(today);
        LocalDate yesterday = today.minusDays(1);
        // nothing was missed by someone who only joined yesterday or today
        boolean joinedBefore = profile.getCreatedAt() != null && LocalDate.ofInstant(profile.getCreatedAt(), ZoneOffset.UTC).isBefore(yesterday);
        if (todayIndex == 0 || !joinedBefore) {
            return Optional.empty();
        }
        Optional<PlanDetails> details = planService.currentDetails(profile);
        if (details.isEmpty() || details.orElseThrow().days() == null) {
            return Optional.empty();
        }
        Optional<DayTarget> planned = details.orElseThrow().days().stream().filter(d -> d.day() == todayIndex - 1 && d.training()).findFirst();
        Optional<ProgressLog> log = logs.stream().filter(l -> l.getLogDate().equals(yesterday)).findFirst();
        boolean calledOff = log.map(l -> Boolean.TRUE.equals(l.getWorkoutSkipped())).orElse(false);
        if (planned.isEmpty() || calledOff || tools.trainedOn(profile, yesterday)) {
            return Optional.empty();
        }
        // the first rest day from today to Saturday
        Optional<DayTarget> rest = details
            .orElseThrow()
            .days()
            .stream()
            .filter(d -> d.day() >= todayIndex && !d.training())
            .min(java.util.Comparator.comparingInt(DayTarget::day));
        String session = lang.session(planned.orElseThrow().session());
        List<String> options = new ArrayList<>();
        rest.ifPresent(r ->
            options.add(
                r.day() == todayIndex
                    ? lang.pick("Do it today instead", "今天补上")
                    : lang.format("Move it to %s", "挪到%s", lang.day(r.day()))
            )
        );
        options.add(lang.pick("Let it go this week", "这周就算了"));
        return Optional.of(
            new Nudge(
                "missed-" + yesterday,
                rest.isPresent()
                    ? lang.format(
                        "Yesterday's %s session didn't happen. Want to move it to a rest day this week?",
                        "昨天的%s训练没练。要挪到本周的休息日吗？",
                        session
                    )
                    : lang.format(
                        "Yesterday's %s session didn't happen. There's no rest day left this week to move it to, so let it go: the plan carries on.",
                        "昨天的%s训练没练。本周没有剩下的休息日可以挪了，就跳过吧，计划照常继续。",
                        session
                    ),
                options
            )
        );
    }

    // ------------------------------------------------------------------ housekeeping

    /** Everything the coach holds about a profile, for account deletion. */
    public void deleteAllOf(Long profileId) {
        actionRepository.deleteAllByProfileId(profileId);
        messageRepository.deleteAllByProfileId(profileId);
        noteRepository.deleteAllByProfileId(profileId);
    }

    /**
     * For each tool over the last {@code days} days: how many changes ended in each status, and
     * the share of proposals confirmed and of changes made at once that the user undid.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> actionStats(int days) {
        Map<String, Map<String, Long>> byTool = new java.util.TreeMap<>();
        for (Object[] row : actionRepository.countByToolAndStatus(Instant.now().minus(Duration.ofDays(days)))) {
            byTool.computeIfAbsent((String) row[0], t -> new java.util.TreeMap<>()).put((String) row[1], (Long) row[2]);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        byTool.forEach((tool, counts) -> {
            Map<String, Object> entry = new LinkedHashMap<>(counts);
            long confirmed = counts.getOrDefault(CoachAction.CONFIRMED, 0L);
            long declined = counts.getOrDefault(CoachAction.DECLINED, 0L);
            long applied = counts.getOrDefault(CoachAction.APPLIED, 0L);
            long undone = counts.getOrDefault(CoachAction.UNDONE, 0L);
            if (confirmed + declined > 0) {
                entry.put("confirmRate", Math.round(10000.0 * confirmed / (confirmed + declined)) / 10000.0);
            }
            if (applied + undone > 0) {
                entry.put("undoRate", Math.round(10000.0 * undone / (applied + undone)) / 10000.0);
            }
            out.put(tool, entry);
        });
        return out;
    }

    /** Conversations and changes are kept for 90 days; notes until they expire or are deleted. */
    @Scheduled(cron = "0 17 3 * * *")
    public void deleteOldData() {
        Instant before = Instant.now().minus(RETENTION);
        int actions = actionRepository.deleteOlderThan(before);
        int messages = messageRepository.deleteOlderThan(before);
        int notes = noteRepository.deleteExpired(Instant.now());
        LOG.info("Coach retention: deleted {} messages, {} actions, {} expired notes", messages, actions, notes);
    }

    // ------------------------------------------------------------------ helpers

    private CoachMessage saveMessage(UserProfile profile, String sender, String text, String kind, String payload, String traceId) {
        CoachMessage m = new CoachMessage();
        m.setProfile(profile);
        m.setSender(sender);
        m.setContent(text.length() > 2000 ? text.substring(0, 2000) : text);
        m.setKind(kind);
        m.setPayloadJson(payload);
        m.setTraceId(traceId);
        m.setCreatedAt(Instant.now());
        return messageRepository.save(m);
    }

    /** A reply that is not part of the conversation (a limit, an empty message): not stored. */
    private static MessageView transientReply(String text, String kind) {
        return new MessageView(null, CoachMessage.COACH, text, kind, List.of(), null, List.of(), null, Instant.now());
    }

    private MessageView view(CoachMessage m, List<CoachAction> actions) {
        Map<String, Object> payload = tools.map(m.getPayloadJson());
        List<Long> order = payload.get("actionIds") instanceof List<?> ids
            ? ids.stream().filter(Number.class::isInstance).map(n -> ((Number) n).longValue()).toList()
            : List.of();
        Map<Long, CoachAction> byId = actions.stream().collect(Collectors.toMap(CoachAction::getId, Function.identity(), (a, b) -> a, HashMap::new));
        List<ActionView> views = new ArrayList<>();
        for (Long id : order) {
            Optional.ofNullable(byId.remove(id)).map(this::actionView).ifPresent(views::add);
        }
        byId.values().stream().map(this::actionView).forEach(views::add);
        List<String> suggestions = payload.get("suggestions") instanceof List<?> list
            ? list.stream().filter(String.class::isInstance).map(String.class::cast).toList()
            : List.of();
        return new MessageView(
            m.getId(),
            m.getSender(),
            m.getContent(),
            m.getKind(),
            suggestions,
            payload.get("page") instanceof String p ? p : null,
            views,
            m.getTraceId(),
            m.getCreatedAt()
        );
    }

    public ActionView actionView(CoachAction action) {
        Map<String, Object> preview = tools.map(action.getPreviewJson());
        boolean expired = CoachAction.PENDING.equals(action.getStatus()) && !isConfirmable(action);
        List<String> lines = preview.get("lines") instanceof List<?> l ? l.stream().map(String::valueOf).toList() : List.of();
        return new ActionView(
            action.getId(),
            action.getTool(),
            expired ? CoachAction.EXPIRED : action.getStatus(),
            preview.get("title") instanceof String t ? t : action.getTool(),
            lines,
            preview.get("meal"),
            isConfirmable(action),
            isUndoable(action),
            action.getTraceId()
        );
    }

    private static boolean isConfirmable(CoachAction action) {
        return CoachAction.PENDING.equals(action.getStatus()) && action.getExpiresAt() != null && action.getExpiresAt().isAfter(Instant.now());
    }

    private static boolean isUndoable(CoachAction action) {
        return (
            // a repaired or adjusted day can be put back to the plan; other confirmed changes are reversed by asking
            (CoachTools.AUTO_WRITES.contains(action.getTool()) || CoachTools.UNDOABLE_CHANGES.contains(action.getTool())) &&
            (CoachAction.APPLIED.equals(action.getStatus()) || CoachAction.CONFIRMED.equals(action.getStatus())) &&
            action.getUndoJson() != null &&
            action.getExpiresAt() != null &&
            action.getExpiresAt().isAfter(Instant.now())
        );
    }

    private static NoteView noteView(CoachNote n) {
        return new NoteView(n.getId(), n.getCategory(), n.getContent(), n.getCreatedAt(), n.getExpiresAt());
    }

    /** The user's date if the app sent a plausible one, otherwise the server's. */
    static LocalDate localDate(LocalDate clientDate) {
        LocalDate server = LocalDate.now(ZoneOffset.UTC);
        return clientDate != null && Math.abs(ChronoUnit.DAYS.between(server, clientDate)) <= 1 ? clientDate : server;
    }

    static boolean isChinese(String text) {
        return text != null && text.codePoints().anyMatch(c -> c >= 0x3400 && c <= 0x9fff);
    }
}
