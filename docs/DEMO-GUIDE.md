# Application Demonstration Guide

## 1. Purpose

This guide provides a repeatable demonstration of the Automated Code Quality Checker's main capabilities. It can be used during the project presentation, demonstration video recording, and final acceptance testing.

The examples are based on previously tested analysis scenarios.

## 2. Preparation

Before starting the demonstration:

- Make sure JDK 21 is installed.
- Open the final integrated project revision.
- Close any previous application instance.
- Start the application from the project root.
- Open the application in Chrome.
- Disable Demo Mode before submitting live source code.
- Make sure the browser zoom is set to 100%.
- Clear old analysis history if it is no longer needed.

Start the application using Windows PowerShell:

```powershell
.\mvnw.cmd spring-boot:run
```

Open:

```text
http://localhost:8080
```

Wait until the application has started successfully before submitting source code.

## 3. Application Introduction

Briefly explain that the application combines three independent detection engines:

| Engine | Responsibility |
| --- | --- |
| Java Compiler Engine | Syntax errors, semantic errors, and supported unsafe numeric conversions |
| Custom Logic Engine | Supported conditional, loop, array indexing, and arithmetic logic defects |
| PMD & CPD Engine | Code quality rules, documentation, naming, unused declarations, and duplication |

The application combines findings from these engines into a single report.

Submitted Java code is analyzed without being executed.

## 4. Demonstration 1 — Clean Java Source

Filename: `CleanSample.java`

```java
/**
 * A clean Java class.
 */
public class CleanSample {
}
```

Expected results:

| Property | Expected result |
| --- | --- |
| Total defects | 0 |
| Quality score | 100 |
| Grade | A |
| Coverage | Complete |
| Java Compiler | COMPLETED |
| Custom Logic | COMPLETED |
| PMD & CPD | COMPLETED |

Demonstrate:

- Source code submission.
- Dashboard quality score.
- Empty defect list.
- Successful execution of all three engines.
- Creation of a live history entry.

Explain that a score of 100 means no findings were produced by the configured checks. It does not guarantee that a program is free of every possible defect.

## 5. Demonstration 2 — Multiple Logic and Quality Defects

Filename: `LogicSample.java`

```java
public class LogicSample {
    void checkOrder(int[] quantities) {
        if (false) {
            System.out.println("Checking order");
        }
        for (int item = 0; item <= quantities.length; item++) {
            System.out.println(quantities[item]);
        }
        int pricePerItem = 100 / 0;
        int remainingItems = 10 % 0;
    }
}
```

Expected results:

| Property | Expected result |
| --- | --- |
| Total defects | 7 |
| HIGH | 2 |
| MEDIUM | 1 |
| LOW | 4 |
| Quality score | 67 |
| Grade | D |
| Coverage | Complete |

Expected findings:

| Finding | Line | Severity | Engine |
| --- | ---: | --- | --- |
| Missing documentation | 1 | LOW | PMD |
| Constant condition | 3 | LOW | Custom Logic |
| Potential array index out-of-bounds | 6 | MEDIUM | Custom Logic |
| Unused local variable | 9 | LOW | PMD |
| Division by zero | 9 | HIGH | Custom Logic |
| Unused local variable | 10 | LOW | PMD |
| Remainder by zero | 10 | HIGH | Custom Logic |

Demonstrate:

- Multiple findings from independent engines.
- Severity and category distributions.
- Selecting a finding to highlight its source location.
- Suggested solutions.
- Filtering by HIGH severity.
- Filtering by Logic category.
- Searching for division-related findings.
- Opening the detailed Analysis Report.

Explain that the source is syntactically valid, but it contains defects that ordinary compiler diagnostics do not necessarily identify.

## 6. Demonstration 3 — Unsafe Type Conversion

Filename: `ConversionSample.java`

```java
/**
 * Demonstrates an unsafe numeric conversion.
 */
public class ConversionSample {
    int checkConversion() {
        int number = 300;
        byte converted = (byte) number;
        return converted;
    }
}
```

Expected results:

| Property | Expected result |
| --- | --- |
| Total defects | 1 |
| Defect | Unsafe Type Conversion |
| Category | VARIABLE_DATA |
| Severity | HIGH |
| Location | Line 7 |
| Engine | Java Compiler |
| Quality score | 90 |
| Grade | A |
| Coverage | Complete |

Explain that Java permits the explicit cast, but the value 300 cannot be represented by a byte. The conversion produces 44, causing data loss.

Change:

```java
int number = 300;
```

To:

```java
int number = 100;
```

Analyze the corrected source again.

Expected result: no findings and a quality score of 100/A.

This demonstrates the difference between a provably unsafe conversion and a safe conversion.

## 7. Demonstration 4 — Findings from All Three Engines

Filename: `IntegrationSample.java`

```java
public class IntegrationSample {
    void check(int[] quantities) {

        int number = 300;

        byte converted = (byte) number;

        if (false) {
            System.out.println("Checking");
        }
        for (int i = 0; i <= quantities.length; i++) {
            System.out.println(quantities[i]);
        }


        int result = 100 / 0;

        int invalid = "Hello";
    }
}
```

