package com.yxw1268.fyp.repository;

import com.yxw1268.fyp.domain.ReviewReminder;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public interface ReviewReminderRepository extends JpaRepository<ReviewReminder, Long> {
    Optional<ReviewReminder> findOneByUserLogin(String login);

    /** Everyone not yet dealt with for a Sunday; whose Sunday it is and at what hour is up to their zone. */
    @Query(
        "select r from ReviewReminder r join fetch r.user u where u.activated = true and u.email is not null " +
        "and (r.lastSunday is null or r.lastSunday < :sunday) order by r.id"
    )
    List<ReviewReminder> findWaiting(@Param("sunday") LocalDate sunday);

    /** Takes a user's Sunday; 0 when it was already taken, so two servers never both send. */
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("update ReviewReminder r set r.lastSunday = :sunday where r.id = :id and (r.lastSunday is null or r.lastSunday < :sunday)")
    int claim(@Param("id") Long id, @Param("sunday") LocalDate sunday);

    /** Gives it back after a failed send, for the next round to try. */
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("update ReviewReminder r set r.lastSunday = null where r.id = :id")
    void release(@Param("id") Long id);

    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("delete from ReviewReminder r where r.offToken = :token")
    int deleteByOffToken(@Param("token") String token);

    // no clearing here: account deletion has other deletes waiting in the same transaction
    @Transactional
    @Modifying
    @Query("delete from ReviewReminder r where r.user.id = :userId")
    void deleteByUserId(@Param("userId") Long userId);
}
