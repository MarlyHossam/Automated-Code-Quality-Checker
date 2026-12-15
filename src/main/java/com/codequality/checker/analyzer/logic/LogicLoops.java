package com.codequality.checker.analyzer.logic;

import static com.codequality.checker.analyzer.logic.LogicExpressions.compare;
import static com.codequality.checker.analyzer.logic.LogicExpressions.integer;
import static com.codequality.checker.analyzer.logic.LogicExpressions.integerAtLoopEntry;
import static com.codequality.checker.analyzer.logic.LogicExpressions.reverse;
import static com.codequality.checker.analyzer.logic.LogicExpressions.sameName;
import static com.codequality.checker.analyzer.logic.LogicExpressions.statementIndex;
import static com.codequality.checker.analyzer.logic.LogicExpressions.step;
import static com.codequality.checker.analyzer.logic.LogicExpressions.unwrap;
import static com.codequality.checker.analyzer.logic.LogicExpressions.writesName;

import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.CallableDeclaration;
import com.github.javaparser.ast.expr.ArrayAccessExpr;
import com.github.javaparser.ast.expr.BinaryExpr;
import com.github.javaparser.ast.expr.BooleanLiteralExpr;
import com.github.javaparser.ast.expr.ConditionalExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.FieldAccessExpr;
import com.github.javaparser.ast.expr.IntegerLiteralExpr;
import com.github.javaparser.ast.expr.LambdaExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.ObjectCreationExpr;
import com.github.javaparser.ast.expr.SimpleName;
import com.github.javaparser.ast.expr.UnaryExpr;
import com.github.javaparser.ast.expr.VariableDeclarationExpr;
import com.github.javaparser.ast.stmt.BlockStmt;
import com.github.javaparser.ast.stmt.BreakStmt;
import com.github.javaparser.ast.stmt.ContinueStmt;
import com.github.javaparser.ast.stmt.DoStmt;
import com.github.javaparser.ast.stmt.ForEachStmt;
import com.github.javaparser.ast.stmt.ForStmt;
import com.github.javaparser.ast.stmt.IfStmt;
import com.github.javaparser.ast.stmt.LabeledStmt;
import com.github.javaparser.ast.stmt.ReturnStmt;
import com.github.javaparser.ast.stmt.Statement;
import com.github.javaparser.ast.stmt.SwitchStmt;
import com.github.javaparser.ast.stmt.ThrowStmt;
import com.github.javaparser.ast.stmt.WhileStmt;

final class LogicLoops {
    private LogicLoops() {}

    static boolean hasExit(Statement loop, Statement body) {
        return body.findFirst(BreakStmt.class, statement -> runsInLoop(statement, loop) && exitsLoop(statement, loop)).isPresent()
                || body.findFirst(ContinueStmt.class, statement -> runsInLoop(statement, loop)
                        && statement.getLabel().filter(label -> targetsOuterLoop(statement, loop, label)).isPresent()).isPresent()
                || body.findFirst(ReturnStmt.class, statement -> runsInLoop(statement, loop)).isPresent()
                || body.findFirst(ThrowStmt.class, statement -> runsInLoop(statement, loop)).isPresent();
    }

    private static boolean exitsLoop(BreakStmt statement, Statement loop) {
        for (Node parent = statement.getParentNode().orElse(null); parent != null;
             parent = parent.getParentNode().orElse(null)) {
            if (executionBoundary(parent)) return false;
            if (statement.getLabel().isPresent()) {
                if (parent instanceof LabeledStmt labeled && statement.getLabel().orElseThrow().equals(labeled.getLabel())) {
                    return labeled.isAncestorOf(loop);
                }
            } else if (parent == loop || parent instanceof ForStmt || parent instanceof ForEachStmt
                    || parent instanceof WhileStmt || parent instanceof DoStmt || parent instanceof SwitchStmt) {
                return parent == loop;
            }
        }
        return false;
    }

