package com.codequality.checker.analyzer.pmd;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.codequality.checker.analyzer.EngineAnalysisStatus;
import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DefectType;
import com.codequality.checker.model.Severity;
import java.util.List;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.Test;

class PmdQualityRegressionTests {
    private static final String UNUSED_LOCAL = "Unused local variable";
    private static final String UNUSED_FIELD = "Unused private field";
    private final PmdCpdAnalyzer analyzer = new PmdCpdAnalyzer();

    @Test
    void distinguishesUnusedDeclarationsFromReadsAndCapturesAcrossScopes() {
        String source = """
                class Example {
                    int run(boolean flag, int... values) {
                        int kept = 2, spare = 3;
                        int dead;
                        dead = 4;
                        { int local = 5; System.out.println(local); }
                        { int local = 6; }
                        int captured = kept + 1;
                        Runnable action = () -> System.out.println(captured);
                        class Reader { int read() { return captured; } }
                        Runnable other = new Runnable() {
                            public void run() { System.out.println(captured); }
                        };
                        action.run();
                        other.run();
                        return flag ? new Reader().read() : values.length;
                    }
                }
                """;
        assertThat(findings(source, UNUSED_LOCAL))
                .extracting(Defect::description, Defect::lineNumber, Defect::columnNumber)
                .containsExactly(local("spare", 3, 23), local("dead", 4, 13), local("local", 7, 15));
    }

    @Test
    void characterizesLoopResourceCatchAndJava21PatternDeclarations() {
        String source = """
                class Example {
                    record Entry(int value) {}
                    int run(Object candidate, int[] values) {
                        for (int spare = 1, cursor = 0; cursor < values.length; cursor++) {
                            System.out.println(values[cursor]);
                        }
                        for (int entry : values) { System.out.println(values.length); }
                        try (var input = new java.io.ByteArrayInputStream(new byte[0])) {
                            if (candidate instanceof String text) { return 1; }
                            if (candidate instanceof Integer ignoredValue) { return 2; }
                            return switch (candidate) {
                                case Entry(int number) -> 3;
                                default -> 4;
                            };
                        } catch (java.io.IOException error) {
                            return -1;
                        }
                    }
                }
                """;
        var results = findings(source, UNUSED_LOCAL);
        assertThat(results).extracting(Defect::description, Defect::lineNumber)
                .containsExactly(tuple(message("spare"), 4), tuple(message("entry"), 7),
                        tuple(message("input"), 8), tuple(message("text"), 9));
        assertThat(results).filteredOn(defect -> defect.lineNumber() == 8).singleElement()
                .satisfies(defect -> assertThat(defect.suggestedSolution()).contains("automatic resource cleanup"));
    }

    @Test
    void usesCaseSensitiveUnusedPrefixesForLocalsAndResolvesWriteOnlyFields() {
        String source = """
                class Example {
                    private int cached, spare, stale = 3;
                    private static int count;
                    private int readInConstructor = 8;
                    private int readInNested = 12;
                    Example(int cached) {
                        this.cached = cached + readInConstructor;
                        this.spare = cached;
                        count = 5;
                    }
                    class Reader { int read() { return readInNested; } }
                    int getCached() { return this.cached; }
                    void run() {
                        int ignoredValue = 0;
                        int unusedValue = 0;
                        int IgnoredValue = 0;
                        int UnusedValue = 0;
                    }
                }
                """;
        assertThat(findings(source, UNUSED_LOCAL)).extracting(Defect::description, Defect::lineNumber)
                .containsExactly(tuple(message("IgnoredValue"), 16), tuple(message("UnusedValue"), 17));
        assertThat(findings(source, UNUSED_FIELD)).extracting(Defect::description, Defect::lineNumber)
                .containsExactly(tuple("Avoid unused private fields such as 'spare'.", 2),
                        tuple("Avoid unused private fields such as 'stale'.", 2),
                        tuple("Avoid unused private fields such as 'count'.", 3));
    }

    @Test
    void distinguishesConstantAndStaticFieldNamesFromNestedAndAnnotationTypeNames() {
        String source = """
                class Example {
                    static int BadStatic;
                    static final int badConstant = 1;
                    static final int HTTP_LIMIT2 = 3;
                    class badNested {}
                    @interface bad_annotation {}
                    record good_record(int value) {}
                }
                """;
        assertThat(findings(source, "Poor field naming convention", "Poor type naming convention"))
                .extracting(Defect::name, Defect::lineNumber, Defect::columnNumber)
                .containsExactly(tuple("Poor field naming convention", 2, 16), tuple("Poor field naming convention", 3, 22),
                        tuple("Poor type naming convention", 5, 5), tuple("Poor type naming convention", 6, 5),
                        tuple("Poor type naming convention", 7, 5));
    }

