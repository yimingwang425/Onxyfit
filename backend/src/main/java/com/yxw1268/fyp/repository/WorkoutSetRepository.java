package com.yxw1268.fyp.repository;

import com.yxw1268.fyp.domain.WorkoutSet;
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
public interface WorkoutSetRepository extends JpaRepository<WorkoutSet, Long> {
    List<WorkoutSet> findByProfileIdAndLogDateOrderByIdAsc(Long profileId, LocalDate logDate);

    List<WorkoutSet> findByProfileIdAndLogDateBetweenOrderByLogDateAscIdAsc(Long profileId, LocalDate from, LocalDate to);

    /** Earlier sets of some exercises, newest first: what the next suggestion is worked out from. */
    @Query(
        "select s from WorkoutSet s where s.profile.id = :profileId and s.exerciseId in :exerciseIds and s.logDate < :before and s.logDate >= :since order by s.logDate desc, s.setIndex asc"
    )
    List<WorkoutSet> findHistory(
        @Param("profileId") Long profileId,
        @Param("exerciseIds") Collection<String> exerciseIds,
        @Param("since") LocalDate since,
        @Param("before") LocalDate before
    );

    Optional<WorkoutSet> findByProfileIdAndLogDateAndExerciseIdAndSetIndex(Long profileId, LocalDate logDate, String exerciseId, Integer setIndex);

    @Query("select count(distinct s.logDate) from WorkoutSet s where s.profile.id = :profileId")
    long countTrainingDays(@Param("profileId") Long profileId);

    @Modifying
    @Query("delete from WorkoutSet s where s.profile.id = :profileId")
    void deleteAllByProfileId(@Param("profileId") Long profileId);
}
