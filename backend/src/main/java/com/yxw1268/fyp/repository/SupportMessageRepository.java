package com.yxw1268.fyp.repository;

import com.yxw1268.fyp.domain.SupportMessage;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface SupportMessageRepository extends JpaRepository<SupportMessage, Long> {
    /** Newest first. */
    List<SupportMessage> findByThreadIdOrderByIdDesc(Long threadId, Pageable pageable);
}
