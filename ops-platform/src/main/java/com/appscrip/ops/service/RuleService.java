package com.appscrip.ops.service;

import com.appscrip.ops.config.OpsProperties;
import com.appscrip.ops.domain.enums.IncidentSeverity;
import com.appscrip.ops.domain.enums.RuleType;
import com.appscrip.ops.domain.model.Rule;
import com.appscrip.ops.dto.request.RuleCreateRequest;
import com.appscrip.ops.dto.request.RuleUpdateRequest;
import com.appscrip.ops.dto.response.RuleResponse;
import com.appscrip.ops.exception.ResourceNotFoundException;
import com.appscrip.ops.repository.RuleRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Service
public class RuleService {

    private final RuleRepository ruleRepository;
    private final ActivityLogService activityLogService;
    private final OpsProperties properties;

    public RuleService(RuleRepository ruleRepository,
                       ActivityLogService activityLogService,
                       OpsProperties properties) {
        this.ruleRepository = ruleRepository;
        this.activityLogService = activityLogService;
        this.properties = properties;
    }

    @Transactional
    public RuleResponse create(RuleCreateRequest request) {
        validateRuleFields(request);
        Instant now = Instant.now();

        Rule rule = new Rule();
        rule.setName(request.name().trim());
        rule.setDescription(request.description());
        rule.setRuleType(request.ruleType());
        rule.setSeverity(request.severity() != null ? request.severity() : IncidentSeverity.WARNING);
        rule.setEventType(blankToNull(request.eventType()));
        rule.setTargetDeviceId(blankToNull(request.targetDeviceId()));
        rule.setPayloadField(blankToNull(request.payloadField()));
        rule.setOperator(request.operator());
        rule.setThresholdValue(request.thresholdValue());
        rule.setTimeoutSeconds(request.timeoutSeconds());
        rule.setCooldownSeconds(request.cooldownSeconds() != null
                ? request.cooldownSeconds()
                : properties.getIncidents().getDefaultCooldownSeconds());
        rule.setNotifyChannel(request.notifyChannel() != null && !request.notifyChannel().isBlank()
                ? request.notifyChannel().trim()
                : "ops-oncall");
        rule.setEnabled(request.enabled() == null || request.enabled());
        rule.setCreatedAt(now);
        rule.setUpdatedAt(now);

        Rule saved = ruleRepository.save(rule);
        activityLogService.record("RULE", "INFO", saved.getTargetDeviceId(), null,
                "Created rule '" + saved.getName() + "' (" + saved.getRuleType() + ")");
        return toResponse(saved);
    }

    @Transactional
    public RuleResponse update(Long id, RuleUpdateRequest request) {
        Rule rule = ruleRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Rule not found: " + id));

        if (request.name() != null && !request.name().isBlank()) {
            rule.setName(request.name().trim());
        }
        if (request.description() != null) {
            rule.setDescription(request.description());
        }
        if (request.severity() != null) {
            rule.setSeverity(request.severity());
        }
        if (request.eventType() != null) {
            rule.setEventType(blankToNull(request.eventType()));
        }
        if (request.targetDeviceId() != null) {
            rule.setTargetDeviceId(blankToNull(request.targetDeviceId()));
        }
        if (request.payloadField() != null) {
            rule.setPayloadField(blankToNull(request.payloadField()));
        }
        if (request.operator() != null) {
            rule.setOperator(request.operator());
        }
        if (request.thresholdValue() != null) {
            rule.setThresholdValue(request.thresholdValue());
        }
        if (request.timeoutSeconds() != null) {
            rule.setTimeoutSeconds(request.timeoutSeconds());
        }
        if (request.cooldownSeconds() != null) {
            rule.setCooldownSeconds(request.cooldownSeconds());
        }
        if (request.notifyChannel() != null && !request.notifyChannel().isBlank()) {
            rule.setNotifyChannel(request.notifyChannel().trim());
        }
        if (request.enabled() != null) {
            rule.setEnabled(request.enabled());
        }
        rule.setUpdatedAt(Instant.now());

        Rule saved = ruleRepository.save(rule);
        activityLogService.record("RULE", "INFO", saved.getTargetDeviceId(), null,
                "Updated rule '" + saved.getName() + "' (enabled=" + saved.isEnabled() + ")");
        return toResponse(saved);
    }

    @Transactional
    public RuleResponse toggleEnabled(Long id, boolean enabled) {
        Rule rule = ruleRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Rule not found: " + id));
        rule.setEnabled(enabled);
        rule.setUpdatedAt(Instant.now());
        Rule saved = ruleRepository.save(rule);
        activityLogService.record("RULE", "INFO", saved.getTargetDeviceId(), null,
                "Rule '" + saved.getName() + "' " + (enabled ? "enabled" : "disabled"));
        return toResponse(saved);
    }

    @Transactional
    public void delete(Long id) {
        Rule rule = ruleRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Rule not found: " + id));
        ruleRepository.delete(rule);
        activityLogService.record("RULE", "INFO", rule.getTargetDeviceId(), null,
                "Deleted rule '" + rule.getName() + "'");
    }

    @Transactional(readOnly = true)
    public List<RuleResponse> listAll() {
        return ruleRepository.findAllByOrderByIdAsc().stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public RuleResponse getById(Long id) {
        Rule rule = ruleRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Rule not found: " + id));
        return toResponse(rule);
    }

    public RuleResponse toResponse(Rule rule) {
        return new RuleResponse(
                rule.getId(),
                rule.getName(),
                rule.getDescription(),
                rule.getRuleType(),
                rule.getSeverity(),
                rule.getEventType(),
                rule.getTargetDeviceId(),
                rule.getPayloadField(),
                rule.getOperator(),
                rule.getThresholdValue(),
                rule.getTimeoutSeconds(),
                rule.getCooldownSeconds(),
                rule.getNotifyChannel(),
                rule.isEnabled(),
                rule.getCreatedAt(),
                rule.getUpdatedAt()
        );
    }

    private void validateRuleFields(RuleCreateRequest req) {
        if (req.ruleType() == RuleType.THRESHOLD) {
            if (req.payloadField() == null || req.payloadField().isBlank()) {
                throw new IllegalArgumentException("THRESHOLD rules require payloadField");
            }
            if (req.operator() == null) {
                throw new IllegalArgumentException("THRESHOLD rules require operator");
            }
            if (req.thresholdValue() == null) {
                throw new IllegalArgumentException("THRESHOLD rules require thresholdValue");
            }
        } else if (req.ruleType() == RuleType.EVENT_TYPE) {
            if (req.eventType() == null || req.eventType().isBlank()) {
                throw new IllegalArgumentException("EVENT_TYPE rules require eventType");
            }
        } else if (req.ruleType() == RuleType.HEARTBEAT_TIMEOUT) {
            if (req.timeoutSeconds() == null || req.timeoutSeconds() < 5) {
                throw new IllegalArgumentException("HEARTBEAT_TIMEOUT rules require timeoutSeconds >= 5");
            }
        }
    }

    private String blankToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}

