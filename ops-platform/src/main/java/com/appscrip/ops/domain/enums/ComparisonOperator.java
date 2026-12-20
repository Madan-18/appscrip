package com.appscrip.ops.domain.enums;

public enum ComparisonOperator {
    GT, GTE, LT, LTE, EQ;

    public boolean evaluate(double actual, double threshold) {
        return switch (this) {
            case GT -> actual > threshold;
            case GTE -> actual >= threshold;
            case LT -> actual < threshold;
            case LTE -> actual <= threshold;
            case EQ -> Double.compare(actual, threshold) == 0;
        };
    }
}
