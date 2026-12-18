package com.codequality.checker.analyzer.logic;

import static com.codequality.checker.analyzer.logic.LogicExpressions.integer;
import static com.codequality.checker.analyzer.logic.LogicExpressions.integral;
import static com.codequality.checker.analyzer.logic.LogicExpressions.sameName;
import static com.codequality.checker.analyzer.logic.LogicExpressions.step;
import static com.codequality.checker.analyzer.logic.LogicExpressions.truth;
import static com.codequality.checker.analyzer.logic.LogicExpressions.unwrap;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.expr.ArrayAccessExpr;
import com.github.javaparser.ast.expr.BinaryExpr;
import com.github.javaparser.ast.expr.ConditionalExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.FieldAccessExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.stmt.DoStmt;
import com.github.javaparser.ast.stmt.ForStmt;
import com.github.javaparser.ast.stmt.IfStmt;
import com.github.javaparser.ast.stmt.Statement;
import com.github.javaparser.ast.stmt.WhileStmt;
import com.codequality.checker.analyzer.CodeAnalyzer;
import com.codequality.checker.analyzer.EngineAnalysisResult;
import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DefectType;
import com.codequality.checker.model.DetectionEngine;
import com.codequality.checker.model.Severity;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class CustomLogicAnalyzer implements CodeAnalyzer {
    private static final String PARSE_FAILURE = "The source could not be parsed, so logic checks were not run.";
    private static final String PARTIAL_MESSAGE = "Part of the source could not be parsed, "
            + "so logic checks ran only on the sections that were parsed reliably.";

    @Override
    public DetectionEngine engine() {
        return DetectionEngine.CUSTOM_LOGIC;
    }

    @Override
    public boolean isImplemented() {
        return true;
    }

    @Override
    public List<Defect> analyze(String fileName, String sourceCode) {
        return analyzeWithStatus(fileName, sourceCode).defects();
    }

    @Override
    public EngineAnalysisResult analyzeWithStatus(String fileName, String sourceCode) {
        var configuration = new ParserConfiguration().setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_21);
        var parsed = new JavaParser(configuration).parse(sourceCode);
        if (parsed.getResult().isEmpty()) return EngineAnalysisResult.failed(PARSE_FAILURE);

        var unit = parsed.getResult().orElseThrow();
        var scope = parsed.isSuccessful() ? null : new RecoveryScope(unit, parsed.getProblems(), sourceCode);
        var defects = new ArrayList<Defect>();

        for (IfStmt statement : unit.findAll(IfStmt.class)) {
            if (scope != null && !scope.allows(statement.getCondition(), RecoveryScope.nameFree(statement.getCondition()))) continue;
            var value = truth(statement.getCondition());
            if (value != null) {
                defects.add(finding(fileName, statement.getCondition(), "Constant condition", Severity.LOW,
                        "This if condition is always " + value + ".",
                        "Use a condition that can vary, or keep only the branch that can run."));
            }
        }
        for (ConditionalExpr expression : unit.findAll(ConditionalExpr.class)) {
            if (scope != null && !scope.allows(expression, RecoveryScope.nameFree(expression.getCondition()))) continue;
            var value = truth(expression.getCondition());
            if (value != null) {
                defects.add(finding(fileName, value ? expression.getElseExpr() : expression.getThenExpr(),
                        "Dead conditional branch", Severity.LOW,
                        "This expression is never selected because the condition is always " + value + ".",
                        "Keep the expression selected by the condition or correct the condition."));
            }
        }
        for (ForStmt loop : unit.findAll(ForStmt.class)) {
            var condition = loop.getCompare().map(LogicExpressions::unwrap).orElse(null);
            if (scope != null && !scope.allows(loop, true)) continue;
            if (scope == null || scope.allows(loop, RecoveryScope.nameFree(condition))) {
                checkInfiniteLoop(fileName, loop, loop.getBody(), condition, defects);
            }
            if (condition != null && (scope == null || scope.allows(loop, RecoveryScope.selfContained(loop)))
                    && LogicLoops.movesAwayFromBound(loop, condition)) {
                defects.add(incorrectLoopDirection(fileName, condition));
            }
            checkArrayLoop(fileName, loop, condition, defects);
        }
        for (WhileStmt loop : unit.findAll(WhileStmt.class)) {
            if (scope == null || scope.allows(loop, RecoveryScope.nameFree(loop.getCondition()))) {
                checkInfiniteLoop(fileName, loop, loop.getBody(), loop.getCondition(), defects);
            }
            if ((scope == null || scope.allows(loop, false)) && LogicLoops.movesAwayFromBound(loop)) {
                defects.add(incorrectLoopDirection(fileName, loop.getCondition()));
            }
        }
        for (DoStmt loop : unit.findAll(DoStmt.class)) {
            if (scope != null && !scope.allows(loop, RecoveryScope.nameFree(loop.getCondition()))) continue;
            checkInfiniteLoop(fileName, loop, loop.getBody(), loop.getCondition(), defects);
        }
        for (BinaryExpr expression : unit.findAll(BinaryExpr.class)) {
            if (expression.getOperator() != BinaryExpr.Operator.DIVIDE
                    && expression.getOperator() != BinaryExpr.Operator.REMAINDER) continue;
            if (scope != null && !scope.allows(expression, RecoveryScope.nameFree(expression))) continue;
            var divisor = integer(expression.getRight());
            if (divisor != null && divisor.longValue() == 0 && integral(expression.getLeft())) {
                defects.add(finding(fileName, expression.getRight(), "Division by zero", Severity.HIGH,
                        "This integer division or remainder uses a zero divisor.",
                        "Replace the divisor with a nonzero value."));
            }
        }
        if (scope == null) return EngineAnalysisResult.success(defects);
        return scope.examined() ? EngineAnalysisResult.partial(defects, PARTIAL_MESSAGE)
                : EngineAnalysisResult.failed(PARSE_FAILURE);
    }

    private static Defect incorrectLoopDirection(String fileName, Expression condition) {
        return finding(fileName, condition, "Incorrect loop direction", Severity.MEDIUM,
                "The loop update moves the index away from the stopping bound.",
                "Reverse the index update or correct the comparison.");
    }

    private static void checkInfiniteLoop(String fileName, Statement loop, Statement body, Expression condition,
                                          List<Defect> defects) {
        if ((condition == null || Boolean.TRUE.equals(truth(condition))) && !LogicLoops.hasExit(loop, body)) {
            defects.add(finding(fileName, condition == null ? loop : condition, "Infinite loop", Severity.MEDIUM,
                    "This loop has an always-true or omitted condition and no detected exit.",
                    "Add a reachable exit or use a condition that becomes false."));
        }
    }

    private static void checkArrayLoop(String fileName, ForStmt loop, Expression condition, List<Defect> defects) {
        if (!(condition instanceof BinaryExpr comparison)
                || comparison.getOperator() != BinaryExpr.Operator.LESS_EQUALS
                || !(unwrap(comparison.getLeft()) instanceof NameExpr index)
                || !(unwrap(comparison.getRight()) instanceof FieldAccessExpr length)
                || !length.getNameAsString().equals("length")) {
            return;
        }

        var array = unwrap(length.getScope());
        boolean incrementsIndex = loop.getUpdate().stream().anyMatch(update -> step(update, index.getNameAsString()) > 0);
        if (incrementsIndex && loop.getBody().findFirst(ArrayAccessExpr.class,
                access -> unwrap(access.getName()).equals(array)
                        && sameName(access.getIndex(), index.getNameAsString())
                        && !LogicLoops.isGuarded(access, loop.getBody(), index, array)).isPresent()) {
            defects.add(finding(fileName, condition, "Potential array index out of bounds", Severity.MEDIUM,
                    "The loop can index the array at its length, which is past the last valid index.",
                    "Use < instead of <= to stop before the index reaches the array length."));
        }
    }

    private static Defect finding(String fileName, Node node, String name, Severity severity,
                                  String description, String solution) {
        var position = node.getBegin().orElseThrow();
        return new Defect(UUID.randomUUID(), name, DefectType.LOGIC, severity, fileName,
                position.line, position.column, description, solution);
    }
}