Expected defect types include:

- Incompatible variable types from the Java Compiler Engine.
- Constant condition from the Custom Logic Engine.
- Potential array indexing error from the Custom Logic Engine.
- Division by zero from the Custom Logic Engine.
- Unused variables from PMD.
- Missing documentation from PMD.

The previously tested mixed integration scenario produced eight findings and a score of 65/D.

Verify the exact results of this demonstration source before recording or presenting it.

The unsafe conversion check may not run in this example because the incompatible type prevents successful compiler attribution. Demonstration 3 verifies unsafe conversion detection separately.

Explain that a compiler semantic error does not automatically prevent the other engines from returning independent findings.

## 8. Demonstration 5 — Malformed Source Recovery

Return to the original `LogicSample.java` from Demonstration 2.

Remove the semicolon from the final variable declaration:

```java
public class LogicSample {
    void checkOrder(int[] quantities) {
        if (false) {
            System.out.println("Checking order");
        }
        for (int item = 0; item <= quantities.length; item++) {
            System.out.println(quantities[item]);
        }
        int pricePerItem = 100 / 0;
        int remainingItems = 10 % 0
    }
}
```

Expected results:

| Property | Expected result |
| --- | --- |
| Total defects | 4 |
| HIGH | 2 |
| MEDIUM | 1 |
| LOW | 1 |
| Quality score | 73 |
| Grade | Unavailable |
| Coverage | Provisional |

Expected findings:

| Finding | Line | Engine |
| --- | ---: | --- |
| Constant condition | 3 | Custom Logic |
| Potential array index out-of-bounds | 6 | Custom Logic |
| Division by zero | 9 | Custom Logic |
| Missing semicolon | 10 | Java Compiler |

Expected engine statuses:

| Engine | Status |
| --- | --- |
| Java Compiler | PARTIAL |
| Custom Logic | PARTIAL |
| PMD & CPD | PARTIAL |

Demonstrate:

- Syntax error detection.
- Preservation of findings from intact source regions.
- Partial analysis warnings.
- Individual engine execution statuses.
- Provisional quality score without a letter grade.

Explain that the score increased from 67 to 73 because fewer checks could be completed. This does not mean that the malformed source is better than the original source.

## 9. Demonstration 6 — Duplicate Code Detection

Use a Java file containing repeated code blocks that meet the configured CPD threshold of 30 tokens.

Use the previously verified duplication sample from integration testing whenever available.

Demonstrate:

- Detection of duplicate code blocks.
- Duplicate occurrence locations.
- Maintainability classification.
- Suggested refactoring.
- Retention of duplication findings when PMD parsing fails but CPD can still tokenize the source.

Verify the selected duplication example before the presentation.

## 10. Demonstration 7 — Code Correction and Regression

Filename: `RegressionSample.java`

```java
/**
 * Demonstrates correction of detected defects.
 */
public class RegressionSample {
    int calculate() {
        int number = 300;
        byte converted = (byte) number;
        return converted / 0;
    }
}
```

Expected initial results:

| Property | Expected result |
| --- | --- |
| Unsafe Type Conversion | HIGH, line 7 |
| Division by Zero | HIGH, line 8 |
| Total defects | 2 |
| Quality score | 80/B |
| Coverage | Complete |

Correct the source:

```java
/**
 * Demonstrates correction of detected defects.
 */
public class RegressionSample {
    int calculate() {
        int number = 100;
        byte converted = (byte) number;
        return converted / 2;
    }
}
```

Expected corrected results:

| Property | Expected result |
| --- | --- |
| Total defects | 0 |
| Quality score | 100/A |
| Coverage | Complete |

Explain that each analysis uses the current source. Findings from earlier requests are not incorrectly carried into later reports.

## 11. Demonstration 8 — Analysis History and Comparison

Open the History page.

Demonstrate:

1. Saved analyses appear in chronological order, newest first.
2. Selecting an analysis restores its original source and report.
3. Two complete analyses can be compared.
4. The application displays score changes and finding differences.
5. Comparisons involving incomplete analyses display coverage warnings.

Compare the two complete `RegressionSample.java` analyses.

Expected comparison:

| Property | Expected result |
| --- | --- |
| Earlier score | 80/B |
| Later score | 100/A |
| Score change | +20 |
| Defect count change | -2 |
| Resolved findings | 2 |
| New findings | 0 |

Next, compare the complete and malformed versions of `LogicSample.java`.

Expected behavior:

- Numeric score change is unavailable.
- An incomplete-coverage warning is displayed.
- Findings are described using neutral earlier-only, later-only, and shared terminology.
- Missing findings are not automatically presented as resolved defects.

Explain that history is stored in memory and is cleared when the application restarts.

## 12. Demonstration 9 — JSON and PDF Export

Open a saved live analysis report.

Select **Export JSON**.

Demonstrate that the exported results contain:

- Analysis identification and filename.
- Detected findings.
- Severity and category counts.
- Quality score.
- Engine statuses.
- Analysis coverage.

Submitted source code is not included in the JSON report export.

Select **Download PDF**.

Open the generated PDF and demonstrate:

