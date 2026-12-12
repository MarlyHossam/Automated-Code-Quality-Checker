package com.codequality.checker.analyzer.numeric;

import static com.codequality.checker.analyzer.numeric.JavaNumericSemantics.*;
import static com.codequality.checker.analyzer.numeric.JavaNumericSemantics.BinaryOperator.*;
import static com.codequality.checker.analyzer.numeric.JavaNumericSemantics.LossKind.*;
import static com.codequality.checker.analyzer.numeric.JavaNumericSemantics.UnaryOperator.*;
import static com.codequality.checker.analyzer.numeric.NumericType.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

class JavaNumericSemanticsTests {
    private static NumericValue i(int n) {
        return new NumericValue(INT, n);
    }

    @ParameterizedTest
    @CsvSource({"BYTE,BYTE,INT", "SHORT,CHAR,INT", "INT,LONG,LONG", "LONG,FLOAT,FLOAT", "FLOAT,DOUBLE,DOUBLE"})
    void promotesInEitherOrder(NumericType left, NumericType right, NumericType expected) {
        assertEquals(expected, binaryPromotion(left, right));
        assertEquals(expected, binaryPromotion(right, left));
    }

    @Test
    void unaryOperationsPromoteBeforeCalculating() {
        assertEquals(i(128), unary(MINUS, new NumericValue(BYTE, -128)).orElseThrow());
        assertEquals(i(-2), unary(BITWISE_COMPLEMENT, new NumericValue(SHORT, 1)).orElseThrow());
        assertEquals(i(65535), unary(PLUS, new NumericValue(CHAR, 65535)).orElseThrow());
        assertEquals(i(Integer.MIN_VALUE), unary(MINUS, i(Integer.MIN_VALUE)).orElseThrow());
        assertEquals(new NumericValue(FLOAT, -0f), unary(MINUS, new NumericValue(FLOAT, 0f)).orElseThrow());
        assertTrue(unary(BITWISE_COMPLEMENT, new NumericValue(DOUBLE, 1d)).isEmpty());
    }

    @ParameterizedTest
    @CsvSource({
            "ADD,150,150,300", "SUBTRACT,2,2,0", "MULTIPLY,3,0,0",
            "DIVIDE,7,2,3", "DIVIDE,-7,2,-3", "REMAINDER,7,2,1", "REMAINDER,-7,2,-1",
            "ADD,2147483647,1,-2147483648", "DIVIDE,-2147483648,-1,-2147483648",
            "LEFT_SHIFT,1,32,1", "RIGHT_SHIFT,1,1,0", "RIGHT_SHIFT,-4,1,-2",
            "UNSIGNED_RIGHT_SHIFT,-1,1,2147483647", "BITWISE_AND,6,3,2", "BITWISE_OR,4,3,7", "XOR,6,3,5"
    })
    void intArithmetic(BinaryOperator operation, int a, int b, int expected) {
        assertEquals(i(expected), binary(operation, i(a), i(b)).orElseThrow());
    }

    @Test
    void preservesIntermediateOverflowAndNarrowCastPromotion() {
        var wrapped = binary(ADD, i(Integer.MAX_VALUE), i(1)).orElseThrow();
        assertEquals(i(0), binary(ADD, wrapped, i(Integer.MIN_VALUE)).orElseThrow());
        var narrowed = convert(i(256), BYTE).converted();
        assertEquals(i(0), binary(ADD, narrowed, narrowed).orElseThrow());
    }

    @Test
    void longArithmeticAndShiftWidths() {
        var min = new NumericValue(LONG, Long.MIN_VALUE);
        var max = new NumericValue(LONG, Long.MAX_VALUE);
        var one = new NumericValue(LONG, 1L);
        assertEquals(min, binary(ADD, max, i(1)).orElseThrow());
        assertEquals(min, binary(DIVIDE, min, new NumericValue(LONG, -1L)).orElseThrow());
        assertEquals(one, binary(LEFT_SHIFT, one, i(64)).orElseThrow());
        assertEquals(i(1), binary(LEFT_SHIFT, i(1), new NumericValue(LONG, 32L)).orElseThrow());
        assertEquals(max, binary(UNSIGNED_RIGHT_SHIFT, new NumericValue(LONG, -1L), one).orElseThrow());
    }

