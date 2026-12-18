package com.codequality.checker.analyzer.logic;

import static org.assertj.core.api.Assertions.assertThat;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.Problem;
import com.github.javaparser.Range;
import com.github.javaparser.TokenRange;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.expr.BinaryExpr;
import com.github.javaparser.ast.stmt.BlockStmt;
import com.github.javaparser.ast.stmt.IfStmt;
import com.codequality.checker.analyzer.EngineAnalysisStatus;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RecoveryScopeTests {
    private static final String SOURCE = "class Main { int good(){return 8/0;} void broken(){int a=1} }";
    private final ParseResult<CompilationUnit> parsed = new JavaParser().parse(SOURCE);
    private final CompilationUnit unit = parsed.getResult().orElseThrow();
    private final BinaryExpr division = unit.findFirst(BinaryExpr.class).orElseThrow();

    private RecoveryScope scope() {
        return new RecoveryScope(unit, parsed.getProblems(), SOURCE);
    }

    @Test
    void missingNodeRange() {
        division.getRight().setRange(null);
        assertThat(scope().allows(division, true)).isFalse();
    }

    @Test
    void missingAncestorRange() {
        division.findAncestor(BlockStmt.class).orElseThrow().setRange(null);
        assertThat(scope().allows(division, true)).isFalse();
    }

    @Test
    void inconsistentAnchorAndTokenRange() {
        division.getRight().setRange(division.getLeft().getRange().orElseThrow());
        assertThat(scope().allows(division, true)).isFalse();
    }

    @Test
    void missingProblemLocationDisablesEvenAnIntactMethod() {
        var problem = new Problem("missing", null, null);
        var scope = new RecoveryScope(unit, List.of(parsed.getProblem(0), problem), SOURCE);
        assertThat(scope.allows(division, true)).isFalse();
        assertThat(scope.examined()).isFalse();
    }

    @Test
    void invalidProblemLocation() {
        var token = parsed.getProblem(0).getLocation().orElseThrow().getBegin();
        token.setRange(Range.range(2, 1, 2, 2));
        assertThat(scope().allows(division, true)).isFalse();
    }

    @Test
    void problemAtWrongTokenPositionFailsClosed() {
        var token = parsed.getProblem(0).getLocation().orElseThrow().getBegin();
        token.setRange(Range.range(1, 1, 1, 1));
        assertThat(scope().allows(division, true)).isFalse();
    }

    @Test
    void damagedSignatureDoesNotAuthorizeLocalChecks() {
        var method = unit.getClassByName("Main").orElseThrow().getMethodsByName("good").getFirst();
        var problem = new Problem("signature", method.getName().getTokenRange().orElseThrow(), null);
        assertThat(new RecoveryScope(unit, List.of(problem), SOURCE).allows(division, true)).isFalse();
    }

    @Test
    void reversedProblemTokensFailClosed() {
        var span = division.getTokenRange().orElseThrow();
        var problem = new Problem("reversed", new TokenRange(span.getEnd(), span.getBegin()), null);
        assertThat(new RecoveryScope(unit, List.of(problem), SOURCE).allows(division, true)).isFalse();
    }

    @Test
    void foreignProblemAtPlausibleCoordinatesFailsClosed() {
        var other = new JavaParser().parse(SOURCE);
        assertThat(new RecoveryScope(unit, other.getProblems(), SOURCE).allows(division, true)).isFalse();
    }

    @Test
    void inconsistentParentBoundsAreRejected() {
        division.findAncestor(BlockStmt.class).orElseThrow().setTokenRange(division.getLeft().getTokenRange().orElseThrow());
        assertThat(scope().allows(division, true)).isFalse();
    }

    @Test
    void problemOverlappingOnlyTheDivisorRejectsTheExpression() {
        var problem = new Problem("overlap", division.getRight().getTokenRange().orElseThrow(), null);
        assertThat(new RecoveryScope(unit, List.of(problem), SOURCE).allows(division, true)).isFalse();
    }

    @Test
    void damagedBlockInvalidatesAnApparentlyIntactChild() {
        division.findAncestor(BlockStmt.class).orElseThrow().setParsed(Node.Parsedness.UNPARSABLE);
        assertThat(division.getParsed()).isEqualTo(Node.Parsedness.PARSED);
        assertThat(scope().allows(division, true)).isFalse();
    }

    @Test
    void detachedCandidateCannotBorrowEvidenceFromAnotherRequest() {
        assertThat(scope().allows(division.clone(), true)).isFalse();
    }

    @Test
    void problemInIfHeaderIsDifferentFromDamageInTheBody() {
        String source = "class Main { void m(){ if(false) { int n=1 } } }";
        var result = new JavaParser().parse(source);
        var root = result.getResult().orElseThrow();
        var branch = root.findFirst(IfStmt.class).orElseThrow();
        var condition = branch.getCondition();
        assertThat(new RecoveryScope(root, result.getProblems(), source).allows(condition, true)).isTrue();
        var keyword = branch.getTokenRange().orElseThrow().getBegin();
        var header = new Problem("header", new TokenRange(keyword, keyword), null);
        assertThat(new RecoveryScope(root, List.of(header), source).allows(condition, true)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Main(){int x=8/0;}", "{int x=8/0;}", "static {int x=8/0;}",
            "void m(){Runnable r=()->{int x=8/0;};}", "class Local { int k(){return 8/0;} }",
            "Object o=new Object(){int k(){return 8/0;}};"})
    void independentExecutionContexts(String member) {
        var result = new CustomLogicAnalyzer().analyzeWithStatus("Main.java",
                "class Main { " + member + " void broken(){int n=1} }");
        assertThat(result.status()).isEqualTo(EngineAnalysisStatus.PARTIAL);
        assertThat(result.message()).isEqualTo("Part of the source could not be parsed, "
                + "so logic checks ran only on the sections that were parsed reliably.");
        assertThat(result.defects()).singleElement().satisfies(d -> assertThat(d.name()).isEqualTo("Division by zero"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Runnable r=()->{int x=8/0;};", "class Local {int k(){return 8/0;}}",
            "Object o=new Object(){int k(){return 8/0;}};"})
    void nestedExecutionCannotEscapeDamagedOuterMethod(String nested) {
        String source = "class Main { void outer(){" + nested + " int n=1} }";
        var result = new JavaParser().parse(source);
        var root = result.getResult().orElseThrow();
        var candidate = root.findFirst(BinaryExpr.class).orElseThrow();
        assertThat(new RecoveryScope(root, result.getProblems(), source).allows(candidate, true)).isFalse();
    }
}
