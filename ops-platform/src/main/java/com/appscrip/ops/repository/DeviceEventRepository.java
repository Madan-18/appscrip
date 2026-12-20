package com.appscrip.ops.repository;

import com.appscrip.ops.domain.enums.EventProcessingStatus;
import com.appscrip.ops.domain.model.DeviceEvent;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface DeviceEventRepository extends JpaRepository<DeviceEvent, Long> {

    Optional<DeviceEvent> findByDeviceIdAndEventId(String deviceId, String eventId);

    boolean existsByDeviceIdAndEventId(String deviceId, String eventId);

    List<DeviceEvent> findByEventIdIn(Collection<String> eventIds);

    List<DeviceEvent> findAllByOrderByOccurredAtDesc(Pageable pageable);

    List<DeviceEvent> findByDeviceIdOrderByOccurredAtDesc(String deviceId, Pageable pageable);

    List<DeviceEvent> findByEventTypeOrderByOccurredAtDesc(String eventType, Pageable pageable);

    List<DeviceEvent> findByDeviceIdAndEventTypeOrderByOccurredAtDesc(String deviceId, String eventType, Pageable pageable);

    long countByProcessingStatus(EventProcessingStatus status);

    long countByReceivedAtAfter(Instant since);

    long countByOutOfOrderTrue();

    @Query("""
            SELECT e FROM DeviceEvent e
            WHERE e.processingStatus IN :statuses
              AND (e.nextRetryAt IS NULL OR e.nextRetryAt <= :now)
            ORDER BY e.receivedAt ASC
            """)
    List<DeviceEvent> findReadyForProcessing(
            @Param("statuses") Collection<EventProcessingStatus> statuses,
            @Param("now") Instant now,
            Pageable pageable);

    @Query("""
            SELECT e FROM DeviceEvent e
            WHERE e.processingStatus = :status
              AND e.processingStartedAt < :cutoff
            ORDER BY e.processingStartedAt ASC
            """)
    List<DeviceEvent> findStuckInProcessing(
            @Param("status") EventProcessingStatus status,
            @Param("cutoff") Instant cutoff,
            Pageable pageable);

    @Modifying
    @Query("""
            UPDATE DeviceEvent e
            SET e.processingStatus = :targetStatus,
                e.processingStartedAt = NULL,
                e.nextRetryAt = :now
            WHERE e.processingStatus = :sourceStatus
            """)
    int resetProcessingStatus(
            @Param("sourceStatus") EventProcessingStatus sourceStatus,
            @Param("targetStatus") EventProcessingStatus targetStatus,
            @Param("now") Instant now);
}

