package com.yxw1268.fyp.repository;

import com.yxw1268.fyp.domain.AgentToken;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface AgentTokenRepository extends JpaRepository<AgentToken, Long> {
    @EntityGraph(attributePaths = "user")
    Optional<AgentToken> findOneByTokenHash(String tokenHash);

    List<AgentToken> findAllByUserLoginOrderByCreatedAtDesc(String login);

    Optional<AgentToken> findOneByIdAndUserLogin(Long id, String login);

    long countByUserLogin(String login);

    @Modifying
    @Query("delete from AgentToken t where t.user.id = :userId")
    void deleteByUserId(@Param("userId") Long userId);
}
