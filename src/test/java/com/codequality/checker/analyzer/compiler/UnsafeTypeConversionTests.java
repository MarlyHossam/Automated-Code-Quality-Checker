package com.codequality.checker.analyzer.compiler;

import static com.codequality.checker.analyzer.EngineAnalysisStatus.PARTIAL;
import static com.codequality.checker.analyzer.EngineAnalysisStatus.SUCCESS;
import static org.assertj.core.api.Assertions.assertThat;

import com.codequality.checker.dto.AnalysisRequest;
import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DefectType;
import com.codequality.checker.model.DetectionEngine;
import com.codequality.checker.model.Severity;
import com.codequality.checker.service.AnalysisService;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class UnsafeTypeConversionTests {
    private static final String MR1 = "Unsafe Type Conversion";
    private static final String FILE = "Sample.java";
    private static final Pattern NUMBER = Pattern.compile("[-+]?\\d+(?:\\.\\d+)?(?:[eE][-+]?\\d+)?");
    private final JavaCompilerAnalyzer analyzer = new JavaCompilerAnalyzer();

    private static String source(String body) {
        return """
                class Sample {
                    int field = 300;
                    int readNumber() { return field; }
                    void check(int input, boolean condition) {
                        %s
                    }
                }
                """.formatted(body);
    }

    // A successful run can still contain semantic errors. Reject those before checking MR1 counts.
    private List<Defect> validSource(String java) {
        var result = analyzer.analyzeWithStatus(FILE, java);
        assertThat(result.status()).as(java).isEqualTo(SUCCESS);
        assertThat(result.defects()).allSatisfy(d -> assertThat(d.name()).isEqualTo(MR1));
        return result.defects();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "byte b = @(byte) 300;                |int    |300        |byte  |44",
            "byte b = @(byte) 128;                |int    |128        |byte  |-128",
            "byte b = @(byte) -129;               |int    |-129       |byte  |127",
            "short s = @(short) 40000;            |int    |40000      |short |-25536",
            "char c = @(char) -1;                 |int    |-1         |char  |65535",
            "char c = @(char) 65536;              |int    |65536      |char  |0",
            "int i = @(int) 2147483648L;          |long   |2147483648 |int   |-2147483648",
            "int i = @(int) 3.75;                 |double |3.75       |int   |3",
            "int i = @(int) -3.75;                |double |-3.75      |int   |-3",
            "int i = @(int) 1e20;                 |double |1e20       |int   |2147483647",
            "byte b = @(byte) 130.0;              |double |130.0      |byte  |-126",
            "byte b = @(byte) (150 + 150);        |int    |300        |byte  |44",
            "int n = 300; byte b = @(byte) n;     |int    |300        |byte  |44",
            "final int n = 300; byte b = @(byte)n;|int    |300        |byte  |44",
            "int n = 100; n = 300; byte b = @(byte)n;|int |300        |byte  |44",
            "int n = 300; int copy = n; n = 0; byte b = @(byte)copy;|int|300|byte|44",
            "int i = (int) @(byte) 300;           |int    |300        |byte  |44",
            "byte b = @(byte) (short)300;         |short  |300        |byte  |44",
            "byte b = @(byte) '\\u012c';          |char   |300        |byte  |44",
            "{ int n=100; byte b=(byte)n; } { int n=300; byte b=@(byte)n; }|int|300|byte|44",
            "'int n=300;\n        byte b = @(byte)n;'|int|300|byte|44"
    })
    void reportsProvenLoss(String marked, String from, String before, String to, String after) {
        // Mark only the offending cast, including when the source contains other, safe casts.
        String fixture = source(marked);
        int offset = fixture.indexOf('@');
        String java = fixture.replace("@", "");
        var findings = validSource(java);
        assertThat(findings).as("expected one MR1 finding").hasSize(1);
        Defect finding = findings.getFirst();
        assertLocation(finding, java, offset);
        assertThat(finding.category()).isEqualTo(DefectType.VARIABLE_DATA);
        assertThat(finding.severity()).isEqualTo(Severity.HIGH);
        String description = finding.description();
        assertThat(description).containsPattern("(?i)\\b" + from + "\\b")
                .containsPattern("(?i)\\b" + to + "\\b")
                .containsPattern("(?i)loss|los[et]|lost|discard|truncat|range|overflow|represent|fraction|wrap|exceed");
        var values = NUMBER.matcher(description).results().map(m -> new BigDecimal(m.group())).toList();
        assertThat(values).anyMatch(n -> n.compareTo(new BigDecimal(before)) == 0)
                .anyMatch(n -> n.compareTo(new BigDecimal(after)) == 0);
        assertThat(finding.suggestedSolution()).containsPattern(
                "(?i)wid|larger|range|check|validat|round|retain|preserve|keep|avoid|clamp");
    }

    private static void assertLocation(Defect finding, String java, int offset) {
        assertThat(finding.fileName()).isEqualTo(FILE);
        long precedingLines = java.substring(0, offset).chars().filter(c -> c == '\n').count();
        assertThat(finding.lineNumber()).isEqualTo(1 + (int) precedingLines);
        assertThat(finding.columnNumber()).isEqualTo(offset - java.lastIndexOf('\n', offset));
    }

    @Test
    void preservesTwoIdenticalCastsOnOneLineThroughService() {
        String java = source("byte a = (byte)300; byte b = (byte)300;");
        var raw = validSource(java);
        var service = new AnalysisService(List.of(analyzer));
        try {
            var report = service.analyze(new AnalysisRequest(FILE, java));
            assertThat(raw).as("expected two MR1 findings").hasSize(2);
            assertThat(report.duplicatesRemoved()).isZero();
            assertThat(report.defects()).hasSize(2).allSatisfy(d -> {
                assertThat(d.engine()).isEqualTo(DetectionEngine.JAVA_COMPILER);
                assertThat(d.name()).isEqualTo(MR1);
            });
            assertLocation(report.defects().getFirst(), java, java.indexOf("(byte)"));
            assertLocation(report.defects().getLast(), java, java.lastIndexOf("(byte)"));
        } finally {
            service.destroy();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "byte b=(byte)100;", "byte b=(byte)127;", "byte b=(byte)-128;",
            "short s=(short)32767;", "char c=(char)65535;", "int i=(int)3.0;",
            "int i=(int)-3.0;", "byte b=(byte)100.0;", "long n=(long)300; double d=(double)300;",
            "int n=100; byte b=(byte)n;", "int n=300; n=100; byte b=(byte)n;",
            "byte b=(byte)input;", "byte b=(byte)readNumber();",
            "int n=300; n=readNumber(); byte b=(byte)n;",
            "byte b=(byte)new int[]{input}[0];", "byte b=(byte)(short)100;",
            "int n=300; if(condition) n=100; byte b=(byte)n;",
            "int n; if(condition) n=100; else n=300; byte b=(byte)n;"
    })
    void skipsExactOrUnprovenConversions(String body) {
        assertThat(validSource(source(body))).isEmpty();
    }

    // A sound implementation may update these values precisely or forget them.
    @ParameterizedTest
    @ValueSource(strings = {
            "int n=-130; n+=10; byte b=(byte)n;",
            "int n=300; n-=200; byte b=(byte)n;",
            "int n=-129; n++; byte b=(byte)n;",
            "int n=128; --n; byte b=(byte)n;",
            "byte b=(byte)field;",
            "int n=300; while(condition){ n=100; condition=false; } byte b=(byte)n;",
            "int n=300; for(int i=0;i<input;i++){ byte b=(byte)n; n=100; }",
            "int n=300; switch(input){case 1 -> n=100; default -> n=input;} byte b=(byte)n;",
            "int n=300; try { n=readNumber(); } catch(RuntimeException e){ n=100; } finally { n=1; } byte b=(byte)n;",
            "int n=300; try { n=readNumber(); } catch(RuntimeException e){ n=100; } byte b=(byte)n;",
            "int n=300; int copy=(n=100); byte b=(byte)n;",
            "int n=300; int sum=(n=100)+(byte)n;",
            "int n=128; byte b=(byte)--n;",
            "int n=127; byte b=(byte)n++;",
            "int n=300; boolean ok=condition && (n=100)>0; byte b=(byte)n;",
            "int n=300; boolean ok=condition || (n=100)>0; byte b=(byte)n;",
            "int n=300; byte b=(byte)(condition ? (n=100) : n);",
            "int n=300; Runnable task=()->{int v=input; byte b=(byte)v;};",
            "Runnable task=()->{int n=300;}; int n=input; byte b=(byte)n;",
            "int n=300; class Local { void run(int n){byte b=(byte)n;} }",
            "int field=100; byte b=(byte)field; byte other=(byte)this.field;"
    })
    void neverUsesStaleOrUnrelatedValues(String body) {
        assertThat(validSource(source(body))).isEmpty();
    }

    @Test
    void keepsMethodAndRequestStateSeparate() throws Exception {
        String safe = "class Sample { void a(){int n=300;} void b(int n){byte v=(byte)n;} }";
        String unknown = source("int n=input; byte v=(byte)n;");
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> validSource(safe));
            var second = pool.submit(() -> validSource(unknown));
            assertThat(first.get()).isEmpty();
            assertThat(second.get()).isEmpty();
        }
        assertThat(validSource(unknown)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "class Sample { byte b = 300; }|Incompatible Types|VARIABLE_DATA|25|false",
            "class Sample { int n = 1 }|Missing Semicolon|SYNTAX|25|true",
            "class Sample { void m() { return; int n = 1; } }|Compiler-Detected Unreachable Code|LOGIC|39|false",
            "class Sample { byte b = (byte)missing; }|Unresolved Variable|VARIABLE_DATA|31|false",
            "class Sample { MissingType n; byte b=(byte)n; }|Unresolved Type|VARIABLE_DATA|16|true"
    })
    void retainsSingleCompilerDiagnostic(String java, String name, DefectType category, int column, boolean partial) {
        var result = analyzer.analyzeWithStatus(FILE, java);
        assertThat(result.status()).isEqualTo(partial ? PARTIAL : SUCCESS);
        if (partial) assertThat(result.message()).isNotBlank();
        assertThat(result.defects()).singleElement().satisfies(d -> {
            assertThat(d.name()).isEqualTo(name);
            assertThat(d.category()).isEqualTo(category);
            assertThat(d.severity()).isEqualTo(Severity.HIGH);
            assertLocation(d, java, column - 1);
        });
    }

    @Test
    void preservesMissingDependencyCoverage() {
        var result = analyzer.analyzeWithStatus(FILE, """
                import external.unavailable.Value;
                class Sample { Value n; byte b=(byte)n; }
                """);
        assertThat(result.status()).isEqualTo(PARTIAL);
        assertThat(result.message()).contains("single-file");
        assertThat(result.defects()).extracting(Defect::name).containsExactly("Unresolved Package", "Unresolved Type");
    }

    @Test
    void neverRunsSubmittedMethodsOrWritesClasses() {
        String name = "CastProbe" + UUID.randomUUID().toString().replace("-", "");
        String key = "checker." + name;
        String java = """
                public class %s {
                    static int readNumber() { System.setProperty("%s", "executed"); return 300; }
                    static byte result = (byte)readNumber();
                    public static void main(String[] args) { readNumber(); }
                }
                """.formatted(name, key);
        try {
            var result = analyzer.analyzeWithStatus(name + ".java", java);
            assertThat(result.status()).isEqualTo(SUCCESS);
            assertThat(result.defects()).isEmpty();
            assertThat(System.getProperty(key)).isNull();
            assertThat(Path.of(name + ".class")).doesNotExist();
        } finally {
            System.clearProperty(key);
        }
    }
}
