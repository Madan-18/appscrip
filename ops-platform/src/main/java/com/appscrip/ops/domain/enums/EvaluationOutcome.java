package com.appscrip.ops.domain.enums;

public enum EvaluationOutcome {
    CREATED_INCIDENT,
    DEDUPLICATED,
    SKIPPED_COOLDOWN,
    CONDITION_NOT_MET,
    FIELD_MISSING,
    RULE_DISABLED,
    ERROR
}
