package com.codequality.checker.analyzer.compiler;

import com.codequality.checker.analyzer.numeric.JavaNumericSemantics;
import com.codequality.checker.analyzer.numeric.JavaNumericSemantics.BinaryOperator;
import com.codequality.checker.analyzer.numeric.JavaNumericSemantics.UnaryOperator;
import com.codequality.checker.analyzer.numeric.NumericType;
import com.codequality.checker.analyzer.numeric.NumericValue;
import com.sun.source.tree.Tree;
import javax.lang.model.type.TypeMirror;

/** Translates attributed javac types, constants and operators. A null value means unknown. */
final class JavacNumericEvaluator {
    private JavacNumericEvaluator() {}

    static NumericType type(TypeMirror mirror) {
        if (mirror == null) return null;
        return switch (mirror.getKind()) {
            case BYTE -> NumericType.BYTE;
            case SHORT -> NumericType.SHORT;
            case CHAR -> NumericType.CHAR;
            case INT -> NumericType.INT;
            case LONG -> NumericType.LONG;
            case FLOAT -> NumericType.FLOAT;
            case DOUBLE -> NumericType.DOUBLE;
            default -> null;
        };
    }

    static NumericValue constant(TypeMirror mirror, Object value) {
        NumericType type = type(mirror);
        if (type == null) return null;
        if (value instanceof Character c) return new NumericValue(type, (int) c);
        return value instanceof Number n ? new NumericValue(type, n) : null;
    }

    static NumericValue assigned(TypeMirror target, NumericValue value) {
        NumericType type = type(target);
        return type == null || value == null ? null : JavaNumericSemantics.convert(value, type).converted();
    }

    static NumericValue unary(Tree.Kind kind, NumericValue operand) {
        if (operand == null) return null;
        UnaryOperator op = switch (kind) {
            case UNARY_PLUS -> UnaryOperator.PLUS;
            case UNARY_MINUS -> UnaryOperator.MINUS;
            case BITWISE_COMPLEMENT -> UnaryOperator.BITWISE_COMPLEMENT;
            default -> null;
        };
        return op == null ? null : JavaNumericSemantics.unary(op, operand).orElse(null);
    }

    static NumericValue binary(Tree.Kind kind, NumericValue left, NumericValue right) {
        if (left == null || right == null) return null;
        BinaryOperator op = switch (kind) {
            case PLUS, PLUS_ASSIGNMENT -> BinaryOperator.ADD;
            case MINUS, MINUS_ASSIGNMENT -> BinaryOperator.SUBTRACT;
            case MULTIPLY, MULTIPLY_ASSIGNMENT -> BinaryOperator.MULTIPLY;
            case DIVIDE, DIVIDE_ASSIGNMENT -> BinaryOperator.DIVIDE;
            case REMAINDER, REMAINDER_ASSIGNMENT -> BinaryOperator.REMAINDER;
            case AND, AND_ASSIGNMENT -> BinaryOperator.BITWISE_AND;
            case OR, OR_ASSIGNMENT -> BinaryOperator.BITWISE_OR;
            case XOR, XOR_ASSIGNMENT -> BinaryOperator.XOR;
            case LEFT_SHIFT, LEFT_SHIFT_ASSIGNMENT -> BinaryOperator.LEFT_SHIFT;
            case RIGHT_SHIFT, RIGHT_SHIFT_ASSIGNMENT -> BinaryOperator.RIGHT_SHIFT;
            case UNSIGNED_RIGHT_SHIFT, UNSIGNED_RIGHT_SHIFT_ASSIGNMENT -> BinaryOperator.UNSIGNED_RIGHT_SHIFT;
            default -> null;
        };
        return op == null ? null : JavaNumericSemantics.binary(op, left, right).orElse(null);
    }
}
