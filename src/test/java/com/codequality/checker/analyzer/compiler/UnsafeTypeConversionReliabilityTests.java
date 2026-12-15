package com.codequality.checker.analyzer.compiler;

import static com.codequality.checker.analyzer.EngineAnalysisStatus.PARTIAL;
import static com.codequality.checker.analyzer.EngineAnalysisStatus.SUCCESS;
import static org.assertj.core.api.Assertions.assertThat;

import com.codequality.checker.model.Defect;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class UnsafeTypeConversionReliabilityTests {
    private final JavaCompilerAnalyzer analyzer = new JavaCompilerAnalyzer();

    private List<Defect> analyze(String source, int expected) {
        var result = analyzer.analyzeWithStatus("Sample.java", source);
        assertThat(result.status()).as(result.message()).isEqualTo(SUCCESS);
        assertThat(result.defects()).hasSize(expected).allSatisfy(d ->
                assertThat(d.name()).isEqualTo("Unsafe Type Conversion"));
        return result.defects();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "byte b=(byte)300;",
            "byte[] array = { (byte)300, (byte)100 };",
            "int f(){return (byte)300;}",
            "void f(){System.out.println((byte)300);}",
            "boolean f(){return (byte)300 == 44;}",
            "boolean f(boolean flag){return flag && (byte)300 == 44;}",
            "void f(){int n=300; {int v=n; System.out.println((byte)v);}}",
            "static final int LIMIT=150+150; byte f(){return (byte)Sample.LIMIT;}",
            "int f(){var n=1; n<<=8; return (byte)n;}",
            "int f(){int n=127; return (byte)++n;}",
            "int f(){int n=128; return (byte)n--;}",
            "int f(){int n=127; return (byte)(n++ + 1);}",
            "int f(){int n=127; n+=(n=1); return (byte)n;}",
            "int f(){return (byte)((1L << 40) >>> 32);}",
            "Runnable r=()->{int n=300; System.out.println((byte)n);};",
            "Object o=new Object(){byte b=(byte)300;};",
            "int f(boolean v){int n=100; if(v){n=300; return (byte)n;} else {return (byte)n;}}"
    })
    void visitsNumericExpressionsOnceInTheirEnclosingContext(String member) {
        analyze("class Sample { " + member + " }", 1);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "int n=300; int v=Math.abs(n=100); return (byte)n;",
            "int n=300; int[] v={n=100}; return (byte)n;",
            "int n=300; int x=switch(input){case 0 -> n=100; default -> n;}; return (byte)n;",
            "int n=300; do { if(input==0) break; n=100; } while(false); return (byte)n;",
            "int n=300; while(input-->0){ if(input==1){n=100; continue;} return (byte)n;} return 0;",
            "int n=300; try {n=input;} finally {n=100;} return (byte)n;",
            "int n=300; if(input>0){n=100;} else {n=input;} return (byte)n;",
            "int n=300; stop:{if(input==0){n=100; break stop;} n=300;} return (byte)n;",
            "int n=127; int b=(byte)n++; return (byte)(n-1);",
            "return (byte)Math.min(input,300);",
            "return (int)Double.NaN + (int)Double.POSITIVE_INFINITY + (int)(-1.0/0.0);",
            "float n=(float)16777217; return (byte)(n-16777216);"
    })
    void skipsUncertainValuesAndOutOfScopeCasts(String body) {
        analyze("class Sample { int f(int input){ " + body + " } }", 0);
    }

    @ParameterizedTest
    @ValueSource(strings = {"float n=2147483647;", "float n=0; n=2147483647;"})
    void storesTheRoundedFloatBeforeTheLaterCast(String declaration) {
        var findings = analyze("class Sample { int f(){ " + declaration + " return (int)n; } }", 1);
        assertThat(findings.getFirst().description()).contains("2147483648", "float", "2147483647");
    }

    @Test
    void eachLossUsesItsOwnOperandAndPosition() {
        String java = "class Sample { byte b=(byte)(short)40000; }";
        var findings = analyze(java, 2);
        assertThat(findings).extracting(Defect::columnNumber)
                .containsExactlyInAnyOrder(java.indexOf("(byte)") + 1, java.indexOf("(short)") + 1);
        assertThat(findings).anySatisfy(d -> assertThat(d.description()).contains("-25536 from short", "produces 64"));
    }

    @Test
    void usesJavacColumnsAcrossTabsSupplementaryCharactersAndCrLf() {
        var findings = analyze("class Sample {\r\n\t/*😀*/byte b=(byte)300;\r\n}", 1);
        assertThat(findings.getFirst().lineNumber()).isEqualTo(2);
        // A leading tab spans eight columns and the supplementary character spans two UTF-16 units.
        assertThat(findings.getFirst().columnNumber()).isEqualTo(22);
    }

    @Test
    void preservesAnUnrelatedCompilerErrorWithoutAddingCastFindings() {
        var result = analyzer.analyzeWithStatus("Sample.java", "class Sample { int n=unknown; byte b=(byte)300; }");
        assertThat(result.status()).isEqualTo(SUCCESS);
        assertThat(result.defects()).extracting(Defect::name).containsExactly("Unresolved Variable");
    }

    @Test
    void boundedTraversalRetainsEarlierFindings() {
        String deep = "(".repeat(150) + "1" + ")".repeat(150);
        var result = analyzer.analyzeWithStatus("Sample.java", "class Sample { byte b=(byte)300; int n=" + deep + "; }");
        assertThat(result.status()).isEqualTo(PARTIAL);
        assertThat(result.message()).contains("numeric conversions");
        assertThat(result.defects()).extracting(Defect::name).containsExactly("Unsafe Type Conversion");
    }

    @Test
    void repeatedCastsKeepTheirOwnPositionsAndUpdatedOperands() {
        StringBuilder java = new StringBuilder("class Sample { void f(){ int n=300;\n");
        for (int i = 0; i < 32; i++) {
            java.append("System.out.println((byte)n++);\n");
        }
        var findings = analyze(java.append("} }").toString(), 32);
        for (int i = 0; i < findings.size(); i++) {
            var finding = findings.get(i);
            assertThat(finding.lineNumber()).isEqualTo(i + 2);
            assertThat(finding.columnNumber()).isEqualTo(20);
            assertThat(finding.description()).contains((300 + i) + " from int", "produces " + (44 + i));
        }
    }

    @Test
    void nearLimitSourceKeepsBothEndsDistinct() {
        String start = "class Sample { byte first=(byte)300;\n";
        String end = "byte last=(byte)128; }";
        int methods = 1200;
        var source = new StringBuilder(start);
        for (int i = 0; i < methods; i++) {
            source.append("int m").append(i).append("(int x){int n=100; n+=10; return (byte)n+x;}\n");
        }
        source.append(" ".repeat(199_990 - source.length() - end.length())).append(end);
        assertThat(analyze(source.toString(), 2)).extracting(Defect::lineNumber).containsExactly(1, methods + 2);
    }

    @Test
    void concurrentPositiveRequestsAndSubsequentUnknownStayIsolated() throws Exception {
        try (var pool = Executors.newFixedThreadPool(4)) {
            var jobs = IntStream.range(0, 12).mapToObj(i -> (Callable<List<Defect>>) () ->
                    analyze("class Sample { int f(){int n=" + (300 + i) + "; return (byte)n;} }", 1)).toList();
            var results = pool.invokeAll(jobs);
            for (int i = 0; i < results.size(); i++) {
                assertThat(results.get(i).get().getFirst().description()).contains((300 + i) + " from int");
            }
        }
        analyze("class Sample { int f(int n){return (byte)n;} }", 0);
    }
}