    private static boolean targetsOuterLoop(Node statement, Statement loop, SimpleName label) {
        for (Node parent = statement.getParentNode().orElse(null); parent != null;
             parent = parent.getParentNode().orElse(null)) {
            if (parent instanceof LabeledStmt labeled && label.equals(labeled.getLabel())) {
                return labeled.getStatement() != loop && labeled.isAncestorOf(loop);
            }
        }
        return false;
    }

    private static boolean runsInLoop(Node statement, Statement loop) {
        Node child = statement;
        for (Node parent = child.getParentNode().orElse(null); parent != null;
             child = parent, parent = parent.getParentNode().orElse(null)) {
            if (parent == loop) return true;
            if (executionBoundary(parent)) return false;
            if (parent instanceof IfStmt branch) {
                // A nonliteral local can change later in the loop, so only fold literal guards here.
                if (unwrap(branch.getCondition()) instanceof BooleanLiteralExpr literal
                        && (child == branch.getThenStmt() ? !literal.getValue() : literal.getValue())) return false;
            }
        }
        return false;
    }

    private static boolean executionBoundary(Node node) {
        return node instanceof LambdaExpr || node instanceof CallableDeclaration<?> || node instanceof ObjectCreationExpr;
    }

    static boolean movesAwayFromBound(ForStmt loop, Expression condition) {
        if (!(condition instanceof BinaryExpr comparison)
                || loop.getInitialization().size() != 1 || loop.getUpdate().size() != 1
                || !(loop.getInitialization().get(0) instanceof VariableDeclarationExpr declaration)
                || declaration.getVariables().size() != 1) return false;
        var variable = declaration.getVariable(0);
        String name = variable.getNameAsString();
        var type = variable.getTypeAsString();
        if (!type.equals("int") && !type.equals("long")) return false;
        var operator = comparison.getOperator();
        var bound = comparison.getRight();
        if (!sameName(comparison.getLeft(), name)) {
            if (!sameName(bound, name)) return false;
            bound = comparison.getLeft();
            operator = reverse(operator);
        }
        if (writesName(loop.getBody(), name) || hasExit(loop, loop.getBody())) return false;
        return movesAway(operator, variable.getInitializer().map(LogicExpressions::integer).orElse(null),
                integer(bound), step(loop.getUpdate().get(0), name));
    }

    static boolean movesAwayFromBound(WhileStmt loop) {
        if (!(unwrap(loop.getCondition()) instanceof BinaryExpr comparison)
                || !(loop.getBody() instanceof BlockStmt body) || hasExit(loop, body)) return false;
        var left = unwrap(comparison.getLeft());
        var right = unwrap(comparison.getRight());
        var operator = comparison.getOperator();
        if (!(left instanceof NameExpr) && right instanceof NameExpr) {
            var originalLeft = left;
            left = right;
            right = originalLeft;
            operator = reverse(operator);
        }
        if (!(left instanceof NameExpr counter)) return false;
        int direction = 0;
        for (var statement : body.getStatements()) {
            if (!writesName(statement, counter.getNameAsString())) continue;
            if (direction != 0 || !statement.isExpressionStmt()) return false;
            direction = step(statement.asExpressionStmt().getExpression(), counter.getNameAsString());
            if (direction == 0) return false;
        }
        return movesAway(operator, integerAtLoopEntry(counter, loop), integer(right), direction);
    }

    private static boolean movesAway(BinaryExpr.Operator operator, Number start, Number limit, int direction) {
        if (start == null || limit == null || !Boolean.TRUE.equals(compare(operator, start.longValue(), limit.longValue()))) {
            return false;
        }
        return switch (operator) {
            case LESS, LESS_EQUALS -> direction < 0;
            case GREATER, GREATER_EQUALS -> direction > 0;
            default -> false;
        };
    }

