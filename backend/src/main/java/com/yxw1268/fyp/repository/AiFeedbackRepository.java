package com.yxw1268.fyp.repository;

import com.yxw1268.fyp.domain.AiFeedback;
import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface AiFeedbackRepository extends JpaRepository<AiFeedback, Long> {
    @Modifying
    @Query("delete from AiFeedback f where f.profile.id = :profileId")
    void deleteAllByProfileId(@Param("profileId") Long profileId);

    long countByProfileIdAndCreatedAtAfter(Long profileId, Instant since);

    /** Rows of [feature, signal, count] since the given time. */
    @Query("select f.feature, f.signal, count(f) from AiFeedback f where f.createdAt >= :since group by f.feature, f.signal")
    List<Object[]> countBySignal(@Param("since") Instant since);

    /** Rows of [feature, reason, count] for thumbs down since the given time. */
    @Query(
        "select f.feature, f.reason, count(f) from AiFeedback f " +
        "where f.createdAt >= :since and f.signal = com.yxw1268.fyp.domain.enumeration.AiSignal.DOWN and f.reason is not null " +
        "group by f.feature, f.reason"
    )
    List<Object[]> countDownReasons(@Param("since") Instant since);
}
