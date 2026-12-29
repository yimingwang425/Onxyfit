package com.yxw1268.fyp.repository;

import com.yxw1268.fyp.domain.SquadMessage;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public interface SquadMessageRepository extends JpaRepository<SquadMessage, Long> {
    /** Newest first. */
    List<SquadMessage> findBySquadIdAndThreadOrderByIdDesc(Long squadId, String thread, Pageable page);

    /** What the user wrote that the squad has not read yet, oldest first. */
    List<SquadMessage> findBySquadIdAndSenderAndSeenFalseOrderByIdAsc(Long squadId, String sender);

    /** Held until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<SquadMessage> findForUpdateById(Long id);

    /** Unread by the user. A message of theirs that is not seen is one the squad has not read. */
    @Query("select count(m) from SquadMessage m where m.squad.id = :squadId and m.thread = :thread and m.seen = false and m.sender <> 'user'")
    long unread(@Param("squadId") Long squadId, @Param("thread") String thread);

    @Query("select count(m) from SquadMessage m where m.squad.id = :squadId and m.seen = false and m.sender <> 'user'")
    long unread(@Param("squadId") Long squadId);

    long countBySquadIdAndSenderAndCreatedAtAfter(Long squadId, String sender, Instant after);

    long countBySquadIdAndProactiveTrueAndCreatedAtAfter(Long squadId, Instant after);

    Optional<SquadMessage> findFirstBySquadIdAndSenderOrderByIdDesc(Long squadId, String sender);

    /** The newest one the user has not seen, by anybody but those named. */
    Optional<SquadMessage> findFirstBySquadIdAndSenderNotInAndSeenFalseAndCreatedAtAfterOrderByIdDesc(Long squadId, List<String> not, Instant after);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update SquadMessage m set m.seen = true where m.squad.id = :squadId and m.thread = :thread and m.seen = false and m.sender <> 'user'")
    int markSeen(@Param("squadId") Long squadId, @Param("thread") String thread);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from SquadMessage m where m.squad.id = :squadId and m.thread = :thread")
    int clear(@Param("squadId") Long squadId, @Param("thread") String thread);

    @Transactional
    @Modifying
    @Query("delete from SquadMessage m where m.createdAt < :before")
    int deleteOlderThan(@Param("before") Instant before);
}
