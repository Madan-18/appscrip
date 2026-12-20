package com.appscrip.ops.repository;

import com.appscrip.ops.domain.enums.NotificationStatus;
import com.appscrip.ops.domain.model.NotificationOutbox;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

public interface NotificationOutboxRepository extends JpaRepository<NotificationOutbox, Long> {

    @Query("""
            SELECT n FROM NotificationOutbox n
            WHERE n.status IN :statuses
              AND (n.nextRetryAt IS NULL OR n.nextRetryAt <= :now)
            ORDER BY n.createdAt ASC
            """)
    List<NotificationOutbox> findReadyForDispatch(
            @Param("statuses") Collection<NotificationStatus> statuses,
            @Param("now") Instant now,
            Pageable pageable);

    List<NotificationOutbox> findAllByOrderByCreatedAtDesc(Pageable pageable);

    List<NotificationOutbox> findByIncidentIdOrderByCreatedAtDesc(Long incidentId);

    long countByStatus(NotificationStatus status);
}

