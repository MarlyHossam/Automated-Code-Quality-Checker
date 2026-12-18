# Testing and Quality Assurance

## 1. Purpose

This document records the testing activities performed on the Automated Code Quality Checker. It covers assignment requirements, automated regression testing, manual integration testing, boundary cases, error recovery, and known testing limitations.

The objective is to verify that the application detects supported Java defects, produces accurate reports, and handles incomplete analysis without presenting misleading results.

## 2. Testing Environment

| Component | Environment |
| --- | --- |
| Operating system | Windows |
| Java | JDK 21.0.11 |
| Maven | 3.9.14 through Maven Wrapper |
| Spring Boot | 3.5.14 |
| JavaParser | 3.27.1 |
| PMD and CPD | 7.20.0 |
| OpenPDF | 2.0.3 |
| Java testing | JUnit 5 and AssertJ |
| JavaScript testing | Node.js test runner |
| Browser testing | Chrome and browser viewport emulation |
| Application address | http://localhost:8080 |
| Final regression date | 18 December 2026 |

## 3. Testing Strategy

The project uses several testing levels.

### 3.1 Unit Testing

Individual components are tested independently, including:

- Compiler diagnostic classification.
- Source-location resolution.
- Java numeric semantics.
- Unsafe numeric conversion detection.
- Custom Logic rules.
- PMD quality rules.
- CPD duplication detection.
- Quality scoring.

### 3.2 Integration Testing

Integration tests verify that components work together correctly, including:

- Communication between the REST API and detection engines.
- Aggregation of findings from multiple engines.
- Engine attribution and finding deduplication.
- Independent engine failure handling.
- Analysis history and comparison.
- JSON response generation.
- PDF report generation.

### 3.3 System Testing

The running application is tested through its web interface using representative Java source files.

System testing covers source submission, file upload, defect visualization, filtering, scoring, analysis history, comparison, report export, and Demo Mode.

### 3.4 Regression Testing

Existing tests are executed after implementation changes to identify unintended changes in previously working functionality.

The final regression suite includes tests developed throughout the implementation and integration phases.

### 3.5 Boundary and Negative Testing

Boundary and negative tests cover:

- Invalid and maximum-length filenames.
- Blank and oversized source submissions.
- Invalid JSON requests.
- Numeric conversion boundaries.
- CPD token thresholds.
- Conditional nesting thresholds.
- Method length thresholds.
- Parameter count thresholds.
- Malformed Java source.
- Unknown values and unsupported analysis patterns.
- Engine failures and timeouts.

## 4. Assignment Requirements Traceability Matrix

The following matrix maps the 22 defect requirements specified in the project guidelines to their responsible detection engines and representative test evidence.

The matrix records requirement-level evidence. It does not imply that every possible instance of a defect can be detected.

### 4.1 Syntax and Compilation Errors

| ID | Requirement | Engine | Representative test evidence |
| --- | --- | --- | --- |
| A01 | Missing semicolons or brackets | Java Compiler | `detectsMissingSemicolon`; `mapsInvestigatedCompilerError`, cases 1 and 2; `classifiesCompilerDiagnostic` |
| A02 | Unclosed parentheses, brackets or quotation marks | Java Compiler | `mapsInvestigatedCompilerError`, case 3; `classifiesCompilerDiagnostic`; targeted manual quotation and square-bracket tests |
| A03 | Invalid variable or function declarations | Java Compiler | `mapsInvestigatedCompilerError`, cases 4 and 8; `classifiesCompilerDiagnostic`; targeted manual method declaration test |

Relevant test classes:

- `JavaCompilerAnalyzerTests`
- `CompilerDiagnosticRulesTests`
- `CompilerActivationApiTests`
- `JavaCompilerReliabilityTests`

### 4.2 Variable and Data Handling Errors

