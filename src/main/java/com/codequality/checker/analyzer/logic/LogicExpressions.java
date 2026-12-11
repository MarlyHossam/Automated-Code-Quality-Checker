package com.codequality.checker.analyzer.logic;

import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.CallableDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.AssignExpr;
import com.github.javaparser.ast.expr.BinaryExpr;
import com.github.javaparser.ast.expr.BooleanLiteralExpr;
import com.github.javaparser.ast.expr.CastExpr;
import com.github.javaparser.ast.expr.CharLiteralExpr;
import com.github.javaparser.ast.expr.EnclosedExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.IntegerLiteralExpr;
import com.github.javaparser.ast.expr.LambdaExpr;
import com.github.javaparser.ast.expr.LongLiteralExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.ObjectCreationExpr;
import com.github.javaparser.ast.expr.UnaryExpr;
import com.github.javaparser.ast.expr.VariableDeclarationExpr;
import com.github.javaparser.ast.stmt.BlockStmt;
import com.github.javaparser.ast.stmt.CatchClause;
import com.github.javaparser.ast.stmt.ForEachStmt;
import com.github.javaparser.ast.stmt.ForStmt;
import com.github.javaparser.ast.stmt.Statement;
import com.github.javaparser.ast.stmt.TryStmt;
import com.github.javaparser.ast.type.Type;

final class LogicExpressions {
    private LogicExpressions() {}

    static Expression unwrap(Expression expression) {
        while (expression instanceof EnclosedExpr enclosed) {
            expression = enclosed.getInner();
        }
        return expression;
    }

    static Boolean truth(Expression expression) {
        return truth(expression, 20);
    }

    private static Boolean truth(Expression expression, int remaining) {
        if (remaining == 0) return null;
        expression = unwrap(expression);
        if (expression instanceof BooleanLiteralExpr literal) return literal.getValue();
        if (expression instanceof NameExpr name) {
            var local = local(name);
            return local != null && local.stable() && local.variable().getTypeAsString().equals("boolean")
                    ? local.variable().getInitializer().map(value -> truth(value, remaining - 1)).orElse(null) : null;
        }
        if (expression instanceof UnaryExpr unary && unary.getOperator() == UnaryExpr.Operator.LOGICAL_COMPLEMENT) {
            Boolean value = truth(unary.getExpression(), remaining - 1);
            return value == null ? null : !value;
        }
        if (!(expression instanceof BinaryExpr binary)) return null;
        var operator = binary.getOperator();
        if (operator == BinaryExpr.Operator.AND || operator == BinaryExpr.Operator.OR) {
            Boolean left = truth(binary.getLeft(), remaining - 1);
            if (left != null && left == (operator == BinaryExpr.Operator.OR)) return left;
            Boolean right = truth(binary.getRight(), remaining - 1);
            if (left != null) return right;
            if (right != null && right == (operator == BinaryExpr.Operator.OR)) return right;
            return operator == BinaryExpr.Operator.AND && contradictory(binary) ? Boolean.FALSE : null;
        }
        Number left = integer(binary.getLeft(), remaining - 1);
        Number right = integer(binary.getRight(), remaining - 1);
        if (left != null && right != null) return compare(operator, left.longValue(), right.longValue());
        if (operator == BinaryExpr.Operator.EQUALS || operator == BinaryExpr.Operator.NOT_EQUALS) {
            Boolean a = truth(binary.getLeft(), remaining - 1);
            Boolean b = truth(binary.getRight(), remaining - 1);
            if (a != null && b != null) return a.equals(b) == (operator == BinaryExpr.Operator.EQUALS);
        }
        return null;
    }

    static Boolean compare(BinaryExpr.Operator operator, long left, long right) {
        return switch (operator) {
            case LESS -> left < right;
            case LESS_EQUALS -> left <= right;
            case GREATER -> left > right;
            case GREATER_EQUALS -> left >= right;
            case EQUALS -> left == right;
            case NOT_EQUALS -> left != right;
            default -> null;
        };
    }

