package com.yxw1268.fyp.web.rest;

import com.yxw1268.fyp.domain.UserProfile;
import com.yxw1268.fyp.repository.PlanRepository;
import com.yxw1268.fyp.repository.ProgressLogRepository;
import com.yxw1268.fyp.repository.UserProfileRepository;
import com.yxw1268.fyp.security.AuthoritiesConstants;
import com.yxw1268.fyp.security.SecurityUtils;
import com.yxw1268.fyp.service.ProgressLogService;
import com.yxw1268.fyp.service.dto.ProgressLogDTO;
import com.yxw1268.fyp.service.dto.UserProfileDTO;
import com.yxw1268.fyp.web.rest.errors.BadRequestAlertException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import tech.jhipster.web.util.HeaderUtil;
import tech.jhipster.web.util.PaginationUtil;
import tech.jhipster.web.util.ResponseUtil;

/**
 * REST controller for managing {@link com.yxw1268.fyp.domain.ProgressLog}.
 */
@RestController
@RequestMapping("/api/progress-logs")
public class ProgressLogResource {

    private static final Logger LOG = LoggerFactory.getLogger(ProgressLogResource.class);

    private static final String ENTITY_NAME = "progressLog";

    private static final BigDecimal MIN_WEIGHT_KG = BigDecimal.valueOf(20);
    private static final BigDecimal MAX_WEIGHT_KG = BigDecimal.valueOf(400);
    private static final BigDecimal MIN_WAIST_CM = BigDecimal.valueOf(40);
    private static final BigDecimal MAX_WAIST_CM = BigDecimal.valueOf(250);
    private static final int MAX_RECENT_DAYS = 180;
    private static final java.util.Set<String> MOODS = java.util.Set.of("Energetic", "Neutral", "Tired", "Stressed");

    @Value("${jhipster.clientApp.name}")
    private String applicationName;

    private final ProgressLogService progressLogService;

    private final ProgressLogRepository progressLogRepository;

    private final UserProfileRepository userProfileRepository;

    private final PlanRepository planRepository;

    private final com.yxw1268.fyp.service.PlanService planService;

    public ProgressLogResource(
        ProgressLogService progressLogService,
        ProgressLogRepository progressLogRepository,
        UserProfileRepository userProfileRepository,
        PlanRepository planRepository,
        com.yxw1268.fyp.service.PlanService planService
    ) {
        this.planService = planService;
        this.progressLogService = progressLogService;
        this.progressLogRepository = progressLogRepository;
        this.userProfileRepository = userProfileRepository;
        this.planRepository = planRepository;
    }

    /**
     * {@code POST  /progress-logs} : Create a new progressLog.
     *
     * @param progressLogDTO the progressLogDTO to create.
     * @return the {@link ResponseEntity} with status {@code 201 (Created)} and with body the new progressLogDTO, or with status {@code 400 (Bad Request)} if the progressLog has already an ID.
     * @throws URISyntaxException if the Location URI syntax is incorrect.
     */
    @PostMapping("")
    public ResponseEntity<ProgressLogDTO> createProgressLog(@Valid @RequestBody ProgressLogDTO progressLogDTO) throws URISyntaxException {
        LOG.debug("REST request to save ProgressLog : {}", progressLogDTO);
        if (progressLogDTO.getId() != null) {
            throw new BadRequestAlertException("A new progressLog cannot already have an ID", ENTITY_NAME, "idexists");
        }
        bindToCurrentUser(progressLogDTO);
        progressLogDTO = progressLogService.save(progressLogDTO);
        return ResponseEntity.created(new URI("/api/progress-logs/" + progressLogDTO.getId()))
            .headers(HeaderUtil.createEntityCreationAlert(applicationName, true, ENTITY_NAME, progressLogDTO.getId().toString()))
            .body(progressLogDTO);
    }

    /**
     * {@code PUT  /progress-logs/:id} : Updates an existing progressLog.
     *
     * @param id the id of the progressLogDTO to save.
     * @param progressLogDTO the progressLogDTO to update.
     * @return the {@link ResponseEntity} with status {@code 200 (OK)} and with body the updated progressLogDTO,
     * or with status {@code 400 (Bad Request)} if the progressLogDTO is not valid,
     * or with status {@code 500 (Internal Server Error)} if the progressLogDTO couldn't be updated.
     * @throws URISyntaxException if the Location URI syntax is incorrect.
     */
    @PutMapping("/{id}")
    public ResponseEntity<ProgressLogDTO> updateProgressLog(
        @PathVariable(value = "id", required = false) final Long id,
        @Valid @RequestBody ProgressLogDTO progressLogDTO
    ) throws URISyntaxException {
        LOG.debug("REST request to update ProgressLog : {}, {}", id, progressLogDTO);
        if (progressLogDTO.getId() == null) {
            throw new BadRequestAlertException("Invalid id", ENTITY_NAME, "idnull");
        }
        if (!Objects.equals(id, progressLogDTO.getId())) {
            throw new BadRequestAlertException("Invalid ID", ENTITY_NAME, "idinvalid");
        }

        if (!canAccess(id)) {
            throw new BadRequestAlertException("Entity not found", ENTITY_NAME, "idnotfound");
        }
        bindToCurrentUser(progressLogDTO);

        progressLogDTO = progressLogService.update(progressLogDTO);
        return ResponseEntity.ok()
            .headers(HeaderUtil.createEntityUpdateAlert(applicationName, true, ENTITY_NAME, progressLogDTO.getId().toString()))
            .body(progressLogDTO);
    }

