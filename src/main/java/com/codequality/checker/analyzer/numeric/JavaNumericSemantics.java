package com.codequality.checker.analyzer.numeric;

import static com.codequality.checker.analyzer.numeric.NumericType.*;

import java.util.Optional;

/** Stateless Java 21 primitive calculations. Empty results indicate unavailable operations. */
public final class JavaNumericSemantics {
    private JavaNumericSemantics() {}

    public enum UnaryOperator { PLUS, MINUS, BITWISE_COMPLEMENT }

    public enum BinaryOperator {
        ADD, SUBTRACT, MULTIPLY, DIVIDE, REMAINDER,
        BITWISE_AND, BITWISE_OR, XOR, LEFT_SHIFT, RIGHT_SHIFT, UNSIGNED_RIGHT_SHIFT
    }

    public enum LossKind { NONE, OUT_OF_RANGE, FRACTIONAL_TRUNCATION, UNDETERMINED }

    /** The destination type is available from converted().type(). */
    public record ConversionResult(NumericValue source, NumericValue converted, LossKind loss) {}

    public static NumericType unaryPromotion(NumericType type) {
        return switch (type) {
            case BYTE, SHORT, CHAR -> INT;
            default -> type;
        };
    }

    /** Binary numeric promotion for arithmetic. Shifts promote each operand independently. */
    public static NumericType binaryPromotion(NumericType left, NumericType right) {
        if (left == DOUBLE || right == DOUBLE) return DOUBLE;
        if (left == FLOAT || right == FLOAT) return FLOAT;
        if (left == LONG || right == LONG) return LONG;
        return INT;
    }

    public static Optional<NumericValue> unary(UnaryOperator op, NumericValue operand) {
        var type = unaryPromotion(operand.type());
        Number n = operand.value();
        return switch (op) {
            case PLUS -> Optional.of(new NumericValue(type, n));
            case MINUS -> Optional.of(switch (type) {
                case FLOAT -> new NumericValue(FLOAT, -n.floatValue());
                case DOUBLE -> new NumericValue(DOUBLE, -n.doubleValue());
                default -> integralResult(type, -n.longValue());
            });
            case BITWISE_COMPLEMENT -> type.isIntegral()
                    ? Optional.of(integralResult(type, ~n.longValue())) : Optional.empty();
        };
    }

    public static Optional<NumericValue> binary(BinaryOperator op, NumericValue left, NumericValue right) {
        Number a = left.value();
        Number b = right.value();
        var type = binaryPromotion(left.type(), right.type());
        if (type == FLOAT) return floatOperation(op, a.floatValue(), b.floatValue());
        if (type == DOUBLE) return doubleOperation(op, a.doubleValue(), b.doubleValue());

        long x = a.longValue();
        long y = b.longValue();
        if (y == 0 && (op == BinaryOperator.DIVIDE || op == BinaryOperator.REMAINDER)) {
            return Optional.empty();
        }

        // Shift width and distance masking depend only on the promoted left operand (JLS 15.19).
        boolean wide = left.type() == LONG;
        return Optional.of(switch (op) {
            case LEFT_SHIFT -> wide ? new NumericValue(LONG, x << y) : new NumericValue(INT, (int) x << y);
            case RIGHT_SHIFT -> wide ? new NumericValue(LONG, x >> y) : new NumericValue(INT, (int) x >> y);
            case UNSIGNED_RIGHT_SHIFT -> wide ? new NumericValue(LONG, x >>> y) : new NumericValue(INT, (int) x >>> y);
            case ADD -> integralResult(type, x + y);
            case SUBTRACT -> integralResult(type, x - y);
            case MULTIPLY -> integralResult(type, x * y);
            case DIVIDE -> integralResult(type, x / y);
            case REMAINDER -> integralResult(type, x % y);
            case BITWISE_AND -> integralResult(type, x & y);
            case BITWISE_OR -> integralResult(type, x | y);
            case XOR -> integralResult(type, x ^ y);
        });
    }

    // Restore int width after each promoted operation, including Integer.MIN_VALUE / -1.
    private static NumericValue integralResult(NumericType type, long result) {
        return new NumericValue(type, type == INT ? (int) result : result);
    }

    // Keep separate primitive expressions so float operations round at binary32 precision.
    private static Optional<NumericValue> floatOperation(BinaryOperator op, float x, float y) {
        Float result = switch (op) {
            case ADD -> x + y;
            case SUBTRACT -> x - y;
            case MULTIPLY -> x * y;
            case DIVIDE -> x / y;
            case REMAINDER -> x % y;
            default -> null;
        };
        return Optional.ofNullable(result).map(n -> new NumericValue(FLOAT, n));
    }

    private static Optional<NumericValue> doubleOperation(BinaryOperator op, double x, double y) {
        Double result = switch (op) {
            case ADD -> x + y;
            case SUBTRACT -> x - y;
            case MULTIPLY -> x * y;
            case DIVIDE -> x / y;
            case REMAINDER -> x % y;
            default -> null;
        };
        return Optional.ofNullable(result).map(n -> new NumericValue(DOUBLE, n));
    }

    /** Calculates the Java cast independently of any analyzer's reporting policy. */
    public static ConversionResult convert(NumericValue source, NumericType target) {
        if (source.type() == target) return new ConversionResult(source, source, LossKind.NONE);
        Number n = source.value();
        // Number.intValue() on Float/Double performs the intermediate int cast required by JLS 5.1.3.
        NumericValue converted = switch (target) {
            case BYTE -> new NumericValue(BYTE, (byte) n.intValue());
            case SHORT -> new NumericValue(SHORT, (short) n.intValue());
            case CHAR -> new NumericValue(CHAR, (int) (char) n.intValue());
            case INT -> new NumericValue(INT, n.intValue());
            case LONG -> new NumericValue(LONG, n.longValue());
            case FLOAT -> new NumericValue(FLOAT, n.floatValue());
            case DOUBLE -> new NumericValue(DOUBLE, n.doubleValue());
        };
        return new ConversionResult(source, converted, loss(source, converted));
    }

    private static LossKind loss(NumericValue source, NumericValue converted) {
        NumericType target = converted.type();
        Number n = source.value();
        if (target.isFloatingPoint()) {
            // Precision changes are outside the current loss categories. Only certify exact results.
            double result = converted.value().doubleValue();
            boolean exact = source.type().isIntegral()
                    ? result >= -0x1p63 && result < 0x1p63 && (long) result == n.longValue()
                    : result == n.doubleValue();
            return exact ? LossKind.NONE : LossKind.UNDETERMINED;
        }
        if (source.type().isIntegral()) {
            return target.contains(n.longValue()) ? LossKind.NONE : LossKind.OUT_OF_RANGE;
        }

        double value = n.doubleValue();
        if (Double.isNaN(value)) return LossKind.UNDETERMINED;
        // Long.MAX_VALUE rounds up to 2^63 in double. Use that exact exclusive upper bound.
        boolean aboveMax = target == LONG ? value >= 0x1p63 : value > target.maxIntegralValue();
        if (aboveMax || value < target.minIntegralValue()) return LossKind.OUT_OF_RANGE;
        return value == Math.rint(value) ? LossKind.NONE : LossKind.FRACTIONAL_TRUNCATION;
    }
}
