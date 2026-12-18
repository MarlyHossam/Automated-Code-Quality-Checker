package com.codequality.checker.analyzer.logic;

import static com.codequality.checker.analyzer.EngineAnalysisStatus.FAILED;
import static com.codequality.checker.analyzer.EngineAnalysisStatus.PARTIAL;
import static com.codequality.checker.analyzer.EngineAnalysisStatus.SUCCESS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.codequality.checker.analyzer.EngineAnalysisResult;
import com.codequality.checker.dto.AnalysisRequest;
import com.codequality.checker.dto.QualityScore;
import com.codequality.checker.service.AnalysisService;
import com.github.javaparser.JavaParser;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.expr.BinaryExpr;
import com.github.javaparser.ast.stmt.UnparsableStmt;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class CustomLogicRecoveryTests {
    private static final String FILE = "Main.java";
    private static final String ZERO = "Division by zero";
    private static final String CONSTANT = "Constant condition";
    private static final String ARRAY = "Potential array index out of bounds";
    private static final String DIRECTION = "Incorrect loop direction";
    private static final String INFINITE = "Infinite loop";
    private static final String DEAD = "Dead conditional branch";
    private static final String BROKEN = "void broken(){ int a=1 }";
    private final CustomLogicAnalyzer analyzer = new CustomLogicAnalyzer();

    private EngineAnalysisResult analyze(String source) {
        return analyzer.analyzeWithStatus(FILE, source);
    }

    private static JavaParser parser() {
        return new JavaParser(new ParserConfiguration().setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_21));
    }

    private static List<Tuple> locations(EngineAnalysisResult result) {
        return result.defects().stream().map(d -> tuple(d.name(), d.lineNumber(), d.columnNumber())).toList();
    }

    private void partial(String source, Tuple... expected) {
        var result = analyze(source);
        assertThat(result.status()).isEqualTo(PARTIAL);
        assertThat(result.message()).isNotBlank();
        assertThat(locations(result)).containsExactlyInAnyOrder(expected);
        assertThat(analyzer.analyze(FILE, source)).usingRecursiveFieldByFieldElementComparatorIgnoringFields("id")
                .containsExactlyElementsOf(result.defects());
    }

    private void failed(String source) {
        var result = analyze(source);
        assertThat(result.status()).isEqualTo(FAILED);
        assertThat(result.defects()).isEmpty();
        assertThat(analyzer.analyze(FILE, source)).isEmpty();
    }

    @Test
    void unaffectedMemberUsesAllSixRulesIncludingLocalPropagationAndWhileEntry() {
        String source = """
                class Main {
                    void broken(){ int a=1 }
                    void good(int[] v) {
                        boolean flag=false;
                        if(flag){}
                        int d=0;
                        int x=10/d;
                        int y=flag ? 1 : 2;
                        int i=0;
                        while(i<10){i--;}
                        for(int j=0;j<=v.length;j++){ System.out.println(v[j]); }
                        while(true){}
                    }
                }
                """;
        var fixed = analyze(source.replace("a=1 }", "a=1; }"));
        assertThat(fixed.status()).isEqualTo(SUCCESS);
        Tuple[] expected = {tuple(CONSTANT, 5, 12), tuple(ZERO, 7, 18), tuple(DEAD, 8, 22),
                tuple(DIRECTION, 10, 15), tuple(ARRAY, 11, 21), tuple(INFINITE, 12, 15)};
        assertThat(locations(fixed)).containsExactlyInAnyOrder(expected);
        partial(source, expected);
    }

    // Only the last line changes, so all retained anchors must match the valid control exactly.
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "if(false){} | Constant condition | false",
            "int x=true ? 1 : 42; | Dead conditional branch | 42",
            "while(true){} | Infinite loop | true",
            "for(;;){} | Infinite loop | for",
            "do {} while(true); | Infinite loop | true",
            "for(int i=0;i<10;i--){} | Incorrect loop direction | i<10",
            "for(int i=0;i<=v.length;i++){System.out.println(v[i]);} | Potential array index out of bounds | i<=",
            "int x=100/0; | Division by zero | 0;",
            "long x=9L%(3-3); | Division by zero | (3-3)"
    })
    void intactLocalRuleInDamagedMethod(String statement, String rule, String anchor) {
        String source = "class Main { void m(int[] v){\r\n\t" + statement + "\r\nint a=1\n} }";
        var expected = tuple(rule, 2, statement.indexOf(anchor) + 2);
        var fixed = analyze(source.replace("a=1\n", "a=1;\n"));
        assertThat(fixed.status()).isEqualTo(SUCCESS);
        assertThat(locations(fixed)).containsExactly(expected);
        partial(source, expected);
    }

    @Test
    void forwardRecoveryConsumesTheNextStatementButLeavesALaterCondition() {
        String source = """
                class Main {
                    void m() {
                        int a = 1
                        int x = 10 / 0;
                        if (false) { }
                    }
                }
                """;
        var unit = parser().parse(source).getResult().orElseThrow();
        assertThat(unit.getParsed()).isEqualTo(Node.Parsedness.PARSED);
        assertThat(unit.findAll(BinaryExpr.class)).isEmpty();
        assertThat(unit.findAll(UnparsableStmt.class)).singleElement().satisfies(s ->
                assertThat(s.getEnd().orElseThrow().line).isEqualTo(4));
        assertThat(locations(analyze(source.replace("a = 1\n", "a = 1;\n"))))
                .containsExactlyInAnyOrder(tuple(ZERO, 4, 22), tuple(CONSTANT, 5, 13));
        partial(source, tuple(CONSTANT, 5, 13));
    }

    @Test
    void literalExpressionBetweenTwoDamagedStatements() {
        partial("class Main { void m(){\nint x=;\nint z=10/0;\nint y=;\n} }", tuple(ZERO, 3, 10));
    }

    @Test
    void partialZeroHasAnIntactCheckedRegionAndAOneTokenPositiveControl() {
        String safe = "class Main { int good(){return 8/2;}\n" + BROKEN + " }";
        var service = new AnalysisService(List.of(analyzer));
        try {
            var clean = service.analyze(new AnalysisRequest(FILE, safe));
            var positive = service.analyze(new AnalysisRequest(FILE, safe.replace("8/2", "8/0")));
            assertThat(clean.defects()).isEmpty();
            assertThat(locations(analyze(safe.replace("8/2", "8/0")))).containsExactly(tuple(ZERO, 1, 34));
            assertThat(positive.qualityScore()).isEqualTo(new QualityScore(90, null, 10, true));
            assertThat(clean.qualityScore()).isEqualTo(new QualityScore(100, null, 0, true));
            partial(safe);
        } finally {
            service.destroy();
        }
    }

    @Test
    void noProblemRangeOnLexicalFailureCannotAuthorizeEarlierFindings() {
        String source = "class Main { int good(){return 9/0;} String value=\"unterminated;\n}";
        var parsed = parser().parse(source);
        assertThat(parsed.getProblems()).anyMatch(p -> p.getLocation().flatMap(t -> t.toRange()).isEmpty());
        failed(source);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "class Main { void m( { int x = 10 / 0 if (false { for (int i = 0; i <= ; i++ }",
            "class Main { void m(){ int x=10/0; }",
            "class Main { void broken(){ int x=1;\nint good(){return 10/0;} }",
            "class Main { void m(){ int x=1 } }",
            "class Main { void m(){ int x=1\nint z=10/0; } }",
            "class Main { void m(){ int a=1\nint x=10/0;\nint b=2\nint y=7%0;\nint c=3 } }"
    })
    void noTrustworthyRegion(String source) {
        failed(source);
    }

    // The marker identifies the exact missing token. An independent positive finding prevents
    // blanket failure or an empty traversal from passing these negative controls.
    @ParameterizedTest
    @ValueSource(strings = {
            "void m(int n){while(true){if(n>3) break#\nn++;}}",                         // S07d
            "int m(int n){for(;;){if(n>3) return n#\nn++;}}",                         // S07e
            "void m(){for(int i=10;i>0;i++){i-=2#\nSystem.out.println(i);}}",         // S07g
            "void m(boolean flag){int d=0; if(flag){d=5#} int r=10/d;}",              // S17
            "void m(boolean flag){boolean ready=false; if(flag){ready=true#} if(ready){System.out.println(\"go\");}}", // S18
            "void m(int[] v){for(int i=0;i<=v.length;i++){if(i==v.length){break#} System.out.println(v[i]);}}", // S19
            "void m(){int i=0; while(i<10){if(i%2==0){i+=3#} i--;}}",                // S20
            "void m(){boolean running=true; while(running){System.out.println(\"tick\");"
                    + "if(Math.random()>0.5){running=false#}}}",                      // S25
            "void m(int[] v){for(int i=0;i<=v.length;i++){if(i==v.length)continue#\nSystem.out.println(v[i]);}}",
            "void m(){int d=0; d=5#\nint t=4; int y=1/d;}",
            "void m(boolean f){boolean b=false; if(f){b=true#} int v=b?1:2;}",
            "void m(){Runnable r=()->{while(true){break#\nSystem.out.println(1);}};}",
            "void m(){Object o=new Object(){void inner(){while(true){if(System.nanoTime()>0){return#}}}};}",
            "void m(){class Local {void inner(boolean b){int d=0;if(b){d=5#}int x=1/d;}}}",
            "void m(){outer: while(true){while(true){break outer#\nSystem.out.println(1);}}}"
    })
    void lostControlFlowOrWriteMustNotCreateFindings(String member) {
        String marked = "class Main {\nint good(){return 10/0;}\n" + member + "\n}";
        var expected = tuple(ZERO, 2, 22);
        var fixed = analyze(marked.replace("#", ";"));
        assertThat(fixed.status()).isEqualTo(SUCCESS);
        assertThat(locations(fixed)).containsExactly(expected);
        String broken = marked.replace("#", "");
        var parse = parser().parse(broken);
        assertThat(parse.isSuccessful()).isFalse();
        assertThat(parse.getResult().orElseThrow().getParsed()).isEqualTo(Node.Parsedness.PARSED);
        partial(broken, expected);
    }

    @Test
    void missingSemicolonInArrayAccessDoesNotAuthorizeAHeaderOnlyFinding() {
        String source = "class Main {\nint good(){return 10/0;}\n"
                + "void m(int[] v){for(int i=0;i<=v.length;i++){System.out.println(v[i])}}\n}";
        var fixed = analyze(source.replace("v[i])", "v[i]);"));
        assertThat(fixed.status()).isEqualTo(SUCCESS);
        assertThat(locations(fixed)).containsExactlyInAnyOrder(tuple(ZERO, 2, 22), tuple(ARRAY, 3, 29));
        partial(source, tuple(ZERO, 2, 22));
    }

    @Test
    void nestedConditionsAndTernaryRetainTheirOwnAnchors() {
        String source = """
                class Main {
                    void m(int n) {
                        if (n > 0) {
                            if (false) {
                                int a = 1
                            }
                            if (true && false) { System.out.println("x"); }
                        }
                        int y = n > 0 ? 1 : 2;
                        int z = false ? 1 : 2;
                    }
                }
                """;
        var fixed = analyze(source.replace("a = 1\n", "a = 1;\n"));
        Tuple[] expected = {tuple(CONSTANT, 4, 17), tuple(CONSTANT, 7, 17), tuple(DEAD, 10, 25)};
        assertThat(locations(fixed)).containsExactlyInAnyOrder(expected);
        partial(source, expected);
    }

    @Test
    void problemSpanCanStartAfterTheLostAssignmentTarget() {
        String source = "class Main {\nint good(){return 10/0;}\nvoid m(){int x=0;\nx=2\nint t=4;\nint y=1/x;}\n}";
        var parsed = parser().parse(source);
        var range = parsed.getProblems().getFirst().getLocation().orElseThrow().toRange().orElseThrow();
        assertThat(range.begin.line).isEqualTo(4);
        assertThat(range.begin.column).isGreaterThan(1);
        assertThat(range.end.line).isEqualTo(5);
        assertThat(parsed.getResult().orElseThrow().findAll(BinaryExpr.class))
                .anyMatch(b -> b.toString().equals("1 / x") && b.getParsed() == Node.Parsedness.PARSED);
        partial(source, tuple(ZERO, 2, 22));
    }

    @Test
    void validGuardsWritesAndFloatingPointAreNotDefects() {
        var result = analyze("""
                class Main {
                    void m(int[] v, int n) {
                        int d = 0;
                        d = 5;
                        int r = 10 / d;
                        for (int i = 0; i <= v.length; i++) {
                            if (i == v.length) continue;
                            System.out.println(v[i]);
                        }
                        while (true) { if (n > 3) break; n++; }
                        double f = 10.0 / 0;
                        if (n > 0) { }
                    }
                }
                """);
        assertThat(result.status()).isEqualTo(SUCCESS);
        assertThat(result.defects()).isEmpty();
    }

    @Test
    void multipleMethodsExcludeSwallowedDivisionAndUnreliableLoopBody() {
        // S13. The missing delimiter in d makes its body unsafe even though its condition survived.
        String source = """
                class Main {
                    void a() {
                        int x = 10 / 0;
                    }
                    void b() {
                        int y = 1
                        int z = 5 / 0;
                    }
                    void c(int[] v) {
                        for (int i = 0; i <= v.length; i++) { System.out.println(v[i]); }
                    }
                    void d() {
                        while (true) {
                            System.out.println("x")
                        }
                    }
                }
                """;
        var corrected = source.replace("y = 1\n", "y = 1;\n").replace("println(\"x\")", "println(\"x\");");
        assertThat(locations(analyze(corrected))).containsExactlyInAnyOrder(
                tuple(ZERO, 3, 22), tuple(ZERO, 7, 21), tuple(ARRAY, 10, 25), tuple(INFINITE, 13, 16));
        partial(source, tuple(ZERO, 3, 22), tuple(ARRAY, 10, 25));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "for(int i=0 i<=v.length;i++){System.out.println(v[i]);}",
            "for(int i=0;i<=v.length;i++ {System.out.println(v[i]);}",
            "if(false {System.out.println(1);}",
            "int d=;\nint y=1/d;",
            "int d=0;\nint n=1\nint y=1/d;",
            "if(flag){int n=1\n} if(flag && !flag){}",
            "int i=0; while(i<10){i--;} int bad=1",
            "int limit=9; for(int i=0;i<limit;i--){} int bad=1",
            "boolean running=true; while(running){} int bad=1",
            "int d=0; int x=10/d; int bad=1",
            "boolean b=false; int x=b?1:2; int bad=1"
    })
    void damagedMemberDoesNotAuthorizeContextDependentRules(String body) {
        String source = "class Main {\nint good(){return 10/0;}\nvoid m(int[] v,boolean flag){" + body + "\n} }";
        partial(source, tuple(ZERO, 2, 22));
    }

    @Test
    void repeatedAndConcurrentCallsReevaluateCurrentSource() throws Exception {
        String prefix = "class Main {\nint good(){return 10/";
        String bad = prefix + "0;}\n" + BROKEN + " }";
        String safe = prefix + "2;}\n" + BROKEN + " }";
        String invalid = "class Main {";
        String valid = "class Main { void m(){if(false){} } }";
        var inputs = List.of(bad, safe, invalid, valid);
        var statuses = List.of(PARTIAL, PARTIAL, FAILED, SUCCESS);
        var expected = List.of(List.of(tuple(ZERO, 2, 22)), List.<Tuple>of(), List.<Tuple>of(),
                List.of(tuple(CONSTANT, 1, valid.indexOf("false") + 1)));
        try (var pool = Executors.newFixedThreadPool(4)) {
            var jobs = inputs.stream().<Callable<EngineAnalysisResult>>map(s -> () -> analyze(s)).toList();
            for (int round = 0; round < 3; round++) {
                var results = pool.invokeAll(jobs);
                for (int i = 0; i < results.size(); i++) {
                    var result = results.get(i).get();
                    assertThat(result.status()).isEqualTo(statuses.get(i));
                    assertThat(locations(result)).isEqualTo(expected.get(i));
                }
            }
        }
    }
}
