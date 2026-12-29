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

    /** The page before a message, newest first. */
    List<SquadMessage> findBySquadIdAndThreadAndIdLessThanOrderByIdDesc(Long squadId, String thread, Long before, Pageable page);

    /** All of one kind by one of them, whichever chat it was in, oldest first. */
    List<SquadMessage> findBySquadIdAndSenderAndKindOrderByIdAsc(Long squadId, String sender, String kind);

    long countBySquadIdAndSenderAndKind(Long squadId, String sender, String kind);

    boolean existsBySquadIdAndThread(Long squadId, String thread);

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

    /** Puts a chat away under another name, with nothing in it left to be read or answered. */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update SquadMessage m set m.thread = :to, m.seen = true where m.squad.id = :squadId and m.thread = :from")
    int putAway(@Param("squadId") Long squadId, @Param("from") String from, @Param("to") String to);
}