    @Test
    void unavailableOperationsAreDistinctFromKnownZeroAndNaN() {
        var zero = new NumericValue(DOUBLE, 0d);
        for (var op : new BinaryOperator[]{DIVIDE, REMAINDER}) {
            assertTrue(binary(op, i(1), i(0)).isEmpty());
            assertTrue(binary(op, i(1), new NumericValue(LONG, 0L)).isEmpty());
        }
        for (var op : new BinaryOperator[]{BITWISE_AND, BITWISE_OR, XOR, LEFT_SHIFT, RIGHT_SHIFT, UNSIGNED_RIGHT_SHIFT}) {
            assertTrue(binary(op, zero, i(1)).isEmpty());
            assertTrue(binary(op, i(1), zero).isEmpty());
        }
        assertEquals(new NumericValue(DOUBLE, Double.NaN), binary(DIVIDE, zero, zero).orElseThrow());
        assertEquals(new NumericValue(FLOAT, Float.NEGATIVE_INFINITY),
                binary(DIVIDE, i(1), new NumericValue(FLOAT, -0f)).orElseThrow());
    }

    @Test
    void floatingOperandsAreRoundedBeforeArithmetic() {
        assertEquals(new NumericValue(FLOAT, 0f),
                binary(SUBTRACT, i(16777217), new NumericValue(FLOAT, 16777216f)).orElseThrow());
        assertEquals(new NumericValue(DOUBLE, 1d),
                binary(SUBTRACT, i(16777217), new NumericValue(DOUBLE, 16777216d)).orElseThrow());
        assertEquals(new NumericValue(FLOAT, 1.5f),
                binary(REMAINDER, new NumericValue(FLOAT, 5.5f), i(2)).orElseThrow());
    }

    @Test
    void convertsLongDirectlyToFloatWithoutDoubleRounding() {
        // One above the midpoint between adjacent floats. A double would round down to the midpoint.
        var source = new NumericValue(LONG, (1L << 62) + (1L << 38) + 1);
        var expected = new NumericValue(FLOAT, Math.nextUp(0x1p62f));
        checkConversion(source, expected, UNDETERMINED);
        assertEquals(expected, binary(ADD, source, new NumericValue(FLOAT, 0f)).orElseThrow());
    }

    @Test
    void doubleOperationsPreserveSpecialValuesAndWidth() {
        var negativeZero = new NumericValue(DOUBLE, -0d);
        assertEquals(negativeZero, binary(MULTIPLY, negativeZero, i(2)).orElseThrow());
        assertEquals(new NumericValue(DOUBLE, Double.NEGATIVE_INFINITY),
                binary(DIVIDE, i(1), negativeZero).orElseThrow());
        assertEquals(new NumericValue(DOUBLE, Double.NaN), binary(REMAINDER, i(1), negativeZero).orElseThrow());
        assertEquals(new NumericValue(DOUBLE, 16777217d),
                binary(ADD, new NumericValue(FLOAT, 16777216f), new NumericValue(DOUBLE, 1d)).orElseThrow());
    }

    @ParameterizedTest
    @CsvSource({
            "100,BYTE,100,NONE", "127,BYTE,127,NONE", "128,BYTE,-128,OUT_OF_RANGE",
            "-128,BYTE,-128,NONE", "-129,BYTE,127,OUT_OF_RANGE", "300,BYTE,44,OUT_OF_RANGE",
            "32768,SHORT,-32768,OUT_OF_RANGE", "-1,CHAR,65535,OUT_OF_RANGE",
            "65535,CHAR,65535,NONE", "65536,CHAR,0,OUT_OF_RANGE", "300,LONG,300,NONE"
    })
    void convertsInt(int source, NumericType target, long expected, LossKind loss) {
        checkConversion(i(source), new NumericValue(target, expected), loss);
    }