| ID | Requirement | Engine | Representative test evidence |
| --- | --- | --- | --- |
| B01 | Unused variables | PMD | `reportsAnUnusedLocalExactlyOnce`; `reportsAnUnusedPrivateField` |
| B02 | Undefined variables | Java Compiler | `mapsInvestigatedCompilerError`, case 5; API scenario `undefined variable` |
| B03 | Uninitialized variables | Java Compiler | `mapsInvestigatedCompilerError`, case 6; API scenario `uninitialized variable` |
| B04 | Variables declared but never used | PMD | `reportsEachUnusedDeclarationInItsOwnLocation`; `leavesUsedLocalsAndFieldsAlone` |
| B05 | Incorrect variable types | Java Compiler | `detectsIncompatibleTypes`; `mapsInvestigatedCompilerError`, case 7 |
| B06 | Unsafe type conversions | Java Compiler | `reportsProvenLoss`; `skipsExactOrUnprovenConversions`; `neverUsesStaleOrUnrelatedValues` |

Relevant test classes:

- `JavaCompilerAnalyzerTests`
- `CompilerActivationApiTests`
- `UnsafeTypeConversionTests`
- `UnsafeTypeConversionReliabilityTests`
- `UnsafeTypeConversionIntegrationTests`
- `JavaNumericSemanticsTests`
- `NumericValueTests`
- `PmdCpdAnalyzerTests`
- `PmdQualityRegressionTests`

Requirements B01 and B04 overlap in the assignment wording and are addressed by the same unused-declaration detection capability.

### 4.3 Logic and Programming Errors

| ID | Requirement | Engine | Representative test evidence |
| --- | --- | --- | --- |
| C01 | Incorrect conditional expressions | Custom Logic / Java Compiler | `detectsConstantAndContradictoryConditions` |
| C02 | Dead code | Custom Logic / Java Compiler | `locatesDeadTernaryArm`; `leavesCompilerDetectedUnreachableCodeToTheCompilerEngine`; compiler case 15 |
| C03 | Empty conditional branches | PMD | `reportsExactlyOneEmptyConditionalBranch`; `reportsBothEmptyBodiesOfTheSameConditional` |
| C04 | Statically detectable infinite loops | Custom Logic | `detectsNonterminatingLoops`; `acceptsLoopsWithPossibleExits` |
| C05 | Missing return statements | Java Compiler | `mapsInvestigatedCompilerError`, case 13; API scenario `missing return` |
| C06 | Incorrect loop conditions | Custom Logic | `detectsAnUpdateThatMovesAwayFromTheBound`; `keepsReportingAnAccessThatIsNotProtected` |
| C07 | Possible division by zero | Custom Logic | `detectsIntegerZeroFromLocalsAndExpressions`; `skipsUnknownOrFloatingPointDivisorsAndReassignedLocals` |

Relevant test classes:

- `CustomLogicRuleTests`
- `CustomLogicStatusTests`
- `CustomLogicRecoveryTests`
- `CustomLogicRecoveryIntegrationTests`
- `RecoveryScopeTests`
- `JavaCompilerAnalyzerTests`
- `AnalysisApplicationTests`
- `CompilerActivationApiTests`
- `PmdCpdAnalyzerTests`
- `PmdConditionalRegressionTests`

### 4.4 Quality and Maintainability Issues

| ID | Requirement | Engine | Representative test evidence |
| --- | --- | --- | --- |
| D01 | Duplicate code blocks | CPD | `reportsTwoBlocksSeparatedByUnrelatedStatementsInOneMethod`; `usesTheActualCpdTokenBoundary` |
| D02 | Missing or insufficient documentation | PMD | `reportsMissingJavadocAtTheDeclaration`; `distinguishesEmptyJavadocFromMissingJavadoc`; `consolidatesRequiredTagProblems` |
| D03 | Poor naming conventions | PMD | `reportsNamingViolationsForEverySupportedDeclarationKind` |
| D04 | Excessive nested conditions | PMD | `reportsTheFirstConditionalAtTheInclusiveDepthThreshold` |
| D05 | Functions that are too long | PMD | `appliesTheInclusiveNcssThreshold` |
| D06 | Too many function parameters | PMD | `reportsFormalParameterCountsAboveSix` |

Relevant test classes:

- `PmdCpdAnalyzerTests`
- `PmdCpdDuplicationTests`
- `PmdDocumentationTests`
- `OrdinaryCommentTests`
- `PmdConditionalRegressionTests`
- `PmdQualityRegressionTests`

