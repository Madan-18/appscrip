package com.appscrip.ops.repository;

import com.appscrip.ops.domain.enums.RuleType;
import com.appscrip.ops.domain.model.Rule;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface RuleRepository extends JpaRepository<Rule, Long> {
    List<Rule> findByEnabledTrue();
    List<Rule> findByEnabledTrueAndRuleType(RuleType ruleType);
    List<Rule> findAllByOrderByIdAsc();
}
