package com.yxw1268.fyp.repository;

import com.yxw1268.fyp.domain.FoodLog;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface FoodLogRepository extends JpaRepository<FoodLog, Long> {
    List<FoodLog> findByProfileIdAndLogDateOrderByCreatedAtAscIdAsc(Long profileId, LocalDate logDate);

    List<FoodLog> findByProfileIdAndLogDateBetweenOrderByLogDateAsc(Long profileId, LocalDate from, LocalDate to);

    /** The latest entries of these kinds, newest first. */
    List<FoodLog> findTop200ByProfileIdAndSourceInAndLogDateGreaterThanEqualOrderByIdDesc(Long profileId, Collection<String> sources, LocalDate from);

    Optional<FoodLog> findByIdAndProfileId(Long id, Long profileId);

    @Modifying
    @Query("delete from FoodLog f where f.profile.id = :profileId")
    void deleteAllByProfileId(@Param("profileId") Long profileId);
}