### 4.5 Requirements Coverage Summary

| Category | Requirements | Requirements with supporting evidence |
| --- | ---: | ---: |
| Syntax and Compilation | 3 | 3 |
| Variable and Data Handling | 6 | 6 |
| Logic and Programming | 7 | 7 |
| Quality and Maintainability | 6 | 6 |
| Total | 22 | 22 |

All 22 listed requirements have corresponding implementation and supporting test evidence.

The evidence review included test method inventories, inspection of selected compiler test implementations and parameterized inputs, previous regression results, and targeted manual verification.

Not every automated test assertion was independently reinspected during the final documentation review.

## 5. Automated Regression Results

The final integration regression run was completed on 18 December 2026.

| Test suite | Passed | Failures | Errors | Skipped |
| --- | ---: | ---: | ---: | ---: |
| Maven / Java | 723 | 0 | 0 | 0 |
| JavaScript | 2 | 0 | 0 | 0 |
| Total | 725 | 0 | 0 | 0 |

The Maven build completed successfully, including executable JAR packaging.

JavaScript syntax checks also completed successfully.

Browser layout checks were performed separately and are not included in the total of 725 automated tests.

### 5.1 Running Java Tests

From the project root on Windows:

```powershell
.\mvnw.cmd clean verify
```

On Linux or macOS:

```bash
./mvnw clean verify
```

Maven test reports are generated under:

```text
target/surefire-reports/
```

### 5.2 Running JavaScript Tests

```powershell
node --test src/test/js/demo-data.test.mjs
```

### 5.3 JavaScript Syntax Validation

```powershell
node --check src/main/resources/static/js/app.js
node --check src/main/resources/static/js/demo-data.js
node --check src/test/js/check-layout.js
```

These checks validate JavaScript syntax and are separate from the automated test count.

## 6. Manual Integration Testing

The following scenarios were executed using the integrated application.

| ID | Scenario | Expected outcome | Actual outcome | Result |
| --- | --- | --- | --- | --- |
| MT01 | Mixed compiler, logic and PMD defects | Findings retained from all three engines | 8 findings, 65/D | PASS |
| MT02 | Unsafe numeric conversion | Detect provable range loss | 1 HIGH finding, 90/A | PASS |
| MT03 | Severely malformed Java source | Preserve compiler findings and report incomplete coverage | 4 HIGH syntax findings, 60 provisional | PASS |
| MT04 | Duplicate code with syntax error | Preserve CPD results despite PMD parsing failure | 2 findings, 85 provisional | PASS |
| MT05 | Unsafe conversion and division by zero | Report both independent defects | 2 HIGH findings, 80/B | PASS |
| MT06 | Correct both defects from MT05 | Remove previous findings | 0 findings, 100/A | PASS |
| MT07 | Introduce a syntax error after MT06 | Report current syntax error without stale findings | 1 HIGH finding, 90 provisional | PASS |
| MT08 | Four independent API requests | Return separate analysis IDs and correct findings | Four successful, distinct responses | PASS |
| MT09 | Reopen saved analysis | Restore the correct source and report | Source and findings restored | PASS |
| MT10 | Compare complete analyses | Display valid score and finding differences | Correct comparison results | PASS |
| MT11 | Compare complete and incomplete analyses | Suppress numeric score change and explain limitations | Correct incomplete comparison behavior | PASS |
| MT12 | Export JSON | Preserve findings, scores and engine coverage | Export verified against displayed results | PASS |
| MT13 | Export PDF | Generate readable and consistent report | Report content and layout verified | PASS |
| MT14 | Demo Mode isolation | Keep illustrative results separate from live history | Demo results isolated | PASS |
| MT15 | Responsive desktop navigation | Allow navigation without hiding essential controls | Manual and browser checks passed | PASS |

MT08 is a request-isolation smoke test. It is not a controlled simultaneous-load or scalability benchmark.

## 7. Final Targeted Syntax Verification

Three additional manual scenarios were executed on 18 December 2026 to supplement the existing compiler test evidence.

### 7.1 MT16 — Unclosed Quotation Marks

Filename: `QuotationSample.java`

```java
class QuotationSample {
    String message = "Hello;
}
```

