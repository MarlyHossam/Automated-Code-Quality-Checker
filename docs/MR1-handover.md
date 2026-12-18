# Java Compiler Engine and MR1 handover

**For Zyad and QA · 12 December 2026 · Owner Marly**

Review `fixingJavaCompiler` against `PMD_Zyad`. The tested integration base was `ad21c088940939f7bac010c6a60600b70802de69`. The numeric foundation checkpoint is `cc7b84cc045a49b3ddf5c8c3fd1869ee0a73eac8`.

## What the compiler reports

The existing engine reports javac syntax, variable/data and logic errors in a single Java 21 source file. MR1 adds a check for legal explicit primitive casts whose known operand is outside the destination integral range or loses a fractional part. This is the team's agreed working scope. The original assignment specification was unavailable, so the severity and any broader conversion requirements still need confirmation.

```java
class Sample {
    int check(int input) {
        int n = 300;
        byte first = (byte) n;         // MR1, 300 becomes 44
        n = 100;
        byte second = (byte) n;        // exact
        byte third = (byte) input;     // unknown
        return first + second + third + (int) 3.75; // MR1, 3.75 becomes 3
    }
}
```

Expect two **Unsafe Type Conversion** findings. Each identifies the original value and type, destination type, converted result and corrective guidance. The one-based position is the opening parenthesis. The service assigns `JAVA_COMPILER`. The category is `VARIABLE_DATA` and the provisional severity is `HIGH`. Two retained HIGH findings alone give 80/B. In a separate file, `class Bad { byte b = 300; }` should produce only **Incompatible Types**.

## Files and responsibilities

Paths below are relative to `src/main/java/com/codequality/checker/` for production and `src/test/java/com/codequality/checker/` for tests.

| Production path | Change and role |
| --- | --- |
| `analyzer/numeric/NumericType.java` | Added primitive type metadata and integral bounds |
| `analyzer/numeric/NumericValue.java` | Added immutable validated values preserving integral, float and double widths |
| `analyzer/numeric/JavaNumericSemantics.java` | Added promotion, arithmetic, shift, conversion and loss calculations |
| `analyzer/compiler/JavacNumericEvaluator.java` | Added adapter for attributed types, constants, assignments and operators |
| `analyzer/compiler/UnsafeTypeConversionScanner.java` | Added request-local traversal, state invalidation, reporting and coverage handling |
| `analyzer/compiler/JavaCompilerAnalyzer.java` | Added the scanner call after error-free attribution on the existing task |

The test files in the next table were added. Documentation changes comprise the Java Compiler Engine section in `README.md` and this new `docs/MR1-handover.md`.

## Permanent test evidence

Run `.\mvnw.cmd clean verify` from the repository root on JDK 21. The tested branch passed all 570 cases with zero failures, errors or skips.

| Suite | Tests |
| --- | ---: |
| Unchanged baseline suites | 377 |
| `analyzer/numeric/NumericValueTests.java` | 9 |
| `analyzer/numeric/JavaNumericSemanticsTests.java` | 69 |
| `analyzer/compiler/UnsafeTypeConversionTests.java` | 69 |
| `analyzer/compiler/UnsafeTypeConversionReliabilityTests.java` | 38 |
| `analyzer/compiler/UnsafeTypeConversionIntegrationTests.java` | 8 |
| Total | 570 |

For a focused rerun use `.\mvnw.cmd "-Dtest=UnsafeTypeConversion*Tests" test`. The original acceptance run had 22 missing-finding failures. All 69 acceptance cases now pass with the original assertions.

## Evaluation boundaries

