package com.appscrip.ops.service;

import com.appscrip.ops.domain.model.ActivityLog;
import com.appscrip.ops.dto.response.ActivityLogResponse;
import com.appscrip.ops.repository.ActivityLogRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class ActivityLogService {

    private final ActivityLogRepository repository;
    private final RealtimeEventPublisher eventPublisher;

    public ActivityLogService(ActivityLogRepository repository, RealtimeEventPublisher eventPublisher) {
        this.repository = repository;
        this.eventPublisher = eventPublisher;
    }

    @Transactional
    public ActivityLog record(String category, String level, String deviceId, Long incidentId, String message) {
        ActivityLog saved = repository.save(new ActivityLog(category, level, deviceId, incidentId, message));
        eventPublisher.publish("activity", toResponse(saved));
        return saved;
    }

    @Transactional(readOnly = true)
    public List<ActivityLogResponse> getRecent(int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 200));
        return repository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, safeLimit))
                .stream()
                .map(this::toResponse)
                .toList();
    }

    public ActivityLogResponse toResponse(ActivityLog logEntry) {
        return new ActivityLogResponse(
                logEntry.getId(),
                logEntry.getCategory(),
                logEntry.getLevel(),
                logEntry.getDeviceId(),
                logEntry.getIncidentId(),
                logEntry.getMessage(),
                logEntry.getCreatedAt()
        );
    }
}