    private static boolean contradictory(BinaryExpr conjunction) {
        if (oppositeBooleans(conjunction.getLeft(), conjunction.getRight())
                || oppositeBooleans(conjunction.getRight(), conjunction.getLeft())) return true;
        var first = bound(conjunction.getLeft());
        var second = bound(conjunction.getRight());
        if (first == null || second == null || !first.name().getNameAsString().equals(second.name().getNameAsString())) {
            return false;
        }
        if (first.excluded() != null) return excludesOnlyValue(first, second);
        if (second.excluded() != null) return excludesOnlyValue(second, first);
        return first.maximum() < second.minimum() || second.maximum() < first.minimum();
    }

    private static boolean oppositeBooleans(Expression left, Expression right) {
        if (!(unwrap(left) instanceof NameExpr name)
                || !(unwrap(right) instanceof UnaryExpr unary)
                || unary.getOperator() != UnaryExpr.Operator.LOGICAL_COMPLEMENT
                || !sameName(unary.getExpression(), name.getNameAsString())) return false;
        var type = typeOf(name);
        return type != null && type.asString().equals("boolean");
    }

    private static boolean excludesOnlyValue(Bound exclusion, Bound other) {
        return other.excluded() == null && other.minimum() == other.maximum() && exclusion.excluded() == other.minimum();
    }

    private static Bound bound(Expression expression) {
        if (!(unwrap(expression) instanceof BinaryExpr binary)) return null;
        var left = unwrap(binary.getLeft());
        var right = unwrap(binary.getRight());
        var operator = binary.getOperator();
        if (right instanceof NameExpr && !(left instanceof NameExpr)) {
            var previous = left;
            left = right;
            right = previous;
            operator = reverse(operator);
        }
        if (!(left instanceof NameExpr name) || !isIntegralType(typeOf(name))) return null;
        var value = integer(right);
        if (value == null) return null;
        long n = value.longValue();
        return switch (operator) {
            case EQUALS -> new Bound(name, n, n, null);
            case NOT_EQUALS -> new Bound(name, Long.MIN_VALUE, Long.MAX_VALUE, n);
            case LESS -> n == Long.MIN_VALUE ? null : new Bound(name, Long.MIN_VALUE, n - 1, null);
            case LESS_EQUALS -> new Bound(name, Long.MIN_VALUE, n, null);
            case GREATER -> n == Long.MAX_VALUE ? null : new Bound(name, n + 1, Long.MAX_VALUE, null);
            case GREATER_EQUALS -> new Bound(name, n, Long.MAX_VALUE, null);
            default -> null;
        };
    }

    static BinaryExpr.Operator reverse(BinaryExpr.Operator operator) {
        return switch (operator) {
            case LESS -> BinaryExpr.Operator.GREATER;
            case LESS_EQUALS -> BinaryExpr.Operator.GREATER_EQUALS;
            case GREATER -> BinaryExpr.Operator.LESS;
            case GREATER_EQUALS -> BinaryExpr.Operator.LESS_EQUALS;
            default -> operator;
        };
    }

    private record Bound(NameExpr name, long minimum, long maximum, Long excluded) {}

    static Number integer(Expression expression) {
        return integer(expression, 20);
    }