- Filename and analysis summary.
- Quality score and coverage.
- Engine execution information.
- Defect locations.
- Defect descriptions.
- Suggested solutions.

Export both a complete and a provisional report if time permits.

The provisional report must display the coverage limitation and must not assign a letter grade.

## 13. Demonstration 10 — Demo Mode

Enable Demo Mode.

The application automatically loads its predefined source and illustrative analysis results.

Expected results:

| Property | Expected result |
| --- | --- |
| Total defects | 7 |
| Quality score | 67/D |
| Result type | Illustrative demo |

Demonstrate:

- Automatic loading of the sample.
- Clear distinction between demo and live results.
- Navigation between application pages.
- Editing the demo source invalidates its associated illustrative report.
- Disabling Demo Mode restores the previous live analysis state.
- Demo results do not create live history entries.

Explain that Demo Mode provides an illustrative example. It does not replace live analysis.

## 14. Demonstration 11 — User Interface

Briefly demonstrate:

- Expanded and collapsed sidebar.
- Dashboard.
- Code Analyzer.
- Analysis Report.
- History page.
- Source file upload.
- Source editor scrolling.
- Defect highlighting.
- Search and filtering.
- Responsive layout.

Use the actual application rather than screenshots wherever practical.

## 15. Quality Score Explanation

The application calculates the quality score using severity penalties.

```text
Score = max(0, 100 - (10 × HIGH + 5 × MEDIUM + 2 × LOW))
```

| Severity | Penalty |
| --- | ---: |
| HIGH | 10 |
| MEDIUM | 5 |
| LOW | 2 |

Complete assessments receive a letter grade.

Provisional assessments display a numeric score based on available findings without a letter grade.

Unavailable assessments display neither a numeric score nor a letter grade.

The score is an internal project metric, not a guarantee of complete software correctness.

## 16. Additional Assignment Requirements

The main demonstration scenarios do not individually exercise every assignment requirement.

For a comprehensive demonstration video, prepare additional verified examples covering:

- Undefined variables.
- Uninitialized variables.
- Missing return statements.
- Unreachable code.
- Empty conditional branches.
- Statically detectable infinite loops.
- Poor naming conventions.
- Excessively nested conditions.
- Long methods.
- Excessive method parameters.
- Missing or insufficient documentation.
- Unclosed quotation marks and brackets.
- Invalid method declarations.

Representative automated test evidence for all 22 assignment requirements is documented in [TESTING.md](TESTING.md).

Use separate examples when combining defects would prevent a detection engine from completing its analysis.

## 17. Recommended Presentation Sequence

| Stage | Content | Suggested duration |
| --- | --- | --- |
| Introduction | Problem, objectives, and three engines | 1 minute |
| Clean analysis | Baseline and complete coverage | 30 seconds |
| Logic and quality analysis | Multiple findings, locations, and filters | 1 minute |
| Compiler and unsafe conversion | Semantic errors and legal but unsafe casts | 1 minute |
| Malformed source recovery | Partial results and provisional scoring | 1 minute |
| Maintainability | Duplicate code and PMD rules | 1 minute |
| Correction and comparison | Improved score and resolved findings | 1 minute |
| Report export | JSON and PDF | 30 seconds |
| Demo Mode and interface | Navigation and illustrative results | 30 seconds |
| Testing and limitations | Regression results and supported scope | 1 minute |

Estimated live demonstration duration: approximately 8–9 minutes.

Adjust the duration to the presentation time allocated by the instructor.

## 18. Testing Summary

The final integration regression run on 18 December 2026 produced:

- 723 passing Java tests.
- 2 passing JavaScript tests.
- 725 passing automated tests in total.
- Zero test failures.
- Successful Maven build and JAR packaging.
- Supporting test evidence for all 22 assignment requirements.
- Successful targeted manual syntax verification.

Browser layout checks and manual integration tests were performed separately.

## 19. Important Limitations to Explain

- The application analyzes individual Java files rather than complete projects.
- External project dependencies may be unavailable.
- Static analysis cannot detect every runtime or business-logic defect.
- Detection depends on supported rules and source patterns.
- Some checks cannot run when source code is malformed.
- Unsafe conversion detection requires successful compiler attribution.
- History is stored in memory.
- The application is intended for trusted local use.
- Physical mobile-device and sustained-load testing remain limited.

## 20. Final Demonstration Checklist

Before recording the video or presenting:

- [ ] Use the final team-approved integrated revision.
- [ ] Confirm that the application starts successfully.
- [ ] Confirm that all three detection engines are enabled.
- [ ] Prepare and verify demonstration source files.
- [ ] Check expected scores and findings.
- [ ] Verify the duplication sample.
- [ ] Verify additional maintainability examples.
- [ ] Confirm complete and provisional reporting.
- [ ] Verify history and comparison.
- [ ] Verify JSON and PDF exports.
- [ ] Confirm Demo Mode isolation.
- [ ] Prepare backup screenshots.
- [ ] Make sure every team member understands their contribution.
- [ ] Confirm that the video covers the required software capabilities.
- [ ] Confirm that documentation and presentation slides reflect the final implementation.