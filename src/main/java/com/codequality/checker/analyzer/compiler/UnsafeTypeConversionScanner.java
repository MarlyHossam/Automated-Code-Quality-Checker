package com.codequality.checker.analyzer.compiler;

import static com.codequality.checker.analyzer.compiler.JavacNumericEvaluator.*;
import static com.codequality.checker.analyzer.numeric.JavaNumericSemantics.LossKind.*;

import com.codequality.checker.analyzer.EngineAnalysisResult;
import com.codequality.checker.analyzer.numeric.JavaNumericSemantics;
import com.codequality.checker.analyzer.numeric.JavaNumericSemantics.ConversionResult;
import com.codequality.checker.analyzer.numeric.NumericType;
import com.codequality.checker.analyzer.numeric.NumericValue;
import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DefectType;
import com.codequality.checker.model.Severity;
import com.sun.source.tree.*;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreePathScanner;
import com.sun.source.util.Trees;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.VariableElement;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** One attributed tree walk per request. Each numeric expression returns its value after its side effects. */
final class UnsafeTypeConversionScanner extends TreePathScanner<NumericValue, Void> {
    private static final Logger LOG = LoggerFactory.getLogger(UnsafeTypeConversionScanner.class);
    private static final int MAX_DEPTH = 128;
    private static final NumericValue ONE = new NumericValue(NumericType.INT, 1);

    private final Trees trees;
    private final String fileName;
    private final int length;
    private final List<Defect> findings = new ArrayList<>();
    private Map<VariableElement, NumericValue> locals = new HashMap<>();
    private int depth;
    private boolean incomplete;

    UnsafeTypeConversionScanner(Trees trees, String fileName, int length) {
        this.trees = trees;
        this.fileName = fileName;
        this.length = length;
    }

    EngineAnalysisResult analyze(CompilationUnitTree unit) {
        try {
            scan(unit, null);
        } catch (CancellationException cancelled) {
            throw cancelled;
        } catch (RuntimeException failure) {
            LOG.warn("Numeric conversion analysis could not finish", failure);
            incomplete = true;
        }
        return incomplete
                ? EngineAnalysisResult.partial(findings, "Some numeric conversions could not be checked.")
                : EngineAnalysisResult.success(findings);
    }

    @Override
    public NumericValue scan(Tree node, Void unused) {
        if (node == null) return null;
        if (Thread.currentThread().isInterrupted()) throw new CancellationException();
        if (depth >= MAX_DEPTH) {
            incomplete = true;
            forgetLocals();
            return null;
        }
        depth++;
        try {
            return switch (node.getKind()) {
                case CLASS, INTERFACE, ENUM, RECORD, ANNOTATION_TYPE, METHOD, LAMBDA_EXPRESSION -> {
                    var outer = locals;
                    locals = new HashMap<>();
                    super.scan(node, null);
                    locals = outer;
                    yield null;
                }
                // A sequential walk cannot establish which writes reach a join or a later iteration.
                // Still check literals and compile-time constants throughout these regions.
                case FOR_LOOP, ENHANCED_FOR_LOOP, WHILE_LOOP, DO_WHILE_LOOP, SWITCH, SWITCH_EXPRESSION,
                     TRY, LABELED_STATEMENT, CONDITIONAL_EXPRESSION, CONDITIONAL_AND, CONDITIONAL_OR, ASSERT -> {
                    var outer = locals;
                    locals = null;
                    super.scan(node, null);
                    locals = outer;
                    forgetLocals();
                    yield null;
                }
                default -> {
                    NumericValue value = super.scan(node, null);
                    // TreeScanner can return the last child's value for an unsupported expression
                    // (e.g. a method's final argument). Only explicitly evaluated nodes have values.
                    yield switch (node) {
                        case LiteralTree t -> value;
                        case IdentifierTree t -> value;
                        case MemberSelectTree t -> value;
                        case ParenthesizedTree t -> value;
                        case UnaryTree t -> value;
                        case BinaryTree t -> value;
                        case TypeCastTree t -> value;
                        case AssignmentTree t -> value;
                        case CompoundAssignmentTree t -> value;
                        default -> null;
                    };
                }
            };
        } finally {
            depth--;
        }
    }

    private void forgetLocals() {
        if (locals != null) locals.clear();
    }

    @Override
    public NumericValue visitIf(IfTree node, Void unused) {
        scan(node.getCondition(), null);
        forgetLocals();
        scan(node.getThenStatement(), null);
        forgetLocals();
        scan(node.getElseStatement(), null);
        forgetLocals();
        return null;
    }

    @Override
    public NumericValue visitLiteral(LiteralTree node, Void unused) {
        return constant(trees.getTypeMirror(getCurrentPath()), node.getValue());
    }

    @Override
    public NumericValue visitIdentifier(IdentifierTree node, Void unused) {
        if (!(trees.getElement(getCurrentPath()) instanceof VariableElement variable)) return null;
        NumericValue known = locals == null ? null : locals.get(variable);
        return known != null ? known : constant(variable.asType(), variable.getConstantValue());
    }

