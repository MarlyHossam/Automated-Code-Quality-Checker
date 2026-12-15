package com.codequality.checker.analyzer.numeric;

import static com.codequality.checker.analyzer.numeric.NumericType.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

class NumericValueTests {
    @ParameterizedTest
    @CsvSource({
            "BYTE,-128,127", "SHORT,-32768,32767", "CHAR,0,65535",
            "INT,-2147483648,2147483647", "LONG,-9223372036854775808,9223372036854775807"
    })
    void preservesIntegralBoundaries(NumericType type, long min, long max) {
        assertTrue(type.isIntegral());
        assertFalse(type.isFloatingPoint());
        assertEquals(min, type.minIntegralValue());
        assertEquals(max, type.maxIntegralValue());
        assertEquals(min, new NumericValue(type, min).value().longValue());
        assertEquals(max, new NumericValue(type, max).value().longValue());
        if (type != LONG) {
            assertThrows(IllegalArgumentException.class, () -> new NumericValue(type, min - 1));
            assertThrows(IllegalArgumentException.class, () -> new NumericValue(type, max + 1));
        }
    }

    @ParameterizedTest
    @EnumSource(value = NumericType.class, names = {"FLOAT", "DOUBLE"})
    void floatingTypesHaveNoIntegralBounds(NumericType type) {
        assertTrue(type.isFloatingPoint());
        assertFalse(type.isIntegral());
        assertThrows(IllegalStateException.class, type::minIntegralValue);
        assertThrows(IllegalStateException.class, type::maxIntegralValue);
    }

    @Test
    void immutableRecordOnlyAcceptsCompatibleImmutablePayloads() {
        assertTrue(NumericValue.class.isRecord());
        assertEquals(new NumericValue(BYTE, -12), new NumericValue(BYTE, (byte) -12));
        assertNotEquals(new NumericValue(INT, 1), new NumericValue(LONG, 1L));
        assertThrows(IllegalArgumentException.class, () -> new NumericValue(INT, new AtomicInteger(1)));
        assertThrows(IllegalArgumentException.class, () -> new NumericValue(LONG, 1.0));
        assertThrows(IllegalArgumentException.class, () -> new NumericValue(FLOAT, 1.0));
        assertThrows(IllegalArgumentException.class, () -> new NumericValue(DOUBLE, 1f));
        assertThrows(NullPointerException.class, () -> new NumericValue(null, 1));
        assertThrows(NullPointerException.class, () -> new NumericValue(INT, null));
    }

    @Test
    void preservesFloatingPointWidthAndSpecialValues() {
        for (float f : new float[]{0.1f, -0f, 0f, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY}) {
            assertEquals(Float.valueOf(f), new NumericValue(FLOAT, f).value());
        }
        for (double d : new double[]{0.1, -0d, 0d, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            assertEquals(Double.valueOf(d), new NumericValue(DOUBLE, d).value());
        }
    }
}
