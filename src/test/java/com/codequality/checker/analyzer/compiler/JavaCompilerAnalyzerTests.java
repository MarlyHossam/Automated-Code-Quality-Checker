package com.codequality.checker.analyzer.compiler;

import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DefectType;
import com.codequality.checker.model.Severity;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import static org.junit.jupiter.api.Assertions.*;

class JavaCompilerAnalyzerTests {

    private final JavaCompilerAnalyzer analyzer =
            new JavaCompilerAnalyzer();

    @Test
    void analyzesValidJavaWithoutThrowing() {

        String source = """
                import java.util.ArrayList;

                public class Main {
                    public static void main(String[] args) {
                        ArrayList<String> names = new ArrayList<>();
                        names.add("Hello");
                    }
                }
                """;

        assertDoesNotThrow(
                () -> analyzer.analyze("Main.java", source)
        );
    }

    @Test
    void analyzesInvalidSyntaxWithoutThrowing() {

        String source = """
                public class Main {
                    int number = 10
                }
                """;

        assertDoesNotThrow(
                () -> analyzer.analyze("Main.java", source)
        );
    }

    @Test
    void analyzesInvalidTypesWithoutThrowing() {

        String source = """
                public class Main {
                    int number = "Hello";
                }
                """;

        assertDoesNotThrow(
                () -> analyzer.analyze("Main.java", source)
        );
    }

    @Test
    void compilerEngineIsEnabled() {
        assertTrue(analyzer.isImplemented());
    }

    @Test
    void detectsMissingSemicolon() {

        String source = """
                public class Main {
                    int number = 10
                }
                """;

        var defects = analyzer.analyze("Main.java", source);

        assertFalse(defects.isEmpty());

        assertTrue(defects.stream().anyMatch(defect ->
                defect.category() == DefectType.SYNTAX
                        && defect.severity() == Severity.HIGH
                        && defect.lineNumber() == 2
                        && defect.fileName().equals("Main.java")
        ));
    }

    @Test
    void detectsIncompatibleTypes() {

        String source = """
                public class Main {
                    int number = "Hello";
                }
                """;

        var defects = analyzer.analyze("Main.java", source);

        assertFalse(defects.isEmpty());

        assertTrue(defects.stream().anyMatch(defect ->
                defect.category() == DefectType.VARIABLE_DATA
                        && defect.severity() == Severity.HIGH
                        && defect.lineNumber() == 2
        ));
    }

    @Test
    void returnsNoDefectsForValidJava() {

        String source = """
                public class Main {
                    public static void main(String[] args) {
                        int number = 10;
                        System.out.println(number);
                    }
                }
                """;

        var defects = analyzer.analyze("Main.java", source);

        assertTrue(defects.isEmpty());
    }

    @ParameterizedTest(name = "[case {0}] {3}")
    @MethodSource("investigatedErrors")
    void mapsInvestigatedCompilerError(int caseNumber, String fileName, String source,
                                      String name, DefectType category, int line, int column,
                                      String message) {
        var defects = analyzer.analyze(fileName, source);

        assertTrue(defects.stream().anyMatch(defect ->
                matchesFinding(defect, name, category, fileName, line, column, message)),
                () -> "Case " + caseNumber + " returned: " + defects);
    }

    private static Stream<Arguments> investigatedErrors() {
        return Stream.of(
                Arguments.of(1, "Main.java",
                        "class Main { int n = 1 }",
                        "Missing Semicolon", DefectType.SYNTAX, 1, 23,
                        "';' expected"),
                Arguments.of(2, "Main.java",
                        "class Main {",
                        "Unexpected End of Source", DefectType.SYNTAX, 1, 13,
                        "reached end of file while parsing"),
                Arguments.of(3, "Main.java",
                        "class Main { void m() { if (true {} } }",
                        "Missing Parenthesis", DefectType.SYNTAX, 1, 33,
                        "')' expected"),
                Arguments.of(4, "Main.java",
                        "class Main { int n = ; }",
                        "Invalid Java Syntax", DefectType.SYNTAX, 1, 22,
                        "illegal start of expression"),
                Arguments.of(5, "Main.java",
                        "class Main { int m() { return missing; } }",
                        "Unresolved Variable", DefectType.VARIABLE_DATA, 1, 31,
                        "cannot find symbol\n  symbol:   variable missing\n  location: class Main"),
                Arguments.of(6, "Main.java",
                        "class Main { int m() { int n; return n; } }",
                        "Uninitialized Variable", DefectType.VARIABLE_DATA, 1, 38,
                        "variable n might not have been initialized"),
                Arguments.of(7, "Main.java",
                        "class Main { void m() { int n; n = \"x\"; } }",
                        "Incompatible Types", DefectType.VARIABLE_DATA, 1, 36,
                        "incompatible types: java.lang.String cannot be converted to int"),
                Arguments.of(8, "Main.java",
                        "class Main { void m() { int n = 0; int n = 1; } }",
                        "Duplicate Variable Declaration", DefectType.VARIABLE_DATA, 1, 40,
                        "variable n is already defined in method m()"),
                Arguments.of(9, "Main.java",
                        "class Main { void m() { (1 + 2) = 3; } }",
                        "Invalid Variable Target", DefectType.VARIABLE_DATA, 1, 28,
                        "unexpected type\n  required: variable\n  found:    value"),
                Arguments.of(10, "Main.java",
                        "class Main { void m() { final int n = 0; n = 1; } }",
                        "Final Variable Reassignment", DefectType.VARIABLE_DATA, 1, 42,
                        "cannot assign a value to final variable n"),
                Arguments.of(11, "Main.java",
                        "class Main { void m() { missing(); } }",
                        "Unresolved Method", DefectType.LOGIC, 1, 25,
                        "cannot find symbol\n  symbol:   method missing()\n  location: class Main"),
                Arguments.of(12, "Main.java",
                        "class Main { void f(int n) {} void m() { f(); } }",
                        "Invalid Method Arguments", DefectType.LOGIC, 1, 42,
                        "method f in class Main cannot be applied to given types;\n  required: int\n  found:    no arguments\n  reason: actual and formal argument lists differ in length"),
                Arguments.of(13, "Main.java",
                        "class Main { int m() {} }",
                        "Missing Return Statement", DefectType.LOGIC, 1, 23,
                        "missing return statement"),
                Arguments.of(14, "Main.java",
                        "class Main { int m() { return \"x\"; } }",
                        "Incompatible Types", DefectType.VARIABLE_DATA, 1, 31,
                        "incompatible types: java.lang.String cannot be converted to int"),
                Arguments.of(15, "Main.java",
                        "class Main { void m() { return; int n = 1; } }",
                        "Compiler-Detected Unreachable Code", DefectType.LOGIC, 1, 37,
                        "unreachable statement"),
                Arguments.of(16, "Other.java",
                        "public class Main {}",
                        "Public Type and Filename Mismatch", DefectType.SYNTAX, 1, 8,
                        "class Main is public, should be declared in a file named Main.java"),
                Arguments.of(17, "Main.java",
                        "class Main { int m(Holder s) { return s.value; } } class Holder { private int value; }",
                        "Invalid Access", DefectType.LOGIC, 1, 40,
                        "value has private access in Holder"),
                Arguments.of(18, "Main.java",
                        "class Main { void m() { throw new java.io.IOException(); } }",
                        "Unhandled Checked Exception", DefectType.LOGIC, 1, 25,
                        "unreported exception java.io.IOException; must be caught or declared to be thrown")
        );
    }

