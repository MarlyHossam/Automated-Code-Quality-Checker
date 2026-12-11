package com.codequality.checker.analyzer.logic;

import static org.assertj.core.api.Assertions.assertThat;

import com.codequality.checker.analyzer.EngineAnalysisStatus;
import com.codequality.checker.model.Defect;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CustomLogicRuleTests {
    private final CustomLogicAnalyzer analyzer = new CustomLogicAnalyzer();

    @ParameterizedTest
    @ValueSource(strings = {
            "while (true) {}",
            "boolean running = true; for (; running;) {}",
            "for (;;) { while (flag) { break; } }",
            "do { Runnable task = () -> { return; }; } while (1 < 2);",
            "int value = 1; while (value > 0) { System.out.println(value); }"
    })
    void detectsNonterminatingLoops(String body) {
        assertFindings(body, "Infinite loop");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "while (true) { if (flag) break; }",
            "outer: while (true) { while (flag) { break outer; } }",
            "outer: while (flag) { while (true) { continue outer; } }",
            "for (;;) { if (flag) return; }",
            "do { if (flag) throw new IllegalStateException(); } while (true);",
            "boolean running = true; while (running) { running = flag; }"
    })
    void acceptsLoopsWithPossibleExits(String body) {
        assertFindings(body);
    }

    @Test
    void detectsIntegerZeroFromLocalsAndExpressions() {
        assertFindings("int divisor = 2 - 2; int result = input / divisor; long rest = 5L % (3 * 0);",
                "Division by zero", "Division by zero");
        assertFindings("int zero = 2147483647 + 1 + -2147483648; long result = 10L / zero;",
                "Division by zero");
        assertFindings("var zero = 1 >> 1; int result = input / zero;", "Division by zero");
        assertFindings("int result = 10 / (input - input);", "Division by zero");
    }

    @Test
    void skipsUnknownOrFloatingPointDivisorsAndReassignedLocals() {
        assertFindings("int z = 0; if (flag) z = 1; int a = input / z; double b = 5.0 / (2 - 2);");
        assertFindings("double z = 0; double result = input / z;");
        assertFindings("int z = 0; int a = (z = 1) / z;");
    }

    @Test
    void detectsConstantAndContradictoryConditions() {
        assertFindings("if (1 + 2 == 3) {} if (input > 5 && 3 >= input) {}",
                "Constant condition", "Constant condition");
        assertFindings("if (input > 5 && input < 9) {}");
        assertFindings("if (input == 5 && input != 5) {} if (flag && !flag) {}",
                "Constant condition", "Constant condition");
    }

    @Test
    void locatesDeadTernaryArm() {
        String body = "int result = (2 < 3) ? input : 177;";
        String source = source(body);
        var result = analyzer.analyzeWithStatus("Main.java", source);
        assertThat(result.defects()).singleElement().satisfies(finding -> {
            assertThat(finding.name()).isEqualTo("Dead conditional branch");
            assertThat(finding.columnNumber()).isEqualTo(source.indexOf("177") + 1);
        });
    }

    @Test
    void detectsAnUpdateThatMovesAwayFromTheBound() {
        assertFindings("for (int i = 0; i < 10; i--) {}", "Incorrect loop direction");
        assertFindings("for (int i = 9; 0 <= i; ++i) {}", "Incorrect loop direction");
        assertFindings("int i = 0; while (i < 10) { System.out.println(i); i--; }", "Incorrect loop direction");
        assertFindings("int i = 0; while (i < 10) { i++; }");
        assertFindings("for (int i = 0; i < 10; i++) {} for (int j = 10; j > 0; j--) {}");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "if (i >= 0 && i < values.length) { System.out.println(values[i]); }",
            "if (i >= values.length || i < 0) { continue; } System.out.println(values[i]);",
            "if (i == values.length) continue; System.out.println(values[i]);",
            "if (i >= values.length) {} else { System.out.println(values[i]); }",
            "if (i <= values.length - 1) { System.out.println(values[i]); }",
            "boolean found = i < values.length && values[i] == input;",
            "int value = i < values.length ? values[i] : 0;"
    })
    void acceptsArrayAccessProtectedByABoundsCheck(String guard) {
        assertFindings(arrayLoop(guard));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "if (i <= values.length) { System.out.println(values[i]); }",
            "if (i < values.length || flag) { System.out.println(values[i]); }",
            "if (i < values.length) { i++; System.out.println(values[i]); }",
            "if (i < values.length) { System.out.println(values[i]); } System.out.println(values[i]);"
    })
    void keepsReportingAnAccessThatIsNotProtected(String guard) {
        assertFindings(arrayLoop(guard), "Potential array index out of bounds");
    }

    private static String arrayLoop(String body) {
        return "for (int i = 0; i <= values.length; i++) { " + body + " }";
    }

    private void assertFindings(String body, String... expected) {
        var result = analyzer.analyzeWithStatus("Main.java", source(body));
        assertThat(result.status()).isEqualTo(EngineAnalysisStatus.SUCCESS);
        assertThat(result.defects()).extracting(Defect::name).containsExactlyInAnyOrder(expected);
    }

    private static String source(String body) {
        return "class Main { void check(boolean flag, int input, int[] values) { " + body + " } }";
    }
}
