package com.yxw1268.fyp.service;

import com.yxw1268.fyp.domain.UserProfile;
import com.yxw1268.fyp.repository.UserProfileRepository;
import com.yxw1268.fyp.service.dto.UserProfileDTO;
import com.yxw1268.fyp.service.mapper.UserProfileMapper;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service Implementation for managing {@link com.yxw1268.fyp.domain.UserProfile}.
 */
@Service
@Transactional
public class UserProfileService {

    private static final Logger LOG = LoggerFactory.getLogger(UserProfileService.class);

    private final UserProfileRepository userProfileRepository;

    private final UserProfileMapper userProfileMapper;

    public UserProfileService(UserProfileRepository userProfileRepository, UserProfileMapper userProfileMapper) {
        this.userProfileRepository = userProfileRepository;
        this.userProfileMapper = userProfileMapper;
    }

    /**
     * Save a userProfile.
     *
     * @param userProfileDTO the entity to save.
     * @return the persisted entity.
     */
    public UserProfileDTO save(UserProfileDTO userProfileDTO) {
        LOG.debug("Request to save UserProfile : {}", userProfileDTO);
        UserProfile userProfile = userProfileMapper.toEntity(userProfileDTO);
        SafetyService.recordHealthConsent(userProfile, userProfileDTO.getHealthConsent());
        userProfile = userProfileRepository.save(userProfile);
        return userProfileMapper.toDto(userProfile);
    }

    /**
     * Update a userProfile.
     *
     * @param userProfileDTO the entity to save.
     * @return the persisted entity.
     */
    public UserProfileDTO update(UserProfileDTO userProfileDTO) {
        LOG.debug("Request to update UserProfile : {}", userProfileDTO);
        UserProfile updated = userProfileMapper.toEntity(userProfileDTO);
        if (userProfileDTO.getId() != null) {
            userProfileRepository.findById(userProfileDTO.getId()).ifPresent(existing -> keepTrainingSettings(existing, updated));
        }
        SafetyService.recordHealthConsent(updated, userProfileDTO.getHealthConsent());
        UserProfile userProfile = userProfileRepository.save(updated);
        return userProfileMapper.toDto(userProfile);
    }

    /**
     * The training settings and language are written by the app's own screens; an update of the
     * rest of the profile that leaves them out keeps them rather than clearing them.
     */
    private static void keepTrainingSettings(UserProfile existing, UserProfile updated) {
        if (updated.getTrainingDays() == null) updated.setTrainingDays(existing.getTrainingDays());
        if (updated.getSessionMinutes() == null) updated.setSessionMinutes(existing.getSessionMinutes());
        if (updated.getEquipment() == null) updated.setEquipment(existing.getEquipment());
        if (updated.getExperience() == null) updated.setExperience(existing.getExperience());
        if (updated.getInjuries() == null) updated.setInjuries(existing.getInjuries());
        if (updated.getExerciseSwaps() == null) updated.setExerciseSwaps(existing.getExerciseSwaps());
        if (updated.getExerciseSettings() == null) updated.setExerciseSettings(existing.getExerciseSettings());
        if (updated.getUnitSystem() == null) updated.setUnitSystem(existing.getUnitSystem());
        if (updated.getLocale() == null) updated.setLocale(existing.getLocale());
        // never taken from a profile update: only SafetyService writes these
        updated.setCareMode(existing.getCareMode());
        updated.setHealthNoticeAt(existing.getHealthNoticeAt());
        updated.setAiConsentAt(existing.getAiConsentAt());
        updated.setHealthConsentAt(existing.getHealthConsentAt());
        updated.setPrivacyVersion(existing.getPrivacyVersion());
    }

    /**
     * Partially update a userProfile.
     *
     * @param userProfileDTO the entity to update partially.
     * @return the persisted entity.
     */
    public Optional<UserProfileDTO> partialUpdate(UserProfileDTO userProfileDTO) {
        LOG.debug("Request to partially update UserProfile : {}", userProfileDTO);

        return userProfileRepository
            .findById(userProfileDTO.getId())
            .map(existingUserProfile -> {
                userProfileMapper.partialUpdate(existingUserProfile, userProfileDTO);

                return existingUserProfile;
            })
            .map(userProfileRepository::save)
            .map(userProfileMapper::toDto);
    }

    /**
     * Get all the userProfiles.
     *
     * @param pageable the pagination information.
     * @return the list of entities.
     */
    @Transactional(readOnly = true)
    public Page<UserProfileDTO> findAll(Pageable pageable) {
        LOG.debug("Request to get all UserProfiles");
        return userProfileRepository.findAll(pageable).map(userProfileMapper::toDto);
    }

    /**
     * Get all the userProfiles with eager load of many-to-many relationships.
     *
     * @return the list of entities.
     */
    public Page<UserProfileDTO> findAllWithEagerRelationships(Pageable pageable) {
        return userProfileRepository.findAllWithEagerRelationships(pageable).map(userProfileMapper::toDto);
    }

    /**
     * Get one userProfile by id.
     *
     * @param id the id of the entity.
     * @return the entity.
     */
    @Transactional(readOnly = true)
    public Optional<UserProfileDTO> findOne(Long id) {
        LOG.debug("Request to get UserProfile : {}", id);
        return userProfileRepository.findOneWithEagerRelationships(id).map(userProfileMapper::toDto);
    }

    /**
     * Delete the userProfile by id.
     *
     * @param id the id of the entity.
     */
    public void delete(Long id) {
        LOG.debug("Request to delete UserProfile : {}", id);
        userProfileRepository.deleteById(id);
    }
}
