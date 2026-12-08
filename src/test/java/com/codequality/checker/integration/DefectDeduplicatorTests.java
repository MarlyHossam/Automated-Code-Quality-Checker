package com.codequality.checker.integration;

import com.codequality.checker.model.Defect;
import com.codequality.checker.model.DefectType;
import com.codequality.checker.model.Severity;
import com.codequality.checker.service.dedup.DefectDeduplicator;
import com.codequality.checker.service.dedup.LocationAndDescriptionKeyStrategy;
import java.util.List;
import org.junit.jupiter.api.Test;

import static com.codequality.checker.integration.TestDefects.attributed;
import static com.codequality.checker.integration.TestDefects.defect;
import static com.codequality.checker.model.DetectionEngine.CUSTOM_LOGIC;
import static com.codequality.checker.model.DetectionEngine.JAVA_COMPILER;
import static com.codequality.checker.model.DetectionEngine.PMD_CPD;
import static org.assertj.core.api.Assertions.assertThat;

class DefectDeduplicatorTests {
    private final DefectDeduplicator deduplicator =
            new DefectDeduplicator(new LocationAndDescriptionKeyStrategy(), true);

    @Test
    void mergesTheSameIssueFromThreeEnginesAndKeepsEveryContributor() {
        var first = attributed(defect("A", DefectType.LOGIC, Severity.LOW, 5, "Condition is always true."), JAVA_COMPILER);
        var second = attributed(defect("B", DefectType.LOGIC, Severity.HIGH, 5, "condition is ALWAYS true"), CUSTOM_LOGIC);
        var third = attributed(defect("C", DefectType.LOGIC, Severity.MEDIUM, 5, "Condition  is always true!"), PMD_CPD);

        var result = deduplicator.deduplicate(List.of(first, second, third));

        assertThat(result.duplicatesRemoved()).isEqualTo(2);
        assertThat(result.defects()).hasSize(1);
        Defect merged = result.defects().getFirst();
        assertThat(merged.id()).isEqualTo(first.id());
        assertThat(merged.engine()).isEqualTo(JAVA_COMPILER);
        assertThat(merged.detectedBy()).containsExactly(JAVA_COMPILER, CUSTOM_LOGIC, PMD_CPD);
        assertThat(merged.severity()).isEqualTo(Severity.HIGH);
    }

    @Test
    void keepsDifferentDefectsOnTheSameLine() {
        var unused = attributed(defect("Unused", DefectType.VARIABLE_DATA, Severity.LOW, 7, "x is never read."), PMD_CPD);
        var divide = attributed(defect("Divide by zero", DefectType.LOGIC, Severity.HIGH, 7, "Division by zero."), CUSTOM_LOGIC);
        var sameCategoryOtherText = attributed(
                defect("Unused 2", DefectType.VARIABLE_DATA, Severity.LOW, 7, "y is never read."), PMD_CPD);

        var result = deduplicator.deduplicate(List.of(unused, divide, sameCategoryOtherText));

        assertThat(result.duplicatesRemoved()).isZero();
        assertThat(result.defects()).containsExactly(unused, divide, sameCategoryOtherText);
    }

    @Test
    void keepsSameDescriptionInDifferentCategoriesLinesOrFiles() {
        var base = defect("A", DefectType.LOGIC, Severity.LOW, 3, "Problem here.");
        var otherCategory = defect("A", DefectType.SYNTAX, Severity.LOW, 3, "Problem here.");
        var otherLine = defect("A", DefectType.LOGIC, Severity.LOW, 4, "Problem here.");
        var otherFile = new Defect(base.id(), "A", DefectType.LOGIC, Severity.LOW, "Other.java", 3, null,
                "Problem here.", "Fix it.");

        var result = deduplicator.deduplicate(List.of(base, otherCategory, otherLine, otherFile));

        assertThat(result.defects()).hasSize(4);
    }

    @Test
    void ignoresColumnDifferencesAndKeepsTheFirstKnownColumn() {
        var noColumn = attributed(defect("A", DefectType.SYNTAX, Severity.HIGH, 2, "Missing semicolon."), JAVA_COMPILER);
        var withColumn = attributed(new Defect(null, "B", DefectType.SYNTAX, Severity.HIGH, "MAIN.JAVA", 2, 14,
                "missing semicolon", "Add one."), PMD_CPD);

        var result = deduplicator.deduplicate(List.of(noColumn, withColumn));

        assertThat(result.defects()).singleElement().satisfies(merged -> {
            assertThat(merged.columnNumber()).isEqualTo(14);
            assertThat(merged.detectedBy()).containsExactly(JAVA_COMPILER, PMD_CPD);
        });
    }

    @Test
    void canBeDisabledOrGivenAnotherKeyStrategy() {
        var a = attributed(defect("A", DefectType.LOGIC, Severity.LOW, 1, "Same."), JAVA_COMPILER);
        var b = attributed(defect("B", DefectType.LOGIC, Severity.LOW, 1, "Same."), PMD_CPD);

        assertThat(new DefectDeduplicator(new LocationAndDescriptionKeyStrategy(), false)
                .deduplicate(List.of(a, b)).defects()).hasSize(2);
        // A stricter custom rule: the defect name must also match.
        assertThat(new DefectDeduplicator(d -> List.of(d.lineNumber(), d.name()), true)
                .deduplicate(List.of(a, b)).defects()).hasSize(2);
    }

    @Test
    void handlesNoFindings() {
        var result = deduplicator.deduplicate(List.of());
        assertThat(result.defects()).isEmpty();
        assertThat(result.duplicatesRemoved()).isZero();
    }
}