    private static Number integer(Expression expression, int remaining) {
        if (remaining == 0) return null;
        expression = unwrap(expression);
        try {
            if (expression instanceof IntegerLiteralExpr value) return value.asNumber().intValue();
            if (expression instanceof LongLiteralExpr value) return value.asNumber().longValue();
            if (expression instanceof CharLiteralExpr value) return (int) value.asChar();
        } catch (IllegalArgumentException exception) {
            return null;
        }
        if (expression instanceof NameExpr name) {
            var local = local(name);
            return local == null || !local.stable() ? null : initialInteger(local.variable(), remaining - 1);
        }
        if (expression instanceof CastExpr cast && isIntegralType(cast.getType())) {
            var value = integer(cast.getExpression(), remaining - 1);
            return value == null ? null : convert(value.longValue(), cast.getType());
        }
        if (expression instanceof UnaryExpr unary) {
            var value = integer(unary.getExpression(), remaining - 1);
            if (value == null) return null;
            long n = value.longValue();
            return switch (unary.getOperator()) {
                case PLUS -> value;
                case MINUS -> promoted(-n, value instanceof Long);
                case BITWISE_COMPLEMENT -> promoted(~n, value instanceof Long);
                default -> null;
            };
        }
        if (!(expression instanceof BinaryExpr binary)) return null;
        if (binary.getOperator() == BinaryExpr.Operator.MINUS && unwrap(binary.getLeft()) instanceof NameExpr name
                && sameName(binary.getRight(), name.getNameAsString())) {
            var type = typeOf(name);
            if (isIntegralType(type)) return promoted(0, type.asString().equals("long"));
        }
        Number left = integer(binary.getLeft(), remaining - 1);
        Number right = integer(binary.getRight(), remaining - 1);
        if (left == null || right == null) return null;
        long a = left.longValue();
        long b = right.longValue();
        boolean wide = left instanceof Long || right instanceof Long;
        return switch (binary.getOperator()) {
            case PLUS -> promoted(a + b, wide);
            case MINUS -> promoted(a - b, wide);
            case MULTIPLY -> promoted(a * b, wide);
            case DIVIDE -> b == 0 ? null : promoted(a / b, wide);
            case REMAINDER -> b == 0 ? null : promoted(a % b, wide);
            case BINARY_AND -> promoted(a & b, wide);
            case BINARY_OR -> promoted(a | b, wide);
            case XOR -> promoted(a ^ b, wide);
            case LEFT_SHIFT -> left instanceof Long ? promoted(a << b, true) : promoted((int) a << b, false);
            case SIGNED_RIGHT_SHIFT -> left instanceof Long ? promoted(a >> b, true) : promoted((int) a >> b, false);
            case UNSIGNED_RIGHT_SHIFT -> left instanceof Long ? promoted(a >>> b, true) : promoted((int) a >>> b, false);
            default -> null;
        };
    }

    private static Number promoted(long value, boolean wide) {
        if (wide) return value;
        return (int) value;
    }

    private static Number convert(long value, Type type) {
        return switch (type.asPrimitiveType().getType()) {
            case BYTE -> (int) (byte) value;
            case SHORT -> (int) (short) value;
            case CHAR -> (int) (char) value;
            case INT -> (int) value;
            case LONG -> value;
            default -> null;
        };
    }

    private static Number initialInteger(VariableDeclarator variable, int remaining) {
        var type = variable.getType();
        if (!type.isVarType() && !isIntegralType(type)) return null;
        var value = variable.getInitializer().map(init -> integer(init, remaining)).orElse(null);
        return value == null || type.isVarType() ? value : convert(value.longValue(), type);
    }

    static boolean integral(Expression expression) {
        expression = unwrap(expression);
        if (expression instanceof IntegerLiteralExpr || expression instanceof LongLiteralExpr
                || expression instanceof CharLiteralExpr) return true;
        if (expression instanceof NameExpr name) {
            var local = local(name);
            if (local != null && local.variable().getType().isVarType()) {
                return initialInteger(local.variable(), 19) != null;
            }
            return isIntegralType(typeOf(name));
        }
        if (expression instanceof CastExpr cast) return isIntegralType(cast.getType());
        if (expression instanceof UnaryExpr unary) {
            return switch (unary.getOperator()) {
                case PLUS, MINUS, BITWISE_COMPLEMENT -> integral(unary.getExpression());
                default -> false;
            };
        }
        if (expression instanceof BinaryExpr binary) {
            return switch (binary.getOperator()) {
                case PLUS, MINUS, MULTIPLY, DIVIDE, REMAINDER, BINARY_AND, BINARY_OR, XOR,
                     LEFT_SHIFT, SIGNED_RIGHT_SHIFT, UNSIGNED_RIGHT_SHIFT ->
                        integral(binary.getLeft()) && integral(binary.getRight());
                default -> false;
            };
        }
        return false;
    }

