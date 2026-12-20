package com.appscrip.ops.repository;

import com.appscrip.ops.domain.model.RuleEvaluation;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface RuleEvaluationRepository extends JpaRepository<RuleEvaluation, Long> {

    List<RuleEvaluation> findAllByOrderByEvaluatedAtDesc(Pageable pageable);

    List<RuleEvaluation> findByDeviceIdOrderByEvaluatedAtDesc(String deviceId, Pageable pageable);

    List<RuleEvaluation> findByEventIdOrderByEvaluatedAtDesc(String eventId, Pageable pageable);

    List<RuleEvaluation> findByRuleIdOrderByEvaluatedAtDesc(Long ruleId, Pageable pageable);
}

