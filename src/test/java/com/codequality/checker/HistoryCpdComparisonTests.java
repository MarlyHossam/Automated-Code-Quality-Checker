package com.codequality.checker;

import com.codequality.checker.analyzer.pmd.PmdCpdAnalyzer;
import com.codequality.checker.dto.AnalysisComparison;
import com.codequality.checker.dto.AnalysisRequest;
import com.codequality.checker.dto.AnalysisResponse;
import com.codequality.checker.model.Defect;
import com.codequality.checker.service.AnalysisHistoryService;
import com.codequality.checker.service.AnalysisService;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A1: comparing two saved analyses must identify a CPD group by its content, not by where it is in the file.
 * Uses the real PMD & CPD analyzer so the findings have the exact shape production produces.
 */
class HistoryCpdComparisonTests {
    private static final String DUPLICATE = "Duplicate code block";
    private static final String ORIGINAL = """
            class Orders {
                int first(int[] values) {
                    int total = 0;
                    for (int index = 0; index < values.length; index++) {
                        total = total + values[index] * 2;
                    }
                    return total;
                }

                int second(int[] values) {
                    int total = 0;
                    for (int index = 0; index < values.length; index++) {
                        total = total + values[index] * 2;
                    }
                    return total;
                }
            }
            """;
    /** The same two duplicated blocks, moved down and re-indented, with unrelated code added above them. */
    private static final String MOVED = """
            class Orders {
                private final String label = "orders";

                String label() {
                    return label;
                }


                  int first(int[] values) {
                      int total = 0;
                      for (int index = 0; index < values.length; index++) {
                          total = total + values[index] * 2;
                      }
                      return total;
                  }

                  int second(int[] values) {
                      int total = 0;
                      for (int index = 0; index < values.length; index++) {
                          total = total + values[index] * 2;
                      }
                      return total;
                  }
            }
            """;

    private final AnalysisService service = new AnalysisService(List.of(new PmdCpdAnalyzer()));
    private final AnalysisHistoryService history = new AnalysisHistoryService(10);

    @AfterEach
    void stopService() {
        service.destroy();
    }

    @Test
    void movedDuplicateIsNotNew() {
        AnalysisComparison comparison = compare(ORIGINAL, MOVED);

        assertThat(duplicates(comparison.newDefects())).isEmpty();
        assertThat(duplicates(comparison.resolvedDefects())).isEmpty();
    }

    @Test
    void duplicateWhoseContentChangedIsNew() {
        // Same structure and token count, different content: the old group is resolved and the new one is new.
        AnalysisComparison comparison = compare(ORIGINAL, ORIGINAL.replace("* 2", "* 3"));

        assertThat(duplicates(comparison.newDefects())).hasSize(1);
        assertThat(duplicates(comparison.resolvedDefects())).hasSize(1);
    }

    @Test
    void genuinelyNewDuplicateIsNew() {
        String withSecondGroup = MOVED.replace("""
                      return total;
                  }
            }
            """, """
                      return total;
                  }

                  String describe(String name, int count) {
                      String text = name.trim();
                      if (count > 10) {
                          text = text + " has many items: " + count;
                      }
                      return text.toUpperCase();
                  }

                  String summarize(String name, int count) {
                      String text = name.trim();
                      if (count > 10) {
                          text = text + " has many items: " + count;
                      }
                      return text.toUpperCase();
                  }
            }
            """);
        AnalysisComparison comparison = compare(ORIGINAL, withSecondGroup);

        assertThat(duplicates(comparison.newDefects())).singleElement()
                .satisfies(defect -> assertThat(defect.lineNumber()).isGreaterThan(20));
        assertThat(duplicates(comparison.resolvedDefects())).isEmpty();
    }

    private AnalysisComparison compare(String before, String after) {
        AnalysisResponse base = analyze(before);
        AnalysisResponse target = analyze(after);
        assertThat(duplicates(base.defects())).as("fixture must produce a CPD group").isNotEmpty();
        return history.compare(base.id(), target.id());
    }

    private AnalysisResponse analyze(String source) {
        AnalysisResponse report = service.analyze(new AnalysisRequest("Orders.java", source));
        history.save(report, source);
        return report;
    }

    private static List<Defect> duplicates(List<Defect> defects) {
        return defects.stream().filter(defect -> DUPLICATE.equals(defect.name())).toList();
    }
}
