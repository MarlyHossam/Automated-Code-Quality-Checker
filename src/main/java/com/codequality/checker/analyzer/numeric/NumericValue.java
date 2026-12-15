package com.codequality.checker.analyzer.numeric;

import java.util.Objects;

/**
 * A known numeric value. Integral payloads are normalized to Long after validation.
 * A char is represented by its unsigned code unit. Floating payloads retain their original width.
 */
public record NumericValue(NumericType type, Number value) {
    public NumericValue {
        Objects.requireNonNull(type);
        Objects.requireNonNull(value);
        if (type.isIntegral()) {
            if (!(value instanceof Byte || value instanceof Short || value instanceof Integer || value instanceof Long)
                    || !type.contains(value.longValue())) {
                throw new IllegalArgumentException("Expected an integral value in range for " + type);
            }
            value = value.longValue();
        } else if (type == NumericType.FLOAT ? !(value instanceof Float) : !(value instanceof Double)) {
            throw new IllegalArgumentException("Expected a matching floating-point value for " + type);
        }
    }
}