- The engine reuses one in-memory javac task with annotation processing disabled and restricted lookup paths. It neither executes submitted code nor generates submitted classes. Any javac error keeps the file on the original diagnostic path and prevents MR1 scanning.
- The scanner resolves declarations by Java element identity. It processes literals, character values, compile-time constants, copies, straight-line assignments, supported compound updates, prefix/postfix mutations, arithmetic, bitwise expressions and nested casts. Assignment conversion happens before storing a value. Each nested conversion supplies its actual result to the next operation.
- An unsupported expression can contain a relevant cast or mutation. Its children are visited, but the last child's value cannot stand in for a method result or array element. Unknown writes invalidate previous values. Methods, classes and lambdas have separate environments.
- Branch joins discard mutable facts, even for some unaffected locals. Loops, switch, try, conditional expressions and short-circuit regions suppress mutable tracking. Literal and constant casts can still be reported. The scanner does not prove path reachability. Mutable fields, general return values and array contents remain unknown.
- Only finite operands with range loss or fractional truncation generate MR1. Range loss takes precedence. Reference casts, direct NaN/infinity conversions, general precision changes, implicit narrowing and standalone arithmetic overflow are outside current reporting scope.
- The scanner limits traversal depth to 128. Excessive depth, missing locations or an internal scanner failure can produce partial coverage while retaining earlier findings. The scanner respects interruption. An already interrupted thread can fail earlier during javac initialization. The service timeout limits waiting.

## Independent checks outside the permanent suite

Temporary Java 21 fixtures passed 469 conversion comparisons, 2,916 arithmetic and shift comparisons, and 36 scanner scenarios. Separate checks verified scanner cancellation and subsequent recovery. These fixtures are excluded from the 570 tests.

On the live application, 15 analysis requests returned HTTP 200 with 17 expected findings. All 15 saved reports and PDF contents matched, four comparisons passed, and clearing history returned 204. Malformed Java retained its engine-specific partial or failed coverage. A missing external package retained partial compiler coverage.

Headless Chrome 158 verified the three implemented engines, two MR1 cards on line 67 at columns 16 and 28, editor scrolling and highlighting, score 80/B, severity chart, category totals, search and filters. A safe resubmission cleared the selection and findings and scored 100/A. History restored the source and showed two resolved findings and a 20-point increase. The downloaded JSON retained both findings. The downloaded one-page PDF rendered legibly with both positions and solutions. Engine attribution appears in the report and exports. The analyzer cards omit the engine name.

Four alternating and twelve concurrent live requests retained independent IDs, results and saved sources. A 199,990-character source with 1,000 updates and whitespace padding completed all three engines in 1,149 ms and produced MR1 plus PMD's long-method finding. This single run is a bounded check. Nine invalid HTTP requests returned 400 with readable errors and no history additions.

## Integration checklist

1. Zyad should fetch the current target and review both branch diffs. Use `PMD_Zyad` as the PR base. Preserve both MR1 commits, including the numeric foundation. The verified base did not include Mahmoud's separate `eeba03b` remediation.
2. Integrate the two remediation branches under team review. Mahmoud owns Custom Logic. It does not consume the new numeric package. Any migration is optional and requires separate coordination and regression verification. Zyad owns PMD/CPD. Services, DTOs, scoring, deduplication, frontend, history, reporting and dependencies were unchanged.
3. Run the full Maven suite on the combined result. Account for new teammate tests separately. Check all three engines at `GET /api/engines` and use live mode for QA.
4. Check the example above and safe/unknown variants. Verify two identical casts on one line survive deduplication and `(byte)(short)40000` reports both 40000 to -25536 and -25536 to 64. Check `(byte)Math.min(input, 300)` stays unknown. Confirm a syntax error retains partial coverage.
5. Combine an unused local named `spare`, a literal true condition and an unsafe cast. Check each engine's attribution. Compare unsafe and corrected submissions, reopen history and inspect JSON and PDF positions.

**Readiness** — Ready for review and integration within the agreed scope. Combined-branch behavior remains to be verified by Zyad and QA.


## Final integration update — 18 December 2026

The Java Compiler Engine and MR1 functionality have been integrated with the Custom Logic and PMD & CPD engines.

Final integration testing confirmed:

- Unsafe numeric conversions are correctly detected and attributed to the Java Compiler Engine.
- Safe conversions do not generate false findings in the tested scenarios.
- Compiler and Custom Logic findings can coexist in the same analysis.
- Malformed Java source produces appropriate coverage warnings and provisional scores.
- Corrected submissions do not retain previous findings.
- History, comparison, JSON and PDF reporting preserve analysis results.

The final integrated application passed 723 Maven tests and two JavaScript regression tests, with no failures, errors or skipped tests.

The original MR1 detection scope and limitations remain unchanged. The 570-test result documented above refers to the earlier MR1 development checkpoint.

The final integration changes have been committed locally. Publication remains subject to team review and approval.