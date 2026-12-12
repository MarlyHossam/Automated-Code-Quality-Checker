package com.codequality.checker.analyzer.numeric;

/** Java primitive numeric types, with inclusive bounds for integral values. */
public enum NumericType {
    BYTE(Byte.MIN_VALUE, Byte.MAX_VALUE),
    SHORT(Short.MIN_VALUE, Short.MAX_VALUE),
    CHAR(Character.MIN_VALUE, Character.MAX_VALUE),
    INT(Integer.MIN_VALUE, Integer.MAX_VALUE),
    LONG(Long.MIN_VALUE, Long.MAX_VALUE),
    FLOAT, DOUBLE;

    private final long min;
    private final long max;

    NumericType(long min, long max) {
        this.min = min;
        this.max = max;
    }

    NumericType() {
        this(0, 0);
    }

    public boolean isFloatingPoint() {
        return this == FLOAT || this == DOUBLE;
    }

    public boolean isIntegral() {
        return !isFloatingPoint();
    }

    public long minIntegralValue() {
        if (isFloatingPoint()) throw new IllegalStateException(this + " has no integral minimum");
        return min;
    }

    public long maxIntegralValue() {
        if (isFloatingPoint()) throw new IllegalStateException(this + " has no integral maximum");
        return max;
    }

    boolean contains(long n) {
        return n >= minIntegralValue() && n <= maxIntegralValue();
    }
}