    @ParameterizedTest(name = "[case {0}] compilable Java")
    @MethodSource("compilableExamples")
    void returnsNoCompilerFindingsForCompilableExamples(int caseNumber, String fileName, String source) {
        var defects = analyzer.analyze(fileName, source);

        assertTrue(defects.isEmpty(), () -> "Case " + caseNumber + " returned: " + defects);
    }

    private static Stream<Arguments> compilableExamples() {
        return Stream.of(
                Arguments.of(21, "Main.java", "import java.util.List;\nclass Main { List<String> values = List.of(\"ok\"); }"),
                Arguments.of(22, "Main.java", "class Main { void m() { int unused = 1; } }"),
                Arguments.of(23, "Main.java", "class Main { void m(boolean flag) { if (flag) {} } }"),
                Arguments.of(24, "Main.java", "class Main { void m() { while (true) {} } }"),
                Arguments.of(25, "Main.java", "class Main { int a(int n) { return n + 1; } int b(int n) { return n + 1; } }"),
                Arguments.of(26, "Main.java", "class Main { int m(int divisor) { return 10 / divisor; } }"),
                Arguments.of(28, "Main.JAVA", "public class Main {}")
        );
    }

    @Test
    void reportsAnUnavailableDependencyAndItsUnresolvedType() {
        var defects = analyzer.analyze("Main.java",
                "import org.springframework.stereotype.Component;\n@Component class Main {}");

        assertEquals(2, defects.size());
        assertTrue(defects.stream().anyMatch(defect -> matchesFinding(defect,
                "Unresolved Package", DefectType.VARIABLE_DATA, "Main.java", 1, 38,
                "package org.springframework.stereotype does not exist")));
        assertTrue(defects.stream().anyMatch(defect -> matchesFinding(defect,
                "Unresolved Type", DefectType.VARIABLE_DATA, "Main.java", 2, 2,
                "cannot find symbol\n  symbol: class Component")));
    }

    @Test
    void reportsUnknownTypeAsAnUnresolvedType() {
        var defects = analyzer.analyze("Main.java", "class Main { MissingType field; }");

        assertEquals(1, defects.size());
        assertTrue(matchesFinding(defects.getFirst(), "Unresolved Type", DefectType.VARIABLE_DATA,
                "Main.java", 1, 14, "cannot find symbol\n  symbol:   class MissingType\n  location: class Main"));
    }

    @Test
    void reportsMissingSemicolonAndRecoversUnresolvedVariable() {
        var defects = analyzer.analyze("Main.java", "class Main {\n    int n = 1\n    int m() { return missing; }\n}");

        assertEquals(2, defects.size());
        assertTrue(matchesFinding(defects.getFirst(), "Missing Semicolon", DefectType.SYNTAX,
                "Main.java", 2, 14, "';' expected"));
        assertTrue(matchesFinding(defects.get(1), "Unresolved Variable", DefectType.VARIABLE_DATA,
                "Main.java", 3, 22, "cannot find symbol\n  symbol:   variable missing\n  location: class Main"));
    }

    private static boolean matchesFinding(Defect defect, String name, DefectType category,
                                          String fileName, int line, int column, String message) {
        return name.equals(defect.name())
                && category == defect.category()
                && Severity.HIGH == defect.severity()
                && fileName.equals(defect.fileName())
                && line == defect.lineNumber()
                && Integer.valueOf(column).equals(defect.columnNumber())
                && message.equals(defect.description())
                && !defect.description().isBlank()
                && !defect.suggestedSolution().isBlank();
    }
}