    @Test
    void countsOnlyExplicitFormalParametersAndPreservesConstructorExemptions() {
        String source = """
                class Example {
                    protected Example(int a, int b, int c, int d, int e, int f, int g) {}
                    Example(long a, long b, long c, long d, long e, long f, long g) {}
                    private Example(short a, short b, short c, short d, short e, short f, short g) {}
                    private <T extends Number> void run(Example this, java.util.Map<String, T> pairs,
                            @Deprecated int[] data, int a, int b, int c, int d) {}
                    protected <T> void run(Example this, java.util.Map<String, T> pairs,
                            int[] data, int a, int b, int c, int d, int... values) {}
                    record Explicit(int a, int b, int c, int d, int e, int f, int g) {
                        Explicit(int a, int b, int c, int d, int e, int f, int g) {
                            this.a = a; this.b = b; this.c = c; this.d = d;
                            this.e = e; this.f = f; this.g = g;
                        }
                    }
                    record Compact(int a, int b, int c, int d, int e, int f, int g) {
                        Compact {}
                    }
                }
                """;
        assertThat(findings(source, "Excessive method parameters"))
                .extracting(Defect::lineNumber, Defect::description)
                .containsExactly(tuple(2, parameters(7)), tuple(3, parameters(7)),
                        tuple(7, parameters(7)), tuple(10, parameters(7)));
    }

    @Test
    void appliesNcssToDefaultInterfaceMethodsWithStructuredStatements() {
        String statements = "            result++;\n".repeat(46);
        String source = """
                interface Example {
                    /** Calculates a value.
                     * @param input Input number
                     * @return The calculated value
                     */
                    default int calculate(int input) {
                        int result = input;
                        for (int step = 0; step < input; step++) {
                            result += step;
                        }
                        try {
                            result += switch (input) {
                                case 0 -> 3;
                                default -> 4;
                            };
                        } catch (IllegalArgumentException error) {
                            result = 0;
                        }
                        Runnable action = () -> { System.out.println(input); };
                        action.run();
                        record Pair(int x) {}
                        java.util.function.IntSupplier supplier = new java.util.function.IntSupplier() {
                            public int getAsInt() { return input; }
                        };
                %s        return result + supplier.getAsInt() + new Pair(input).x();
                    }
                    /** Clears the state. */
                    void clear();
                }
                """.formatted(statements);
        assertThat(findings(source, "Long method")).singleElement().satisfies(defect ->
                assertThat(defect.description()).isEqualTo("The method 'calculate(int)' has 60 NCSS (threshold 60)."));
    }

    @Test
    void preservesLongUnicodeSubmittedNameAndOneBasedLocationsAcrossSameNameRequests() {
        String file = "\u0394".repeat(250) + ".JAVA";
        var first = analyzer.analyzeWithStatus(file,
                "class Example {\r\n    void execute() { int spare = 3; }\r\n}\r\n");
        assertThat(file).hasSize(255);
        assertThat(first.status()).isEqualTo(EngineAnalysisStatus.SUCCESS);
        assertThat(first.defects()).singleElement().satisfies(defect -> {
            assertThat(defect.fileName()).isEqualTo(file);
            assertThat(defect.lineNumber()).isEqualTo(2);
            assertThat(defect.columnNumber()).isEqualTo(26);
            assertThat(defect.name()).isEqualTo(UNUSED_LOCAL);
            assertThat(defect.category()).isEqualTo(DefectType.VARIABLE_DATA);
            assertThat(defect.severity()).isEqualTo(Severity.LOW);
            assertThat(defect.engine()).isNull();
        });

        String clean = """
                sealed interface Shape permits Disk {
                    /** Returns the area.
                     * @return Area
                     */
                    double area();
                }
                record Disk(double radius) implements Shape {
                    @Override public double area() { return Math.PI * radius * radius; }
                }
                class Example {
                    double run(Shape shape) {
                        java.util.function.DoubleSupplier measured = shape::area;
                        return measured.getAsDouble();
                    }
                }
                """;
        var next = analyzer.analyzeWithStatus(file, clean);
        assertThat(next.status()).isEqualTo(EngineAnalysisStatus.SUCCESS);
        assertThat(next.defects()).isEmpty();
        assertThat(analyzer.analyzeWithStatus("Other.java", clean).defects()).isEmpty();
    }

    private List<Defect> findings(String source, String... names) {
        var selected = List.of(names);
        return analyzer.analyzePmd("Example.java", source).stream()
                .filter(defect -> selected.contains(defect.name())).toList();
    }

    private static Tuple local(String name, int line, int column) {
        return tuple(message(name), line, column);
    }

    private static String message(String name) {
        return "Avoid unused local variables such as '" + name + "'.";
    }

    private static String parameters(int count) {
        return "This declaration has " + count + " formal parameters (maximum 6).";
    }
}