    @Override
    public NumericValue visitMemberSelect(MemberSelectTree node, Void unused) {
        scan(node.getExpression(), null);
        return trees.getElement(getCurrentPath()) instanceof VariableElement field
                ? constant(field.asType(), field.getConstantValue()) : null;
    }

    @Override
    public NumericValue visitVariable(VariableTree node, Void unused) {
        NumericValue initial = scan(node.getInitializer(), null);
        return store(trees.getElement(getCurrentPath()), initial);
    }

    private NumericValue store(Element element, NumericValue value) {
        if (!(element instanceof VariableElement variable)) return null;
        NumericValue converted = assigned(variable.asType(), value);
        if (locals != null && variable.getKind() == ElementKind.LOCAL_VARIABLE) {
            if (converted == null) locals.remove(variable);
            else locals.put(variable, converted);
        }
        return converted;
    }

    private Element target(ExpressionTree expression) {
        while (expression instanceof ParenthesizedTree parens) expression = parens.getExpression();
        return trees.getElement(new TreePath(getCurrentPath(), expression));
    }

    @Override
    public NumericValue visitAssignment(AssignmentTree node, Void unused) {
        scan(node.getVariable(), null);
        return store(target(node.getVariable()), scan(node.getExpression(), null));
    }

    @Override
    public NumericValue visitCompoundAssignment(CompoundAssignmentTree node, Void unused) {
        NumericValue before = scan(node.getVariable(), null);
        NumericValue right = scan(node.getExpression(), null);
        return store(target(node.getVariable()), binary(node.getKind(), before, right));
    }

    @Override
    public NumericValue visitUnary(UnaryTree node, Void unused) {
        NumericValue before = scan(node.getExpression(), null);
        return switch (node.getKind()) {
            case PREFIX_INCREMENT, POSTFIX_INCREMENT, PREFIX_DECREMENT, POSTFIX_DECREMENT -> {
                boolean increment = node.getKind() == Tree.Kind.PREFIX_INCREMENT
                        || node.getKind() == Tree.Kind.POSTFIX_INCREMENT;
                var next = binary(increment ? Tree.Kind.PLUS : Tree.Kind.MINUS, before, ONE);
                var after = store(target(node.getExpression()), next);
                yield node.getKind() == Tree.Kind.POSTFIX_INCREMENT || node.getKind() == Tree.Kind.POSTFIX_DECREMENT
                        ? before : after;
            }
            default -> unary(node.getKind(), before);
        };
    }

    @Override
    public NumericValue visitBinary(BinaryTree node, Void unused) {
        return binary(node.getKind(), scan(node.getLeftOperand(), null), scan(node.getRightOperand(), null));
    }

    @Override
    public NumericValue visitTypeCast(TypeCastTree node, Void unused) {
        NumericValue source = scan(node.getExpression(), null);
        NumericType target = type(trees.getTypeMirror(getCurrentPath()));
        if (source == null || target == null) return null;
        ConversionResult result = JavaNumericSemantics.convert(source, target);
        // Non-finite operands are outside the agreed MR1 policy, including infinity saturated to an integer.
        if ((result.loss() == OUT_OF_RANGE || result.loss() == FRACTIONAL_TRUNCATION)
                && Double.isFinite(source.value().doubleValue())) {
            report(node, result);
        }
        return result.converted();
    }

    private void report(TypeCastTree node, ConversionResult result) {
        var unit = getCurrentPath().getCompilationUnit();
        long offset = trees.getSourcePositions().getStartPosition(unit, node);
        var lines = unit.getLineMap();
        if (offset < 0 || offset >= length || lines == null) {
            incomplete = true;
            return;
        }
        long line = lines.getLineNumber(offset);
        long column = lines.getColumnNumber(offset);
        if (line < 1 || column < 1 || line > Integer.MAX_VALUE || column > Integer.MAX_VALUE) {
            incomplete = true;
            return;
        }

        String from = result.source().type().name().toLowerCase(Locale.ROOT);
        String to = result.converted().type().name().toLowerCase(Locale.ROOT);
        boolean fractional = result.loss() == FRACTIONAL_TRUNCATION;
        String description = "Converting " + display(result.source()) + " from " + from + " to " + to
                + " produces " + result.converted().value()
                + (fractional ? " and discards the fractional part."
                              : " because the original value is outside the " + to + " range.");
        String suggestion = fractional
                ? "Keep the floating-point value or explicitly round it before converting."
                : "Use a wider type or validate the value against the " + to + " range before converting.";
        findings.add(new Defect(UUID.randomUUID(), "Unsafe Type Conversion", DefectType.VARIABLE_DATA,
                Severity.HIGH, fileName, (int) line, (int) column, description, suggestion));
    }

    private static String display(NumericValue source) {
        // Shortest float text can obscure a boundary, e.g. 2.1474836E9 actually represents 2147483648.
        double n = source.value().doubleValue();
        if (source.type().isFloatingPoint() && n == Math.rint(n)) return new BigDecimal(n).toPlainString();
        return source.value().toString();
    }
}
