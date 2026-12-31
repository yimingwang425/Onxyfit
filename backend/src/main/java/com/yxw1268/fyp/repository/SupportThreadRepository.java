package com.yxw1268.fyp.repository;

import com.yxw1268.fyp.domain.SupportThread;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface SupportThreadRepository extends JpaRepository<SupportThread, Long> {
    Optional<SupportThread> findOneByUserLogin(String login);

    /** Who is waiting for an answer first, then the latest. */
    @Query("select t from SupportThread t join fetch t.user where t.closed = :closed order by t.lastFromStaff, t.lastMessageAt desc")
    List<SupportThread> inbox(@Param("closed") boolean closed, Pageable pageable);

    /** Open conversations where the user wrote last. */
    long countByClosedFalseAndLastFromStaffFalse();

    @Modifying
    @Query("delete from SupportThread t where t.user.id = :userId")
    void deleteByUserId(@Param("userId") Long userId);

    @Modifying
    @Query("delete from SupportThread t where t.lastMessageAt < :before")
    int deleteOlderThan(@Param("before") Instant before);
}
