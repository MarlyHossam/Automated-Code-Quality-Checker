package com.codequality.checker.analyzer.logic;

import com.github.javaparser.JavaToken;
import com.github.javaparser.Position;
import com.github.javaparser.Problem;
import com.github.javaparser.TokenRange;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.BodyDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.LambdaExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.ObjectCreationExpr;
import com.github.javaparser.ast.expr.VariableDeclarationExpr;
import com.github.javaparser.ast.stmt.BlockStmt;
import com.github.javaparser.ast.stmt.ForStmt;
import com.github.javaparser.ast.stmt.IfStmt;
import java.util.BitSet;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/** Admission evidence for one unsuccessful parse. Nodes with equal text can have different damage. */
final class RecoveryScope {
    private final CompilationUnit unit;
    private final Set<Node> invalid = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<Node> damaged = Collections.newSetFromMap(new IdentityHashMap<>());
    private boolean examined;

    RecoveryScope(CompilationUnit unit, List<Problem> problems, String source) {
        this.unit = unit;
        var lines = source.lines().toList();
        var tokens = new IdentityHashMap<JavaToken, Integer>();
        unit.getTokenRange().ifPresent(range -> range.forEach(token -> tokens.put(token, tokens.size())));
        // Index the original token stream once. Even an in-bounds location from another
        // compilation unit, or a backwards interval, cannot establish a damage boundary.
        var affected = new BitSet(tokens.size());
        for (Problem problem : problems) {
            var span = problem.getLocation().orElse(null);
            if (!valid(span, tokens, lines)) {
                invalid.add(unit);
                return;
            }
            affected.set(tokens.get(span.getBegin()), tokens.get(span.getEnd()) + 1);
        }
        if (affected.isEmpty()) {
            invalid.add(unit);
            return;
        }

        // Propagate damage upwards, never across siblings. A PARSED method can contain an
        // UnparsableStmt, and a diagnostic may cover only the last token of a lost write.
        unit.walk(Node.TreeTraversal.POSTORDER, node -> {
            var span = node.getTokenRange().orElse(null);
            if (node.getParsed() != Node.Parsedness.PARSED || !valid(span, tokens, lines)
                    || !node.getRange().equals(span.toRange())) {
                invalid.add(node);
                damaged.add(node);
                return;
            }
            int firstProblem = affected.nextSetBit(tokens.get(span.getBegin()));
            boolean overlaps = firstProblem >= 0 && firstProblem <= tokens.get(span.getEnd());
            if (overlaps || node.getChildNodes().stream().anyMatch(damaged::contains)) damaged.add(node);

            // Damage in a signature or on a block delimiter makes the enclosed context uncertain.
            if (overlaps && node instanceof BlockStmt
                    && (affected.get(tokens.get(span.getBegin())) || affected.get(tokens.get(span.getEnd())))) {
                invalid.add(node);
            }
            if (overlaps && node instanceof BodyDeclaration<?> && !(node instanceof TypeDeclaration<?>)) {
                var body = node.getChildNodes().stream().filter(BlockStmt.class::isInstance).findFirst();
                if (body.isEmpty() || invalid.contains(body.get())
                        || firstProblem < tokens.get(body.get().getTokenRange().orElseThrow().getBegin())) {
                    invalid.add(node);
                }
            }

            // A clean condition is insufficient if the parser also lost part of the header.
            if (overlaps && node instanceof IfStmt branch) {
                var body = branch.getThenStmt().getTokenRange().orElse(null);
                if (body == null || invalid.contains(branch.getThenStmt())
                        || firstProblem <= tokens.get(body.getBegin())) invalid.add(branch);
            }
        });
    }

    private static boolean valid(TokenRange span, IdentityHashMap<JavaToken, Integer> tokens, List<String> lines) {
        if (span == null || tokens.getOrDefault(span.getBegin(), Integer.MAX_VALUE)
                > tokens.getOrDefault(span.getEnd(), -1)) return false;
        var range = span.toRange().orElse(null);
        return range != null && !range.end.isBefore(range.begin)
                && valid(range.begin, lines) && valid(range.end, lines)
                && matchesSource(span.getBegin(), lines) && matchesSource(span.getEnd(), lines);
    }

    private static boolean valid(Position position, List<String> lines) {
        return position.line > 0 && position.line <= lines.size()
                && position.column > 0 && position.column <= lines.get(position.line - 1).length() + 1;
    }

    private static boolean matchesSource(JavaToken token, List<String> lines) {
        var range = token.getRange().orElseThrow();
        String text = token.getText();
        if (text.isEmpty() || range.begin.line != range.end.line || text.isBlank()) return true;
        return valid(range.begin, lines) && range.end.column == range.begin.column + text.length() - 1
                && lines.get(range.begin.line - 1).startsWith(text, range.begin.column - 1);
    }

    boolean examined() {
        return examined;
    }

    static boolean nameFree(Expression expression) {
        return expression == null || expression.findFirst(NameExpr.class).isEmpty();
    }

    static boolean selfContained(ForStmt loop) {
        if (loop.getInitialization().size() != 1 || loop.getUpdate().size() != 1
                || !(loop.getInitialization().get(0) instanceof VariableDeclarationExpr declaration)
                || declaration.getVariables().size() != 1) return false;
        var counter = declaration.getVariable(0);
        return counter.getInitializer().filter(RecoveryScope::nameFree).isPresent()
                && loop.getCompare().isPresent()
                && loop.getCompare().orElseThrow().findAll(NameExpr.class).stream()
                        .allMatch(n -> n.getNameAsString().equals(counter.getNameAsString()))
                && LogicExpressions.step(loop.getUpdate().get(0), counter.getNameAsString()) != 0;
    }

    /** A clean member gets all checks. Inside a damaged member only independent checks qualify. */
    boolean allows(Node candidate, boolean independent) {
        if (invalid.contains(unit) || damaged.contains(candidate) || candidate.getRange().isEmpty()) return false;
        Node member = null;
        boolean nested = false;
        for (Node child = candidate; child != unit;) {
            Node parent = child.getParentNode().orElse(null);
            if (parent == null || invalid.contains(parent)) return false;
            if (!parent.getRange().orElseThrow().contains(child.getRange().orElseThrow())) return false;
            if (parent instanceof BodyDeclaration<?> && !(parent instanceof TypeDeclaration<?>)) {
                if (member != null && damaged.contains(parent)) return false;
                member = parent;
            } else if (parent instanceof LambdaExpr || parent instanceof ObjectCreationExpr) {
                if (damaged.contains(parent)) return false;
                nested = true;
            } else if (parent instanceof IfStmt branch) {
                // In particular, damage in a then-block need not affect the if condition.
                if (damaged.contains(branch.getCondition())) return false;
            } else if (parent != unit && !(parent instanceof BlockStmt)
                    && !(parent instanceof TypeDeclaration<?>) && damaged.contains(parent)) {
                return false;
            }
            child = parent;
        }
        if (member == null || (damaged.contains(member) && (nested || !independent))) return false;
        examined = true;
        return true;
    }
}