    private static Type typeOf(NameExpr name) {
        var local = local(name);
        if (local != null) return local.variable().getType();
        for (Node node = name; node.getParentNode().isPresent();) {
            node = node.getParentNode().orElseThrow();
            if (node instanceof LambdaExpr || declaresLoopVariable(node, name.getNameAsString()) || node instanceof ForEachStmt
                    || node instanceof CatchClause || node instanceof TryStmt) return null;
            if (node instanceof CallableDeclaration<?> callable) {
                return callable.getParameterByName(name.getNameAsString()).map(parameter -> parameter.getType()).orElse(null);
            }
        }
        return null;
    }

    private static boolean isIntegralType(Type type) {
        return type != null && type.isPrimitiveType() && switch (type.asPrimitiveType().getType()) {
            case BYTE, SHORT, CHAR, INT, LONG -> true;
            default -> false;
        };
    }

    private record Local(VariableDeclarator variable, boolean stable) {}

    private static Local local(NameExpr reference) {
        return local(reference, null);
    }

    static Number integerAtLoopEntry(NameExpr reference, Statement loop) {
        var declaration = local(reference, loop);
        return declaration == null || !declaration.stable() ? null : initialInteger(declaration.variable(), 19);
    }

    private static Local local(NameExpr reference, Statement loopAtEntry) {
        String name = reference.getNameAsString();
        boolean stable = true;
        Node child = reference;
        for (Node parent = child.getParentNode().orElse(null); parent != null;
             child = parent, parent = parent.getParentNode().orElse(null)) {
            if (parent instanceof CallableDeclaration<?> || parent instanceof LambdaExpr
                    || parent instanceof ObjectCreationExpr || parent instanceof ForEachStmt
                    || parent instanceof CatchClause || parent instanceof TryStmt || declaresLoopVariable(parent, name)) return null;
            if (!(parent instanceof BlockStmt block) || !(child instanceof Statement statement)) continue;
            stable &= statement == loopAtEntry || !writesName(statement, name);
            int index = statementIndex(block, statement);
            for (int i = index - 1; i >= 0; i--) {
                var prior = block.getStatement(i);
                if (prior.isExpressionStmt() && prior.asExpressionStmt().getExpression() instanceof VariableDeclarationExpr declaration) {
                    for (var variable : declaration.getVariables()) {
                        if (variable.getNameAsString().equals(name)) {
                            return new Local(variable, stable && declaration.getVariables().size() == 1);
                        }
                    }
                }
                stable &= !writesName(prior, name);
            }
        }
        return null;
    }

    private static boolean declaresLoopVariable(Node node, String name) {
        return node instanceof ForStmt loop && loop.getInitialization().stream()
                .filter(VariableDeclarationExpr.class::isInstance).map(VariableDeclarationExpr.class::cast)
                .flatMap(declaration -> declaration.getVariables().stream())
                .anyMatch(variable -> variable.getNameAsString().equals(name));
    }

    static int statementIndex(BlockStmt block, Statement statement) {
        for (int i = 0; i < block.getStatements().size(); i++) {
            if (block.getStatement(i) == statement) return i;
        }
        return -1;
    }

    static boolean writesName(Node node, String name) {
        return node.findFirst(AssignExpr.class, assign -> sameName(assign.getTarget(), name)).isPresent()
                || node.findFirst(UnaryExpr.class, unary -> step(unary, name) != 0).isPresent();
    }

    static boolean sameName(Expression expression, String name) {
        return unwrap(expression) instanceof NameExpr variable && variable.getNameAsString().equals(name);
    }

    static int step(Expression update, String name) {
        if (!(unwrap(update) instanceof UnaryExpr unary) || !sameName(unary.getExpression(), name)) return 0;
        return switch (unary.getOperator()) {
            case PREFIX_INCREMENT, POSTFIX_INCREMENT -> 1;
            case PREFIX_DECREMENT, POSTFIX_DECREMENT -> -1;
            default -> 0;
        };
    }
}