    /**
     * {@code PATCH  /progress-logs/:id} : Partial updates given fields of an existing progressLog, field will ignore if it is null
     *
     * @param id the id of the progressLogDTO to save.
     * @param progressLogDTO the progressLogDTO to update.
     * @return the {@link ResponseEntity} with status {@code 200 (OK)} and with body the updated progressLogDTO,
     * or with status {@code 400 (Bad Request)} if the progressLogDTO is not valid,
     * or with status {@code 404 (Not Found)} if the progressLogDTO is not found,
     * or with status {@code 500 (Internal Server Error)} if the progressLogDTO couldn't be updated.
     * @throws URISyntaxException if the Location URI syntax is incorrect.
     */
    @PatchMapping(value = "/{id}", consumes = { "application/json", "application/merge-patch+json" })
    public ResponseEntity<ProgressLogDTO> partialUpdateProgressLog(
        @PathVariable(value = "id", required = false) final Long id,
        @NotNull @RequestBody ProgressLogDTO progressLogDTO
    ) throws URISyntaxException {
        LOG.debug("REST request to partial update ProgressLog partially : {}, {}", id, progressLogDTO);
        if (progressLogDTO.getId() == null) {
            throw new BadRequestAlertException("Invalid id", ENTITY_NAME, "idnull");
        }
        if (!Objects.equals(id, progressLogDTO.getId())) {
            throw new BadRequestAlertException("Invalid ID", ENTITY_NAME, "idinvalid");
        }

        if (!canAccess(id)) {
            throw new BadRequestAlertException("Entity not found", ENTITY_NAME, "idnotfound");
        }
        if (!isAdmin()) {
            // A log can't be moved to another profile (null fields are left untouched)
            progressLogDTO.setProfile(null);
            requireOwnPlan(progressLogDTO);
        }

        Optional<ProgressLogDTO> result = progressLogService.partialUpdate(progressLogDTO);

        return ResponseUtil.wrapOrNotFound(
            result,
            HeaderUtil.createEntityUpdateAlert(applicationName, true, ENTITY_NAME, progressLogDTO.getId().toString())
        );
    }

    /**
     * {@code GET  /progress-logs} : get the current user's progressLogs (all of them for an admin).
     *
     * @param pageable the pagination information.
     * @return the {@link ResponseEntity} with status {@code 200 (OK)} and the list of progressLogs in body.
     */
    @GetMapping("")
    public ResponseEntity<List<ProgressLogDTO>> getAllProgressLogs(@org.springdoc.core.annotations.ParameterObject Pageable pageable) {
        LOG.debug("REST request to get a page of ProgressLogs");
        Page<ProgressLogDTO> page = isAdmin()
            ? progressLogService.findAll(pageable)
            : progressLogService.findAllForUser(currentLogin(), pageable);
        HttpHeaders headers = PaginationUtil.generatePaginationHttpHeaders(ServletUriComponentsBuilder.fromCurrentRequest(), page);
        return ResponseEntity.ok().headers(headers).body(page.getContent());
    }

    /**
     * {@code PUT  /progress-logs/today} : record today's check-in for the current user.
     * Send only what changed: a weight, whether the workout was completed, how the user feels.
     */
    @PutMapping("/today")
    public ResponseEntity<ProgressLogDTO> checkInToday(@RequestBody CheckInVM checkIn) {
        if (checkIn.weightKg() == null && checkIn.waistCm() == null && checkIn.completedWorkout() == null && checkIn.mood() == null) {
            throw new BadRequestAlertException("Nothing to log", ENTITY_NAME, "emptycheckin");
        }
        if (checkIn.mood() != null && !MOODS.contains(checkIn.mood())) {
            throw new BadRequestAlertException("Unknown mood", ENTITY_NAME, "mood");
        }
        if (
            checkIn.weightKg() != null &&
            (checkIn.weightKg().compareTo(MIN_WEIGHT_KG) < 0 || checkIn.weightKg().compareTo(MAX_WEIGHT_KG) > 0)
        ) {
            throw new BadRequestAlertException("Weight out of range", ENTITY_NAME, "weightrange");
        }
        if (checkIn.waistCm() != null && (checkIn.waistCm().compareTo(MIN_WAIST_CM) < 0 || checkIn.waistCm().compareTo(MAX_WAIST_CM) > 0)) {
            throw new BadRequestAlertException("Waist out of range", ENTITY_NAME, "waistrange");
        }

        // The client's calendar day, as long as it is plausibly "today" somewhere in the world
        LocalDate serverToday = LocalDate.now(ZoneOffset.UTC);
        LocalDate date = checkIn.logDate() == null ? serverToday : checkIn.logDate();
        if (date.isBefore(serverToday.minusDays(1)) || date.isAfter(serverToday.plusDays(1))) {
            throw new BadRequestAlertException("Check-ins are for today only", ENTITY_NAME, "daterange");
        }

        return ResponseEntity.ok(progressLogService.checkIn(
                currentProfile(),
                date,
                checkIn.weightKg(),
                checkIn.waistCm() == null ? null : checkIn.waistCm().setScale(1, java.math.RoundingMode.HALF_UP),
                checkIn.completedWorkout(),
                checkIn.mood()
            ));
    }

