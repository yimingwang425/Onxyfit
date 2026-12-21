package com.yxw1268.fyp.repository;

import com.yxw1268.fyp.domain.Subscription;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface SubscriptionRepository extends JpaRepository<Subscription, Long> {
    Optional<Subscription> findOneByUserLogin(String login);

    Optional<Subscription> findOneByBillingId(String billingId);

    @Modifying
    @Query("delete from Subscription s where s.user.id = :userId")
    void deleteByUserId(@Param("userId") Long userId);
}