    static boolean isGuarded(ArrayAccessExpr access, Statement body, NameExpr index, Expression array) {
        if (!(array instanceof NameExpr arrayName)
                || writesName(body, index.getNameAsString()) || writesName(body, arrayName.getNameAsString())) return false;
        Node child = access;
        for (Node parent = child.getParentNode().orElse(null); parent != null;
             child = parent, parent = parent.getParentNode().orElse(null)) {
            if (executionBoundary(parent)) return false;
            if (parent instanceof IfStmt branch) {
                if (child == branch.getThenStmt() && boundsCheck(branch.getCondition(), true, index, array)) return true;
                if (child == branch.getElseStmt().orElse(null)
                        && boundsCheck(branch.getCondition(), false, index, array)) return true;
            }
            if (parent instanceof BinaryExpr binary && child == binary.getRight()) {
                if (binary.getOperator() == BinaryExpr.Operator.AND && boundsCheck(binary.getLeft(), true, index, array)) return true;
                if (binary.getOperator() == BinaryExpr.Operator.OR && boundsCheck(binary.getLeft(), false, index, array)) return true;
            }
            if (parent instanceof ConditionalExpr conditional && (child == conditional.getThenExpr() || child == conditional.getElseExpr())
                    && boundsCheck(conditional.getCondition(), child == conditional.getThenExpr(), index, array)) return true;
            if (parent instanceof BlockStmt block && child instanceof Statement statement) {
                int position = statementIndex(block, statement);
                for (int i = position - 1; i >= 0; i--) {
                    if (block.getStatement(i) instanceof IfStmt guard && exitsBlock(guard.getThenStmt())
                            && boundsCheck(guard.getCondition(), false, index, array)) return true;
                }
            }
            if (parent == body) break;
        }
        return false;
    }

    private static boolean exitsBlock(Statement statement) {
        if (statement instanceof BlockStmt block && block.getStatements().size() == 1) {
            statement = block.getStatement(0);
        }
        return statement.isContinueStmt() || statement.isBreakStmt() || statement.isReturnStmt() || statement.isThrowStmt();
    }

    private static boolean boundsCheck(Expression expression, boolean taken, NameExpr index, Expression array) {
        expression = unwrap(expression);
        if (expression instanceof UnaryExpr unary && unary.getOperator() == UnaryExpr.Operator.LOGICAL_COMPLEMENT) {
            return boundsCheck(unary.getExpression(), !taken, index, array);
        }
        if (!(expression instanceof BinaryExpr comparison)) return false;
        var operator = comparison.getOperator();
        if ((taken && operator == BinaryExpr.Operator.AND) || (!taken && operator == BinaryExpr.Operator.OR)) {
            return boundsCheck(comparison.getLeft(), taken, index, array)
                    || boundsCheck(comparison.getRight(), taken, index, array);
        }
        var left = unwrap(comparison.getLeft());
        var right = unwrap(comparison.getRight());
        if (sameName(right, index.getNameAsString())) {
            var previous = left;
            left = right;
            right = previous;
            operator = reverse(operator);
        }
        if (!sameName(left, index.getNameAsString())) return false;
        if (matchesLength(right, array)) {
            // The enclosing loop already establishes index <= array.length.
            return taken ? operator == BinaryExpr.Operator.LESS || operator == BinaryExpr.Operator.NOT_EQUALS
                    : operator == BinaryExpr.Operator.GREATER_EQUALS || operator == BinaryExpr.Operator.EQUALS;
        }
        return right instanceof BinaryExpr subtraction && subtraction.getOperator() == BinaryExpr.Operator.MINUS
                && matchesLength(unwrap(subtraction.getLeft()), array)
                && unwrap(subtraction.getRight()) instanceof IntegerLiteralExpr one && one.getValue().equals("1")
                && operator == (taken ? BinaryExpr.Operator.LESS_EQUALS : BinaryExpr.Operator.GREATER);
    }

    private static boolean matchesLength(Expression expression, Expression array) {
        return expression instanceof FieldAccessExpr length && length.getNameAsString().equals("length")
                && unwrap(length.getScope()).equals(array);
    }
}
