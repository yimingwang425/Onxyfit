package com.yxw1268.fyp.repository;

import com.yxw1268.fyp.domain.CoachMessage;
import java.time.Instant;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface CoachMessageRepository extends JpaRepository<CoachMessage, Long> {
    /** Newest first. */
    List<CoachMessage> findByProfileIdAndCreatedAtAfterOrderByCreatedAtDescIdDesc(Long profileId, Instant since, Pageable pageable);

    long countByProfileIdAndSenderAndCreatedAtAfter(Long profileId, String sender, Instant since);

    @Modifying
    @Query("delete from CoachMessage m where m.profile.id = :profileId")
    void deleteAllByProfileId(@Param("profileId") Long profileId);

    @Modifying
    @Query("delete from CoachMessage m where m.createdAt < :before")
    int deleteOlderThan(@Param("before") Instant before);
}
