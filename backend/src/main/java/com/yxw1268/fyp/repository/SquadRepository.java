package com.yxw1268.fyp.repository;

import com.yxw1268.fyp.domain.Squad;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public interface SquadRepository extends JpaRepository<Squad, Long> {
    Optional<Squad> findOneByUserLogin(String login);

    /** Held until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Squad> findForUpdateById(Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Squad> findForUpdateByUserLogin(String login);

    /** Squads whose partners may write first and still have a reason to. */
    @Query(
        "select s from Squad s join fetch s.user u where u.activated = true and s.partners <> '' and s.proactive = true and s.away = false " +
        "and (s.pausedUntil is null or s.pausedUntil < :now) order by s.id"
    )
    List<Squad> findReachable(@Param("now") Instant now);

    /** Takes the squad's turn to speak; 0 when somebody is already typing. */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Squad s set s.busyThread = :thread, s.busyUntil = :until where s.id = :id and (s.busyUntil is null or s.busyUntil < :now)")
    int claim(@Param("id") Long id, @Param("thread") String thread, @Param("now") Instant now, @Param("until") Instant until);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Squad s set s.busyThread = :thread, s.busyUntil = :until where s.id = :id")
    void keepTurn(@Param("id") Long id, @Param("thread") String thread, @Param("until") Instant until);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Squad s set s.busyThread = null, s.busyUntil = null where s.id = :id")
    void release(@Param("id") Long id);

    /** Uses up a day's chance to write first; 0 when it was already used, so two servers never both do. */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Squad s set s.reachDate = :day where s.id = :id and (s.reachDate is null or s.reachDate < :day)")
    int claimDay(@Param("id") Long id, @Param("day") LocalDate day);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Squad s set s.memory = :memory where s.id = :id")
    void remember(@Param("id") Long id, @Param("memory") String memory);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Squad s set s.pausedUntil = :until where s.id = :id")
    void pause(@Param("id") Long id, @Param("until") Instant until);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Squad s set s.away = true where s.id = :id")
    void setAway(@Param("id") Long id);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Squad s set s.missedDate = :day where s.id = :id")
    void setMissed(@Param("id") Long id, @Param("day") LocalDate day);

    // no clearing here: account deletion has other deletes waiting in the same transaction
    @Transactional
    @Modifying
    @Query("delete from Squad s where s.user.id = :userId")
    void deleteByUserId(@Param("userId") Long userId);
}
