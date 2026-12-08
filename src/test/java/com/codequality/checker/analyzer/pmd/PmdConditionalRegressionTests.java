package com.codequality.checker.analyzer.pmd;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DefectType;
import com.codequality.checker.model.Severity;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PmdConditionalRegressionTests {
    private static final String FILE = "Branches.JAVA";
    private static final String EMPTY = "Empty conditional branch";
    private static final String NESTING = "Excessive nested conditional statements";
    private final PmdCpdAnalyzer analyzer = new PmdCpdAnalyzer();

    @Test
    void reportsSemicolonOnlyIfAndElseBlocksWithTheExistingLocations() {
        String source = """
                class Branches {
                    void check(boolean flag) {
                        if (flag) { ; } else { ;; }
                    }
                }
                """;
        assertThat(findings(source, EMPTY)).allSatisfy(defect -> {
            assertThat(defect.category()).isEqualTo(DefectType.LOGIC);
            assertThat(defect.severity()).isEqualTo(Severity.MEDIUM);
            assertThat(defect.fileName()).isEqualTo(FILE);
            assertThat(defect.engine()).isNull();
            assertThat(defect.id()).isNotNull();
            assertThat(defect.suggestedSolution()).isNotBlank();
        }).extracting(Defect::description, Defect::lineNumber, Defect::columnNumber).containsExactly(
                tuple("Empty if statement", 3, 9), tuple("Empty else statement", 3, 30));
    }

    @Test
    void reportsMultilineAndCommentedBranchesInsideChainsAndNestedConditionals() {
        String source = """
                class Branches {
                    void check(boolean first, boolean next) {
                        if (first) {
                            if (next) { ; }
                        } else if (next) {
                            ; // first empty statement
                            /* no work */ ;
                        } else {
                            ;
                        }
                    }
                }
                """;
        assertThat(findings(source, EMPTY)).extracting(Defect::description, Defect::lineNumber, Defect::columnNumber)
                .containsExactly(tuple("Empty if statement", 4, 13), tuple("Empty if statement", 5, 16),
                        tuple("Empty else statement", 8, 16));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "if (flag) { ; flag = false; }",
            "if (flag) { System.out.println(flag); ; }",
            "if (flag) { int value = 1; ; }",
            "if (flag) { ; return; }",
            "if (flag) { ; throw new IllegalStateException(); }",
            "while (flag) { if (flag) { ; break; } }",
            "while (flag) { if (flag) { ; continue; } break; }",
            "if (flag) { while (flag) { ; } }",
            "if (flag) { try { System.out.println(flag); } catch (RuntimeException error) {} }",
            "if (flag) { switch (1) {} }",
            "if (flag) { {} ; }"
    })
    void excludesBranchesWithAnyOtherDirectStatement(String body) {
        String source = "class Branches { void check(boolean flag) { " + body + " } }";
        assertThat(findings(source, EMPTY)).isEmpty();
    }

    @Test
    void doesNotTransferDepthIntoANestedLambdaOrClass() {
        String source = """
                class Branches {
                    void check(boolean a, boolean b, boolean c) {
                        if (a) {
                            if (b) {
                                Runnable action = () -> { if (c) { System.out.println(c); } };
                                class Local { void run() { if (c) { System.out.println(c); } } }
                                Runnable other = new Runnable() {
                                    public void run() { if (c) { System.out.println(c); } }
                                };
                                action.run();
                                new Local().run();
                                other.run();
                            }
                        }
                    }
                }
                """;
        assertThat(findings(source, NESTING)).isEmpty();
    }

    @Test
    void findsAnIndependentThresholdCrossingBelowAnAlreadyReportedConditional() {
        String source = """
                class Branches {
                    void check(boolean a, boolean b, boolean c) {
                        if (a) {
                            if (b) {
                                if (c) {
                                    Runnable action = () -> {
                                        if (a)
                                            if (b)
                                                if (c) { System.out.println(c); }
                                    };
                                    action.run();
                                }
                            }
                        }
                    }
                }
                """;
        assertThat(findings(source, NESTING)).extracting(Defect::lineNumber, Defect::columnNumber)
                .containsExactly(tuple(5, 17), tuple(9, 33));
    }

    @Test
    void countsThroughBlocksLoopsSwitchAndTryWithoutAddingLevelsForThem() {
        String source = """
                class Branches {
                    void check(boolean a, boolean b, boolean c, int value) {
                        if (a) {
                            while (b) {
                                switch (value) {
                                    case 1 -> {
                                        try {
                                            if (b) { { if (c) { System.out.println(value); } } }
                                        } catch (RuntimeException error) {
                                            if (b) { if (c) { throw error; } }
                                        }
                                    }
                                }
                                break;
                            }
                        }
                        if (a) { if (b) { System.out.println(c); } }
                    }
                }
                """;
        assertThat(findings(source, NESTING)).extracting(Defect::lineNumber, Defect::columnNumber)
                .containsExactly(tuple(8, 40), tuple(10, 38));
    }

    private List<Defect> findings(String source, String name) {
        return analyzer.analyzePmd(FILE, source).stream().filter(defect -> defect.name().equals(name)).toList();
    }
}
