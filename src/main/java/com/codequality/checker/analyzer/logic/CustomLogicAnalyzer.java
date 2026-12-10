package com.codequality.checker.analyzer.logic;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.expr.ArrayAccessExpr;
import com.github.javaparser.ast.expr.BinaryExpr;
import com.github.javaparser.ast.expr.BooleanLiteralExpr;
import com.github.javaparser.ast.expr.CharLiteralExpr;
import com.github.javaparser.ast.expr.EnclosedExpr;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.FieldAccessExpr;
import com.github.javaparser.ast.expr.IntegerLiteralExpr;
import com.github.javaparser.ast.expr.LongLiteralExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.UnaryExpr;
import com.github.javaparser.ast.stmt.BlockStmt;
import com.github.javaparser.ast.stmt.ForStmt;
import com.github.javaparser.ast.stmt.IfStmt;
import com.github.javaparser.ast.stmt.ReturnStmt;
import com.codequality.checker.analyzer.CodeAnalyzer;
import com.codequality.checker.analyzer.EngineAnalysisResult;
import com.codequality.checker.analyzer.MissingSemicolonRecovery;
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
        var parser = new JavaParser(configuration);
        var parsed = parser.parse(sourceCode);
        if (parsed.isSuccessful()) {
            return EngineAnalysisResult.success(findDefects(fileName, parsed.getResult().orElseThrow()));
        }

        var recovery = MissingSemicolonRecovery.tryRepair(sourceCode);
        if (recovery.isPresent()) {
            var repair = recovery.orElseThrow();
            var repaired = parser.parse(repair.source());
            if (repaired.isSuccessful()) {
                var defects = findDefects(fileName, repaired.getResult().orElseThrow()).stream()
                        .map(repair::restoreLocation)
                        .toList();
                return EngineAnalysisResult.partial(defects,
                        "Logic checks ran on a copy with missing semicolons restored.");
            }
        }

        var recovered = parsed.getResult().filter(unit -> unit.getParsed() == Node.Parsedness.PARSED);
        if (recovered.isPresent()) {
            return EngineAnalysisResult.partial(findDefects(fileName, recovered.orElseThrow()),
                    "Logic checks covered the parts of the source that could be parsed.");
        }
        return EngineAnalysisResult.skipped("Logic checks could not run because the source could not be parsed.");
    }

    private static List<Defect> findDefects(String fileName, Node unit) {
        var defects = new ArrayList<Defect>();

        for (IfStmt statement : unit.findAll(IfStmt.class)) {
            if (unwrap(statement.getCondition()) instanceof BooleanLiteralExpr literal) {
                defects.add(finding(fileName, statement.getCondition(), "Constant condition", Severity.LOW,
                        "This if condition is always " + literal.getValue() + ".",
                        "Use a condition that can vary, or keep only the branch that can run."));
            } else if (statement.getThenStmt() instanceof BlockStmt block && block.isEmpty()
                    && block.getAllContainedComments().isEmpty() && block.getComment().isEmpty()
                    && statement.getElseStmt().isEmpty()) {
                defects.add(finding(fileName, statement.getThenStmt(), "Empty conditional branch", Severity.LOW,
                        "The if branch contains no statements.",
                        "Add the intended statements or remove the empty conditional if the condition has no side effects."));
            }
        }
        for (ForStmt loop : unit.findAll(ForStmt.class)) {
            checkArrayLoop(fileName, loop, defects);
        }
        for (BinaryExpr expression : unit.findAll(BinaryExpr.class)) {
            if ((expression.getOperator() == BinaryExpr.Operator.DIVIDE
                    || expression.getOperator() == BinaryExpr.Operator.REMAINDER)
                    && isIntegralLiteral(expression.getLeft())
                    && (isZeroLiteral(expression.getRight()) || hasZeroLocalDivisor(expression))) {
                defects.add(finding(fileName, expression.getRight(), "Division by zero", Severity.HIGH,
                        "This integer division or remainder uses a zero divisor.",
                        "Replace the divisor with a nonzero value."));
            }
        }
        return List.copyOf(defects);
    }

    private static boolean hasZeroLocalDivisor(BinaryExpr expression) {
        if (!(unwrap(expression.getRight()) instanceof NameExpr divisor)
                || !(expression.getParentNode().orElse(null) instanceof ReturnStmt statement)
                || !(statement.getParentNode().orElse(null) instanceof BlockStmt block)) {
            return false;
        }
        int index = block.getStatements().indexOf(statement);
        if (index < 1 || !block.getStatement(index - 1).isExpressionStmt()) {
            return false;
        }
        var previous = block.getStatement(index - 1).asExpressionStmt().getExpression();
        return previous.isVariableDeclarationExpr() && previous.asVariableDeclarationExpr().getVariables().size() == 1
                && previous.asVariableDeclarationExpr().getVariables().stream()
                .anyMatch(variable -> variable.getNameAsString().equals(divisor.getNameAsString())
                        && List.of("byte", "short", "char", "int", "long").contains(variable.getTypeAsString())
                        && variable.getInitializer().filter(CustomLogicAnalyzer::isZeroLiteral).isPresent());
    }

    private static void checkArrayLoop(String fileName, ForStmt loop, List<Defect> defects) {
        var condition = loop.getCompare().map(CustomLogicAnalyzer::unwrap).orElse(null);
        if (!(condition instanceof BinaryExpr comparison)
                || comparison.getOperator() != BinaryExpr.Operator.LESS_EQUALS
                || !(unwrap(comparison.getLeft()) instanceof NameExpr index)
                || !(unwrap(comparison.getRight()) instanceof FieldAccessExpr length)
                || !length.getNameAsString().equals("length")) {
            return;
        }

        boolean incrementsIndex = loop.getUpdate().stream().anyMatch(update -> update instanceof UnaryExpr unary
                && (unary.getOperator() == UnaryExpr.Operator.POSTFIX_INCREMENT
                    || unary.getOperator() == UnaryExpr.Operator.PREFIX_INCREMENT)
                && unwrap(unary.getExpression()).equals(index));
        if (incrementsIndex && loop.getBody().findFirst(ArrayAccessExpr.class,
                access -> unwrap(access.getName()).equals(unwrap(length.getScope()))
                        && unwrap(access.getIndex()).equals(index)).isPresent()) {
            defects.add(finding(fileName, condition, "Potential array index out of bounds", Severity.MEDIUM,
                    "The loop can index the array at its length, which is past the last valid index.",
                    "Use < instead of <= to stop before the index reaches the array length."));
        }
    }

    private static boolean isIntegralLiteral(Expression expression) {
        var operand = withoutNumericSign(expression);
        return operand instanceof IntegerLiteralExpr || operand instanceof LongLiteralExpr
                || operand instanceof CharLiteralExpr;
    }

    private static boolean isZeroLiteral(Expression expression) {
        var operand = withoutNumericSign(expression);
        if (operand instanceof IntegerLiteralExpr literal) {
            return literal.getValue().replace("_", "").matches("(?:0[xXbB])?0+");
        }
        if (operand instanceof LongLiteralExpr literal) {
            return literal.getValue().replace("_", "").matches("(?:0[xXbB])?0+[lL]");
        }
        return false;
    }

    private static Expression withoutNumericSign(Expression expression) {
        expression = unwrap(expression);
        while (expression instanceof UnaryExpr unary && (unary.getOperator() == UnaryExpr.Operator.PLUS
                || unary.getOperator() == UnaryExpr.Operator.MINUS)) {
            expression = unwrap(unary.getExpression());
        }
        return expression;
    }

    private static Expression unwrap(Expression expression) {
        while (expression instanceof EnclosedExpr enclosed) {
            expression = enclosed.getInner();
        }
        return expression;
    }

    private static Defect finding(String fileName, Node node, String name, Severity severity,
                                  String description, String solution) {
        var position = node.getBegin().orElseThrow();
        return new Defect(UUID.randomUUID(), name, DefectType.LOGIC, severity, fileName,
                position.line, position.column, description, solution);
    }
}
