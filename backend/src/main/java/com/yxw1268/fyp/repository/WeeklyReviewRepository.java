package com.yxw1268.fyp.repository;

import com.yxw1268.fyp.domain.WeeklyReview;
import java.time.LocalDate;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface WeeklyReviewRepository extends JpaRepository<WeeklyReview, Long> {
    Optional<WeeklyReview> findByProfileIdAndWeekStart(Long profileId, LocalDate weekStart);

    @Modifying
    @Query("delete from WeeklyReview w where w.profile.id = :profileId")
    void deleteAllByProfileId(@Param("profileId") Long profileId);
}