Expected outcome:

- HIGH syntax finding on line 2.
- Diagnostic identifying an unclosed string literal.
- Provisional score without a letter grade.

Actual outcome:

| Property | Result |
| --- | --- |
| Defect name | Java Syntax Error |
| Description | unclosed string literal |
| Severity | HIGH |
| Line | 2 |
| Detection engine | Java Compiler |
| Total defects | 1 |
| Quality score | 90 |
| Coverage | Provisional |
| Letter grade | Unavailable |
| Execution time | 427 ms |

Result: PASS.

The compiler returned partial results. Custom Logic and PMD & CPD did not complete successfully. The precise unsuccessful PMD & CPD status was not established from the captured screenshot.

### 7.2 MT17 — Unclosed Square Bracket

Filename: `BracketSample.java`

```java
class BracketSample {
    int[] numbers = new int[5;
}
```

Expected outcome:

- HIGH syntax finding on line 2.
- Diagnostic indicating a missing closing square bracket.
- Provisional score without a letter grade.

Actual outcome:

| Property | Result |
| --- | --- |
| Defect name | Missing Expected Token |
| Description | `']' expected` |
| Severity | HIGH |
| Line | 2 |
| Detection engine | Java Compiler |
| Total defects | 1 |
| Quality score | 90 |
| Coverage | Provisional |
| Letter grade | Unavailable |
| Java Compiler status | PARTIAL |
| Custom Logic status | FAILED |
| PMD & CPD status | PARTIAL |

Result: PASS.

### 7.3 MT18 — Invalid Method Declaration

Filename: `DeclarationSample.java`

```java
class DeclarationSample {
    int calculate( {
        return 10;
    }
}
```

Expected outcome:

- At least one HIGH syntax finding.
- Diagnostic identifying invalid declaration syntax.
- Provisional score without a letter grade.

Actual outcome:

| Property | Result |
| --- | --- |
| Defect name | Invalid Java Syntax |
| Description | illegal start of type |
| Severity | HIGH |
| Line | 2 |
| Detection engine | Java Compiler |
| Total defects | 1 |
| Quality score | 90 |
| Coverage | Provisional |
| Letter grade | Unavailable |
| Execution time | 90 ms |
| Java Compiler status | PARTIAL |
| Custom Logic status | FAILED |
| PMD & CPD status | PARTIAL |

Result: PASS.

All three targeted syntax scenarios produced the expected defect classification and incomplete-coverage behavior.

## 8. Cross-Engine Error Recovery

The detection engines operate independently. A failure in one engine must not automatically discard usable results from another engine.

The following behaviors were verified through automated and manual testing.

| Scenario | Verified behavior |
| --- | --- |
| Compiler reports semantic errors | Custom Logic and PMD can still return independent findings |
| Compiler reports syntax errors | Available syntax findings are retained |
| JavaParser recovers intact source regions | Reliable logic findings can still be reported |
| Damaged control-flow context | Speculative logic findings are avoided |
| PMD cannot parse tokenizable Java | CPD duplication findings can still be retained |
| CPD fails while PMD succeeds | Available PMD findings are retained |
| One engine throws an exception | Other usable engine results are preserved |
| One engine exceeds the waiting budget | Timeout status is reported |
| No engine provides usable results | Quality score and grade are unavailable |

Representative test classes:

- `AnalysisFeatureTests`
- `CustomLogicRecoveryTests`
- `CustomLogicRecoveryIntegrationTests`
- `RecoveryScopeTests`
- `PmdCpdOutcomeTests`
- `PmdCpdStatusTests`
- `PmdCpdServiceTests`
- `QualityCoverageTests`

## 9. Quality Score Verification

The quality score uses the following penalties:

| Severity | Penalty |
| --- | ---: |
| HIGH | 10 |
| MEDIUM | 5 |
| LOW | 2 |

The formula is:

```text
Score = max(0, 100 - (10 × HIGH + 5 × MEDIUM + 2 × LOW))
```

Representative verified scenarios:

| HIGH | MEDIUM | LOW | Coverage | Expected score | Expected grade |
| ---: | ---: | ---: | --- | ---: | --- |
| 0 | 0 | 0 | Complete | 100 | A |
| 1 | 0 | 0 | Complete | 90 | A |
| 2 | 0 | 0 | Complete | 80 | B |
| 2 | 1 | 4 | Complete | 67 | D |
| 2 | 1 | 5 | Complete | 65 | D |
| 1 | 0 | 0 | Partial | 90 | Unavailable |
| 0 | 0 | 0 | Partial with usable results | 100 | Unavailable |
| 0 | 0 | 0 | No usable results | Unavailable | Unavailable |

Incomplete assessments must not receive a letter grade.

Numeric score differences are available only when both compared analyses have complete coverage.

These behaviors are covered by `QualityCoverageTests`, `AnalysisFeatureTests`, `HistoryApiTests`, and manual integration testing.

## 10. Defect Reporting Verification

Selected compiler and API integration tests explicitly verify:

- Defect name.
- Defect category.
- Severity.
- Submitted filename.
- Line number.
- Column number.
- Diagnostic description.
- Nonempty suggested solution.
- Detection engine attribution.
- Severity and category counts.
- Engine execution status.
- Quality score and coverage.

Report consistency was additionally checked through saved analysis history, JSON responses, and exported PDF documents.

## 11. Reliability and Input Handling

The automated test suite includes checks for:

| Area | Verified test scope |
| --- | --- |
| Request isolation | Repeated and concurrent analysis calls |
| History ordering | Analysis timestamps, tie handling and capacity |
| Finding deduplication | Genuine duplicates removed while distinct findings are retained |
| Source locations | Line endings, tabs, Unicode and unavailable columns |
| Filename preservation | Original valid filenames retained |
| Input validation | Invalid filenames, blank source, malformed JSON and size limits |
| Source logging | Submitted source excluded from tested logging paths |
| Compiler execution safety | Submitted Java methods are not executed and class files are not generated |
| PDF compatibility | Supported Unicode and plain ASCII report content |
| Demo consistency | Predefined source and illustrative results remain consistent |

The application is designed for trusted local use. These tests do not constitute a complete security audit or guarantee safe deployment to an untrusted public environment.

## 12. Frontend Verification

Frontend testing included:

- Dashboard and report consistency.
- Defect selection and source highlighting.
- Severity, category and text filtering.
- File upload and filename handling.
- Expanded and collapsed desktop navigation.
- Keyboard interaction.
- Desktop viewport checks at 1366 × 768 and 1920 × 1080.
- Short viewport and mobile layout emulation.
- Demo Mode activation and deactivation.
- Restoration of the previous live analysis state.
- Prevention of stale illustrative reports after demo source editing.
- History navigation and analysis comparison.
- JSON and PDF report export.

Physical mobile-device testing was not completed. Mobile layout verification was performed through browser emulation.

## 13. Testing Limitations

The following limitations remain:

- The application analyzes individual Java files rather than complete projects.
- External dependencies may prevent complete compiler analysis.
- Static analysis cannot identify every possible runtime or business-logic defect.
- Detection is limited to implemented rules and supported source patterns.
- Unsafe numeric conversion detection requires successful compiler attribution and supported operand values.
- Malformed source can prevent complete analysis.
- Automated test counts do not establish source-code coverage percentages.
- Requirement-level evidence does not establish defect detection accuracy, precision or recall across arbitrary Java programs.
- Sustained-load performance has not been comprehensively evaluated.
- Cross-browser and physical mobile-device testing remain limited.
- No comprehensive external security or penetration testing has been performed.

## 14. Final Assessment

The final integration regression run passed all 725 automated tests, consisting of 723 Java tests and two JavaScript tests.

The assignment requirements review identified supporting evidence for all 22 listed defect requirements. The three additional targeted syntax scenarios also passed.

Manual integration testing verified cross-engine analysis, malformed-source handling, scoring, history, comparison, exports, and Demo Mode behavior.

No new confirmed implementation defects were identified during the final documentation and requirements review.

The application meets the tested functional scope of the assignment, subject to the limitations documented above.

For demonstration scenarios and presentation preparation, see
[Application Demonstration Guide](docs/DEMO-GUIDE.md).