    /**
     * {@code GET  /progress-logs/recent} : the current user's check-ins of the last {@code days} days, oldest first.
     */
    @GetMapping("/recent")
    public List<ProgressLogDTO> getRecentCheckIns(@RequestParam(name = "days", defaultValue = "28") int days) {
        int window = Math.max(1, Math.min(days, MAX_RECENT_DAYS));
        return userProfileRepository
            .findOneByUserLogin(currentLogin())
            .map(profile -> progressLogService.findSince(profile.getId(), LocalDate.now(ZoneOffset.UTC).minusDays(window)))
            .orElse(List.of());
    }

    /**
     * {@code GET  /progress-logs/trend} : the current user's weight trend, measured maintenance and waist.
     *
     * @param today the client's calendar day (yyyy-MM-dd); the server's when left out
     */
    @GetMapping("/trend")
    public com.yxw1268.fyp.service.PlanService.BodyTrend getTrend(@RequestParam(name = "today", required = false) LocalDate today) {
        LocalDate serverToday = LocalDate.now(ZoneOffset.UTC);
        LocalDate day = today == null || today.isBefore(serverToday.minusDays(1)) || today.isAfter(serverToday.plusDays(1)) ? serverToday : today;
        return planService.bodyTrend(currentProfile(), day);
    }

    public record CheckInVM(LocalDate logDate, BigDecimal weightKg, BigDecimal waistCm, Boolean completedWorkout, String mood) {}

    /**
     * {@code GET  /progress-logs/:id} : get the "id" progressLog.
     *
     * @param id the id of the progressLogDTO to retrieve.
     * @return the {@link ResponseEntity} with status {@code 200 (OK)} and with body the progressLogDTO, or with status {@code 404 (Not Found)}.
     */
    @GetMapping("/{id}")
    public ResponseEntity<ProgressLogDTO> getProgressLog(@PathVariable("id") Long id) {
        LOG.debug("REST request to get ProgressLog : {}", id);
        Optional<ProgressLogDTO> progressLogDTO = canAccess(id) ? progressLogService.findOne(id) : Optional.empty();
        return ResponseUtil.wrapOrNotFound(progressLogDTO);
    }

    /**
     * {@code DELETE  /progress-logs/:id} : delete the "id" progressLog.
     *
     * @param id the id of the progressLogDTO to delete.
     * @return the {@link ResponseEntity} with status {@code 204 (NO_CONTENT)}.
     */
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteProgressLog(@PathVariable("id") Long id) {
        LOG.debug("REST request to delete ProgressLog : {}", id);
        if (!canAccess(id)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        progressLogService.delete(id);
        return ResponseEntity.noContent()
            .headers(HeaderUtil.createEntityDeletionAlert(applicationName, true, ENTITY_NAME, id.toString()))
            .build();
    }

    private static boolean isAdmin() {
        return SecurityUtils.hasCurrentUserThisAuthority(AuthoritiesConstants.ADMIN);
    }

    private static String currentLogin() {
        return SecurityUtils.getCurrentUserLogin().orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }

    /** Users may only touch logs attached to their own profile. */
    private boolean canAccess(Long progressLogId) {
        return isAdmin()
            ? progressLogRepository.existsById(progressLogId)
            : progressLogRepository.existsByIdAndProfile_User_Login(progressLogId, currentLogin());
    }

    /**
     * A log always belongs to the profile of the authenticated user, whatever the request body says,
     * and may only reference one of that user's plans.
     */
    private void bindToCurrentUser(ProgressLogDTO progressLogDTO) {
        if (isAdmin()) {
            return;
        }
        Long profileId = currentProfile().getId();
        UserProfileDTO profile = new UserProfileDTO();
        profile.setId(profileId);
        progressLogDTO.setProfile(profile);
        requireOwnPlan(progressLogDTO);
    }

    private UserProfile currentProfile() {
        return userProfileRepository
            .findOneByUserLogin(currentLogin())
            .orElseThrow(() -> new BadRequestAlertException("Current user has no profile", ENTITY_NAME, "noprofile"));
    }

    private void requireOwnPlan(ProgressLogDTO progressLogDTO) {
        if (
            progressLogDTO.getPlan() != null &&
            progressLogDTO.getPlan().getId() != null &&
            !planRepository.existsByIdAndProfile_User_Login(progressLogDTO.getPlan().getId(), currentLogin())
        ) {
            throw new BadRequestAlertException("Plan not found", ENTITY_NAME, "plannotfound");
        }
    }
}
