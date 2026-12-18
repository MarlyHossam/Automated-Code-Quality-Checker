import assert from "node:assert/strict";
import test from "node:test";
import { demoReport as report, sampleFileName, sampleSource } from "../../main/resources/static/js/demo-data.js";

test("demo findings point to the verified LogicSample source and engines", () => {
    assert.equal(report.fileName, sampleFileName);
    const lines = sampleSource.split("\n");
    assert.equal(lines.length, report.lineCount);
    assert.deepEqual(report.defects.map(d => [
        d.engine, d.lineNumber, d.columnNumber, lines[d.lineNumber - 1].trim()
    ]), [
        ["PMD_CPD", 1, 8, "public class LogicSample {"],
        ["CUSTOM_LOGIC", 3, 13, "if (false) {"],
        ["CUSTOM_LOGIC", 6, 28, "for (int item = 0; item <= quantities.length; item++) {"],
        ["PMD_CPD", 9, 13, "int pricePerItem = 100 / 0;"],
        ["CUSTOM_LOGIC", 9, 34, "int pricePerItem = 100 / 0;"],
        ["PMD_CPD", 10, 13, "int remainingItems = 10 % 0;"],
        ["CUSTOM_LOGIC", 10, 35, "int remainingItems = 10 % 0;"]
    ]);
});

test("demo has complete sample coverage without live identifiers or timings", () => {
    assert.equal(report.id, undefined);
    assert.equal(report.analyzedAt, undefined);
    assert.equal(report.executionTimeMs, null);
    assert.equal(report.totalDefects, report.defects.length);
    assert.equal(report.engineRuns.length, 3);
    for (const run of report.engineRuns) {
        assert.equal(run.status, "COMPLETED");
        assert.equal(run.durationMs, null);
        assert.equal(run.defectsFound, report.defects.filter(d => d.engine === run.id).length);
    }
    assert.deepEqual(report.severityCounts, { HIGH: 2, MEDIUM: 1, LOW: 4 });
    assert.deepEqual(report.qualityScore, { score: 67, grade: "D", penalty: 33, partialCoverage: false });
});
