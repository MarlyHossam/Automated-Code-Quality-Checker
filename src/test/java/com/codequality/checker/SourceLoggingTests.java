package com.codequality.checker;

import com.codequality.checker.analyzer.CodeAnalyzer;
import com.codequality.checker.dto.AnalysisRequest;
import com.codequality.checker.dto.EngineRun;
import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DetectionEngine;
import com.codequality.checker.service.AnalysisService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A7: submitted source must never appear in the logs, at any level. Every logger runs at TRACE, the most detailed
 * level, so this also covers DEBUG configurations. Requests are sent with the JDK HTTP client, which does not log,
 * so everything captured comes from the application itself.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "logging.level.root=TRACE")
@ExtendWith(OutputCaptureExtension.class)
class SourceLoggingTests {
    private static final String MARKER = "SRC_MARKER_9F3K2Q";

    private static final ObjectMapper JSON = new ObjectMapper();
    private final HttpClient client = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    @Test
    void neverLogsSubmittedSourceThroughTheApi(CapturedOutput output) throws Exception {
        String valid = "class Main {\n    String secret = \"" + MARKER + "\";\n    int ratio = 10 / 0;\n}\n";
        String broken = "class Broken { String secret = \"" + MARKER + "\" int x = ; }";
        for (String source : List.of(valid, broken)) {
            var response = send(HttpRequest.newBuilder(uri("/api/analyze"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(
                            Map.of("fileName", "Main.java", "sourceCode", source)))));
            assertThat(response.statusCode()).isEqualTo(200);
            String id = JSON.readTree(response.body()).path("id").asText();
            // Reopening an analysis returns its source, and response bodies are logged at DEBUG and TRACE too.
            var reopened = send(HttpRequest.newBuilder(uri("/api/history/" + id)).GET());
            assertThat(JSON.readTree(reopened.body()).path("sourceCode").asText()).contains(MARKER);
            assertThat(send(HttpRequest.newBuilder(uri("/api/history/" + id + "/report.pdf")).GET()).statusCode())
                    .isEqualTo(200);
            assertThat(send(HttpRequest.newBuilder(uri("/api/history")).GET()).statusCode()).isEqualTo(200);
        }

        assertThat(output.getAll()).as("TRACE logging must be active for this test to mean anything")
                .contains("TRACE");
        assertThat(output.getAll()).doesNotContain(MARKER);
    }

    private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    @Test
    void neverLogsSourceQuotedInAnEngineException(CapturedOutput output) {
        CodeAnalyzer quotingEngine = new CodeAnalyzer() {
            @Override
            public DetectionEngine engine() {
                return DetectionEngine.CUSTOM_LOGIC;
            }

            @Override
            public boolean isImplemented() {
                return true;
            }

            @Override
            public List<Defect> analyze(String fileName, String sourceCode) {
                // Parsers often quote the offending source in their messages.
                throw new IllegalStateException("Unexpected token near: " + sourceCode,
                        new IllegalArgumentException("while reading " + sourceCode));
            }
        };
        var service = new AnalysisService(List.of(quotingEngine));
        try {
            var report = service.analyze(new AnalysisRequest("Main.java", "class Main { String s = \"" + MARKER + "\"; }"));
            assertThat(report.engineRuns()).filteredOn(run -> run.id() == DetectionEngine.CUSTOM_LOGIC)
                    .singleElement().extracting(EngineRun::status).isEqualTo(EngineRun.Status.FAILED);
        } finally {
            service.destroy();
        }

        assertThat(output.getAll()).contains("Engine CUSTOM_LOGIC failed for Main.java", "IllegalStateException",
                "IllegalArgumentException");
        assertThat(output.getAll()).doesNotContain(MARKER);
    }
}
