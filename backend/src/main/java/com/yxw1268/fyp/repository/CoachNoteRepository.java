package com.yxw1268.fyp.repository;

import com.yxw1268.fyp.domain.CoachNote;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface CoachNoteRepository extends JpaRepository<CoachNote, Long> {
    /** The notes in force, oldest first. */
    @Query("select n from CoachNote n where n.profile.id = :profileId and (n.expiresAt is null or n.expiresAt > :now) order by n.createdAt asc, n.id asc")
    List<CoachNote> findCurrent(@Param("profileId") Long profileId, @Param("now") Instant now);

    Optional<CoachNote> findByIdAndProfileId(Long id, Long profileId);

    @Modifying
    @Query("delete from CoachNote n where n.profile.id = :profileId")
    void deleteAllByProfileId(@Param("profileId") Long profileId);

    @Modifying
    @Query("delete from CoachNote n where n.expiresAt is not null and n.expiresAt < :now")
    int deleteExpired(@Param("now") Instant now);
}