    static Stream<Arguments> boundaryCases() {
        return Stream.of(
                Arguments.of(new NumericValue(LONG, 2147483648L), i(Integer.MIN_VALUE), OUT_OF_RANGE),
                Arguments.of(new NumericValue(CHAR, 65535), i(65535), NONE),
                Arguments.of(new NumericValue(FLOAT, 3.75f), i(3), FRACTIONAL_TRUNCATION),
                Arguments.of(new NumericValue(INT, 16777217), new NumericValue(FLOAT, 16777216f), UNDETERMINED),
                Arguments.of(new NumericValue(LONG, Long.MAX_VALUE), new NumericValue(DOUBLE, 0x1p63), UNDETERMINED),
                Arguments.of(new NumericValue(LONG, Long.MIN_VALUE), new NumericValue(DOUBLE, -0x1p63), NONE),
                Arguments.of(new NumericValue(LONG, 9007199254740993L), new NumericValue(DOUBLE, 0x1p53), UNDETERMINED),
                Arguments.of(new NumericValue(DOUBLE, 3.5d), new NumericValue(FLOAT, 3.5f), NONE),
                Arguments.of(new NumericValue(DOUBLE, Double.MAX_VALUE),
                        new NumericValue(FLOAT, Float.POSITIVE_INFINITY), UNDETERMINED),
                Arguments.of(new NumericValue(DOUBLE, 0.1), new NumericValue(FLOAT, 0.1f), UNDETERMINED),
                Arguments.of(new NumericValue(FLOAT, -0f), new NumericValue(DOUBLE, -0d), NONE),
                Arguments.of(new NumericValue(BYTE, 100), new NumericValue(FLOAT, 100f), NONE));
    }

    @ParameterizedTest
    @MethodSource("boundaryCases")
    void preservesTypeAndDefersOutOfScopeLoss(NumericValue source, NumericValue expected, LossKind loss) {
        checkConversion(source, expected, loss);
    }

    @ParameterizedTest
    @CsvSource({
            "3.75,INT,3,FRACTIONAL_TRUNCATION", "-3.75,INT,-3,FRACTIONAL_TRUNCATION", "3.0,INT,3,NONE",
            "1e20,INT,2147483647,OUT_OF_RANGE", "130.0,BYTE,-126,OUT_OF_RANGE", "100.0,BYTE,100,NONE",
            "127.5,BYTE,127,OUT_OF_RANGE", "1e20,BYTE,-1,OUT_OF_RANGE", "-1e20,SHORT,0,OUT_OF_RANGE",
            "1e20,CHAR,65535,OUT_OF_RANGE", "0x1p63,LONG,9223372036854775807,OUT_OF_RANGE",
            "0x1.fffffffffffffp62,LONG,9223372036854774784,NONE", "-0x1p63,LONG,-9223372036854775808,NONE",
            "-0x1.0000000000001p63,LONG,-9223372036854775808,OUT_OF_RANGE",
            "NaN,INT,0,UNDETERMINED", "Infinity,INT,2147483647,OUT_OF_RANGE",
            "-Infinity,LONG,-9223372036854775808,OUT_OF_RANGE", "-0.0,INT,0,NONE"
    })
    void floatingToIntegral(double n, NumericType target, long expected, LossKind loss) {
        checkConversion(new NumericValue(DOUBLE, n), new NumericValue(target, expected), loss);
    }

    private static void checkConversion(NumericValue source, NumericValue expected, LossKind loss) {
        var result = convert(source, expected.type());
        assertEquals(source, result.source());
        assertEquals(expected, result.converted());
        assertEquals(loss, result.loss());
    }
}
