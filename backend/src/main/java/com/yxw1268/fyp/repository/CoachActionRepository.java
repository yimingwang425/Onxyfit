package com.yxw1268.fyp.repository;

import com.yxw1268.fyp.domain.CoachAction;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface CoachActionRepository extends JpaRepository<CoachAction, Long> {
    Optional<CoachAction> findByIdAndProfileId(Long id, Long profileId);

    List<CoachAction> findByProfileIdAndStatus(Long profileId, String status);

    List<CoachAction> findByMessageIdIn(Collection<Long> messageIds);

    /** Rows of [tool, status, count] since the given time. */
    @Query("select a.tool, a.status, count(a) from CoachAction a where a.createdAt >= :since group by a.tool, a.status")
    List<Object[]> countByToolAndStatus(@Param("since") Instant since);

    @Modifying
    @Query("delete from CoachAction a where a.profile.id = :profileId")
    void deleteAllByProfileId(@Param("profileId") Long profileId);

    @Modifying
    @Query("delete from CoachAction a where a.createdAt < :before")
    int deleteOlderThan(@Param("before") Instant before);
}
