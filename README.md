# Automated Code Quality Checker

## Project Overview

The Automated Code Quality Checker is a web-based static analysis tool developed for the SWE314 Software Quality Assurance & Evolution course at Misr International University.

The application analyzes Java source code to identify programming errors, potential logic defects, and maintainability issues. It combines three independent detection engines and presents their findings in a unified report containing defect categories, severity levels, source locations, descriptions, and suggested solutions.

Users can paste Java source code or upload a `.java` file, review detected defects, compare previous analyses, and export reports. Submitted Java code is analyzed without being executed.

## Problem Statement

Manual code inspection can be time-consuming, particularly when developers need to identify several types of defects within the same source file. The effectiveness of manual inspection also depends on the reviewer's experience and available time.

The Automated Code Quality Checker addresses this problem by applying repeatable static analysis checks and presenting the results in a consistent format. It supports developers during code review but does not replace manual inspection or runtime testing.

## Project Objectives

- Detect Java programming defects during development.
- Reduce repetitive manual code inspection.
- Classify findings by category and severity.
- Identify defect locations and provide suggested solutions.
- Support code readability and maintainability.
- Provide consistent and accessible analysis reports.
- Report analysis limitations when complete coverage cannot be achieved.

## Main Features

| Feature | Description |
| --- | --- |
| Dashboard | Displays quality scores, defect counts, severity distributions, defect categories, and engine availability. |
| Code Analyzer | Accepts pasted Java source or uploaded Java files and displays detected defects alongside the source code. |
| Interactive Editor | Provides syntax highlighting, line numbers, scrolling, and source-line highlighting when a finding is selected. |
| Analysis Report | Displays detailed findings, engine attribution, severity, locations, suggested solutions, and analysis coverage. |
| Search and Filtering | Filters findings by severity, category, and search terms. |
| Analysis History | Stores and reopens the 50 most recent live analyses in server memory. |
| Analysis Comparison | Compares findings and quality scores between saved analyses when coverage permits. |
| JSON Export | Downloads structured analysis results without including the submitted source code. |
| PDF Export | Generates readable reports for saved live analyses. |
| Demo Mode | Provides a predefined analysis example without submitting source to the live analysis API. |
| Responsive Navigation | Provides collapsible desktop navigation and a mobile navigation menu. |
| Partial Analysis | Retains usable findings when some analysis checks cannot be completed. |

## Detection Engines

The application integrates three detection engines. Each engine analyzes the submitted source independently and returns its findings to the shared Analysis Service.

| Engine | Technology | Status |
| --- | --- | --- |
| Java Compiler Engine | Java Compiler API (javac) | Implemented |
| Custom Logic Engine | JavaParser | Implemented |
| PMD & CPD Engine | PMD and Copy/Paste Detector | Implemented |

### 1. Java Compiler Engine

The Java Compiler Engine analyzes Java 21 source using an in-memory compiler task. It performs syntax analysis and, when parsing succeeds, semantic analysis.

Annotation processing is disabled, dependency lookup paths are restricted, and submitted source is neither executed nor compiled into generated class files.

Supported findings include:

- Missing semicolons, brackets, parentheses, and other expected tokens.
- Invalid Java declarations and syntax.
- Undefined variables, types, methods, and other symbols.
- Uninitialized variables detectable by the compiler.
- Incompatible variable types.
- Duplicate declarations and invalid assignments.
- Missing return statements.
- Compiler-detected unreachable statements.
- Invalid method or constructor arguments.
- Public type and filename mismatches.
- Unsafe primitive numeric conversions within the supported MR1 scope.

The engine reports compiler errors as high-severity findings and uses compiler diagnostics to identify source locations. When a location cannot be recovered, other valid findings are retained and incomplete coverage is reported.

#### Unsafe Type Conversion — MR1

MR1 detects explicit primitive numeric casts that are legal in Java but cause provable range loss or fractional truncation.

Examples:

```java
byte first = (byte) 300;
int second = (int) 3.75;
```

The first conversion produces 44 instead of 300. The second produces 3 instead of 3.75.

Safe conversions such as `(byte) 100` do not produce findings. Conversions with unknown operand values are not reported unless data loss can be established.

The implementation uses attributed compiler trees, known local values, and Java numeric semantics to evaluate supported expressions and conversions.

MR1 runs after error-free compiler attribution. It does not attempt to report unsafe conversions when compilation errors prevent this stage.

Further implementation details, evaluation evidence, and limitations are available in [MR1-handover.md](docs/MR1-handover.md).

### 2. Custom Logic Engine

The Custom Logic Engine uses JavaParser to examine the abstract syntax tree of Java source code and identify supported programming patterns that may compile successfully but behave incorrectly.

Supported checks include:

- Constant and supported contradictory conditional expressions.
- Dead branches associated with known conditions.
- Incorrect loop conditions and directions.
- Statically detectable infinite loops.
- Potential array index out-of-bounds errors in supported loop patterns.
- Division and remainder by zero involving supported integral expressions and known values.

The engine uses conservative reasoning when values or control flow cannot be established reliably.

#### Malformed Source Recovery

When JavaParser cannot fully parse the submitted source, the engine attempts to analyze reliable portions of the recovered syntax tree.

Findings from intact and independently analyzable sections can still be reported. Checks that depend on damaged or uncertain code are avoided.

The engine reports partial coverage when reliable checks can be performed without completing the full analysis. If no reliable analysis is possible, it reports failure rather than producing speculative findings.

### 3. PMD & CPD Engine

The PMD & CPD Engine performs rule-based static analysis and duplicate code detection.

PMD identifies supported code quality and maintainability issues, including:

- Unused local variables and private fields.
- Empty conditional branches.
- Poor naming conventions.
- Missing or insufficient documentation.
- Excessively nested conditions.
- Long methods.
- Methods with excessive parameters.

CPD identifies duplicated token sequences within the submitted Java file.

The configured duplication threshold is 30 tokens. Other maintainability checks use configured rule thresholds, including method length, nesting depth, and parameter count.

PMD and CPD execute as independent analysis stages. A PMD parsing failure does not automatically prevent CPD from detecting duplicated code.

When only one stage completes successfully, available findings are retained and incomplete coverage is reported.

## Assignment Requirements

The application addresses the four defect categories specified in the project guidelines.

| Category | Required defect | Responsible engine |
| --- | --- | --- |
| Syntax and Compilation | Missing semicolons or brackets | Java Compiler |
| Syntax and Compilation | Unclosed parentheses, brackets, or quotation marks | Java Compiler |
| Syntax and Compilation | Invalid variable or function declarations | Java Compiler |
| Variable and Data Handling | Unused variables | PMD |
| Variable and Data Handling | Undefined variables | Java Compiler |
| Variable and Data Handling | Uninitialized variables | Java Compiler |
| Variable and Data Handling | Variables declared but never used | PMD |
| Variable and Data Handling | Incorrect variable types | Java Compiler |
| Variable and Data Handling | Unsafe type conversions | Java Compiler |
| Logic and Programming | Incorrect conditional expressions | Custom Logic / Java Compiler |
| Logic and Programming | Dead code | Custom Logic / Java Compiler |
| Logic and Programming | Empty conditional branches | PMD |
| Logic and Programming | Statically detectable infinite loops | Custom Logic |
| Logic and Programming | Missing return statements | Java Compiler |
| Logic and Programming | Incorrect loop conditions | Custom Logic |
| Logic and Programming | Possible division by zero | Custom Logic |
| Quality and Maintainability | Duplicate code blocks | CPD |
| Quality and Maintainability | Missing or insufficient documentation | PMD |
| Quality and Maintainability | Poor naming conventions | PMD |
| Quality and Maintainability | Excessive nested conditions | PMD |
| Quality and Maintainability | Functions that are too long | PMD |
| Quality and Maintainability | Too many function parameters | PMD |

This table maps the 22 listed assignment requirements to the implemented detection capabilities. Detection remains subject to the supported patterns and limitations of each engine.

## System Architecture

The application uses a Spring Boot backend and a static web frontend.

The REST API validates incoming source submissions and passes them to the Analysis Service. The service coordinates the detection engines, attributes findings, removes duplicate findings according to the shared deduplication rules, calculates quality scores, and records analysis coverage.

The resulting report is returned to the frontend and stored in the in-memory analysis history.

```mermaid
flowchart TD
    User["User"] --> UI["Web Frontend"]
    UI --> API["Spring Boot REST API"]
    API --> Service["Analysis Service"]

    Service --> Compiler["Java Compiler Engine"]
    Service --> Logic["Custom Logic Engine"]
    Service --> PMD["PMD & CPD Engine"]

    Compiler --> Results["Result Aggregation"]
    Logic --> Results
    PMD --> Results

    Results --> Dedup["Finding Deduplication"]
    Dedup --> Score["Quality Scoring and Coverage"]
    Score --> Report["Unified Analysis Report"]

    Report --> History["In-Memory Analysis History"]
    Report --> UI

    History --> Comparison["Analysis Comparison"]
    History --> PDF["PDF Report Generation"]

    Comparison --> UI
    PDF --> UI
    UI --> JSON["JSON Export"]
```

### Analysis Workflow

1. The user pastes Java source or uploads a Java file.
2. The frontend submits the filename and source to the REST API.
3. The backend validates the request.
4. The Analysis Service coordinates the three detection engines.
5. Each engine returns findings and its analysis status.
6. Findings are attributed, deduplicated, and classified.
7. The quality score and coverage state are calculated.
8. The live analysis is stored in history and returned to the frontend.
9. The user reviews, compares, or exports the results.

## Defect Classification

Every finding contains the following information:

| Field | Description |
| --- | --- |
| ID | Unique finding identifier |
| Name | Defect name |
| Category | Defect classification |
| Severity | HIGH, MEDIUM, or LOW |
| Filename | Submitted Java filename |
| Line Number | One-based source line |
| Column Number | One-based source column, when available |
| Description | Explanation of the detected issue |
| Suggested Solution | Recommended corrective action |
| Detection Engine | Engine responsible for the finding |

The four internal defect categories are:

- `SYNTAX`
- `VARIABLE_DATA`
- `LOGIC`
- `MAINTAINABILITY`

The category and detection engine are independent. For example, the Java Compiler Engine can report syntax, variable, and logic defects.

## Quality Scoring

The quality score starts at 100. Each retained finding contributes a penalty according to its severity.

| Severity | Penalty per finding |
| --- | ---: |
| HIGH | 10 points |
| MEDIUM | 5 points |
| LOW | 2 points |

The score is calculated as:

```text
Score = max(0, 100 - (10 × HIGH + 5 × MEDIUM + 2 × LOW))
```

For complete analyses, the following grades apply:

| Score | Grade |
| --- | --- |
| 90–100 | A |
| 80–89 | B |
| 70–79 | C |
| 60–69 | D |
| 0–59 | F |

The score is a project-defined indicator based on detected defects. It is not a guarantee of software correctness or an industry-standard quality certification.

### Analysis Coverage

The application distinguishes three assessment states.

| Coverage | Score | Grade |
| --- | --- | --- |
| Complete | Numeric score | Available |
| Provisional | Numeric score based on available findings | Unavailable |
| Unavailable | Unavailable | Unavailable |

A complete assessment indicates that all configured detection engines completed their analysis.

A provisional assessment indicates that usable findings exist but some checks could not be completed. A provisional score of 100 does not guarantee that the source is defect-free.

An unavailable assessment indicates that no engine returned usable analysis results.

Individual engine outcomes are reported using the following statuses:

- `COMPLETED`
- `PARTIAL`
- `FAILED`
- `SKIPPED`
- `TIMED_OUT`

Incomplete analysis is displayed consistently in the dashboard, reports, history, comparisons, and exported results.

## Analysis History and Comparison

The application retains the 50 most recent live analyses in server memory.

Users can reopen a saved analysis, restore its source code, review findings, download its PDF report, or compare it with another analysis.

Comparisons include observed finding differences and severity counts.

A numeric quality-score change is displayed only when both analyses have complete coverage.

When either analysis has incomplete coverage, differences are presented as findings observed only in the earlier or later analysis. These differences do not necessarily prove that a defect was introduced or resolved.

History is cleared when the application restarts. Demo analyses are not stored in live history.

## Demo Mode

Demo Mode provides a predefined Java example and matching illustrative analysis results.

The sample demonstrates constant conditions, potential array indexing errors, division and remainder by zero, unused variables, and missing documentation.

The verified demo contains seven findings and a quality score of 67/D.

Demo Mode automatically loads the predefined sample. Editing the sample invalidates its associated report so that modified source is not presented with misleading results.

Turning Demo Mode off restores the previous live analysis state.

Demo results remain separate from live analysis history and do not contain live analysis identifiers or execution timings.

## Technology Stack

| Technology | Version | Purpose |
| --- | --- | --- |
| Java / JDK | 21 | Application development and compiler analysis |
| Spring Boot | 3.5.14 | Backend, REST API, and embedded web server |
| JavaParser | 3.27.1 | Abstract syntax tree and custom logic analysis |
| PMD & CPD | 7.20.0 | Static quality analysis and duplication detection |
| OpenPDF | 2.0.3 | PDF report generation |
| Maven | 3.9.14 | Dependency management, builds, and testing |
| HTML5 | — | Frontend structure |
| CSS3 | — | Styling and responsive layout |
| JavaScript | — | Frontend interaction and API communication |
| JUnit 5 and AssertJ | Spring Boot managed | Automated Java testing |
| Node.js | — | JavaScript regression tests |
| Git and GitHub | — | Version control and team collaboration |

## Installation and Setup

### Prerequisites

- JDK 21.
- Git.
- A modern web browser.
- Internet access for the initial Maven dependency download.
- Node.js, if running the JavaScript regression tests.

A separate Maven installation is not required because the repository includes Maven Wrapper.

Verify the installed tools:

```bash
java -version
javac -version
git --version
```

### Clone the Repository

```bash
git clone https://github.com/MarlyHossam/Automated-Code-Quality-Checker.git
cd Automated-Code-Quality-Checker
```

Use the team-approved submission branch or revision to obtain the final integrated implementation.

### Windows PowerShell

Build and verify:

```powershell
.\mvnw.cmd clean verify
```

Start the application:

```powershell
.\mvnw.cmd spring-boot:run
```

### Linux and macOS

Build and verify:

```bash
./mvnw clean verify
```

Start the application:

```bash
./mvnw spring-boot:run
```

If the Maven Wrapper script is not executable, run it using `sh ./mvnw` or restore its executable permission.

### Access the Application

Open the following address in a browser:

```text
http://localhost:8080
```

Stop the application using `Ctrl+C` in the terminal.

## Application Usage

1. Open the Code Analyzer.
2. Make sure Demo Mode is disabled for live analysis.
3. Enter a Java filename or upload a `.java` file.
4. Paste or edit the Java source code.
5. Select **Analyze Code**.
6. Review the detected defects and highlighted source locations.
7. Open the Dashboard to view the overall quality assessment.
8. Open the Analysis Report to inspect detailed findings and engine coverage.
9. Use the History page to reopen or compare previous analyses.
10. Export the analysis as JSON or download its PDF report.

### Example

Filename: `Example.java`

```java
/**
 * Demonstrates unsafe numeric conversion and division by zero.
 */
public class Example {
    int calculate() {
        int number = 300;
        byte converted = (byte) number;
        return converted / 0;
    }
}
```

Expected findings:

| Defect | Line | Severity | Engine |
| --- | ---: | --- | --- |
| Unsafe Type Conversion | 7 | HIGH | Java Compiler |
| Division by Zero | 8 | HIGH | Custom Logic |

Expected quality score: 80/B with complete coverage.

## Project Structure

The following tree shows the main project components. Individual implementation and test classes are omitted for readability.

```text
Automated-Code-Quality-Checker/
├── .mvn/
│   └── wrapper/
├── docs/
│   └── MR1-handover.md
├── src/
│   ├── main/
│   │   ├── java/com/codequality/checker/
│   │   │   ├── analyzer/
│   │   │   │   ├── compiler/
│   │   │   │   ├── logic/
│   │   │   │   ├── numeric/
│   │   │   │   └── pmd/
│   │   │   ├── controller/
│   │   │   ├── dto/
│   │   │   ├── model/
│   │   │   └── service/
│   │   └── resources/
│   │       ├── application.properties
│   │       └── static/
│   │           ├── css/
│   │           ├── js/
│   │           └── index.html
│   └── test/
│       ├── java/com/codequality/checker/
│       └── js/
├── mvnw
├── mvnw.cmd
├── pom.xml
└── README.md
```

## REST API

| Method | Endpoint | Purpose |
| --- | --- | --- |
| GET | `/api/engines` | Retrieve configured detection engines and implementation status |
| POST | `/api/analyze` | Submit Java source for analysis |
| GET | `/api/history` | Retrieve saved live analysis summaries |
| GET | `/api/history/{id}` | Retrieve a saved analysis and its source |
| GET | `/api/history/compare` | Compare two saved analyses |
| GET | `/api/history/{id}/report.pdf` | Download a saved PDF report |
| DELETE | `/api/history` | Clear analysis history |

### Submit an Analysis

Endpoint:

```text
POST /api/analyze
Content-Type: application/json
```

Example request:

```json
{
  "fileName": "Main.java",
  "sourceCode": "/** A clean Java class. */ public class Main {}"
}
```

Request requirements:

- Filename must end in `.java`, case-insensitively.
- Filename must be a base filename with a maximum length of 255 characters.
- Source code must not be blank.
- Source code must not exceed 200,000 UTF-16 code units.

Invalid requests return HTTP 400 with validation information.

A successful response contains the analysis ID, timestamp, filename, line count, findings, severity counts, category counts, quality score, execution time, engine information, and coverage statuses.

### Quality Score Response Examples

Complete assessment:

```json
{
  "score": 100,
  "grade": "A",
  "penalty": 0,
  "partialCoverage": false
}
```

Provisional assessment:

```json
{
  "score": 90,
  "grade": null,
  "penalty": 10,
  "partialCoverage": true
}
```

Unavailable assessments contain null score and grade values.

### Compare Analyses

```text
GET /api/history/compare?baseId={baseId}&targetId={targetId}
```

The comparison returns the earlier and later analysis summaries, observed finding differences, and score changes when both assessments have complete coverage.

## Configuration

The application configuration is stored in `src/main/resources/application.properties`.

| Property | Value | Purpose |
| --- | --- | --- |
| `server.port` | 8080 | Application port |
| `checker.engine-timeout` | 10s | Analysis engine waiting budget |
| `checker.history.capacity` | 50 | Maximum retained history entries |
| `logging.level.org.apache.coyote.http11` | INFO | Prevent Tomcat debug request logging from exposing submitted source |

The timeout limits how long the service waits for engine results. Cancellation is requested when the waiting budget is exceeded, but immediate termination of every underlying analysis operation is not guaranteed.

## Testing and Quality Assurance

The final integration regression run on 18 December 2026 produced the following results:

| Test Suite | Passed | Failed | Errors | Skipped |
| --- | ---: | ---: | ---: | ---: |
| Maven / Java tests | 723 | 0 | 0 | 0 |
| JavaScript regression tests | 2 | 0 | 0 | 0 |
| Total | 725 | 0 | 0 | 0 |

The Maven build and executable JAR packaging completed successfully.

### Automated Testing

The automated tests cover:

- Compiler diagnostics and source-location recovery.
- Unsafe numeric conversion detection.
- Java numeric semantics.
- Custom Logic detection rules and malformed-source recovery.
- PMD rules and CPD duplication detection.
- Cross-engine integration and finding deduplication.
- Input validation and filename preservation.
- Quality scoring and incomplete coverage.
- Analysis history, ordering, and comparison.
- PDF generation and Unicode handling.
- Request isolation and source logging.
- Demo sample consistency.

Run the complete Java regression suite:

```powershell
.\mvnw.cmd clean verify
```

Run the JavaScript regression tests:

```powershell
node --test src/test/js/demo-data.test.mjs
```

Check JavaScript syntax:

```powershell
node --check src/main/resources/static/js/app.js
node --check src/main/resources/static/js/demo-data.js
node --check src/test/js/check-layout.js
```

### Manual Integration Testing

| Scenario | Observed Result |
| --- | --- |
| Mixed defects across all three engines | 8 findings, 65/D |
| Unsafe numeric conversion | 1 finding, 90/A |
| Severely malformed Java source | 4 syntax findings, 60 provisional |
| Duplicate code with a syntax error | 2 findings, 85 provisional |
| Defective code followed by corrected code | Score improved from 80/B to 100/A |
| Syntax error introduced after correction | 1 finding, 90 provisional |
| Independent request smoke test | Four successful responses with distinct analysis IDs |
| History and comparison | Saved reports restored and compared correctly |
| JSON and PDF exports | Verified against live analysis results |
| Responsive sidebar and Demo Mode | Browser and manual acceptance checks passed |

Browser verification included desktop layouts, collapsed and expanded navigation, keyboard interaction, and mobile viewport emulation.

The independent request smoke test verified response isolation but was not a full simultaneous-load or scalability benchmark.

For the complete requirements traceability matrix, testing strategy,
manual test results, and testing limitations, see
[Testing and Quality Assurance](docs/TESTING.md).


For demonstration scenarios and presentation preparation, see
[Application Demonstration Guide](docs/DEMO-GUIDE.md).
## Known Limitations

- The application analyzes individual Java source files rather than complete multi-file projects.
- External dependencies and project-specific classes may be unavailable during compiler analysis.
- Static analysis cannot detect every possible runtime or business-logic defect.
- Custom Logic checks are limited to supported expressions, control-flow patterns, and reliably established values.
- Unsafe conversion detection is limited to supported explicit primitive numeric casts with provable range loss or fractional truncation.
- Malformed source may prevent some detection checks from completing.
- PMD and CPD findings depend on configured rules and thresholds.
- Analysis history is stored in memory and is lost when the application restarts.
- The application is intended for a trusted local development environment. It does not provide user authentication or per-user history isolation.
- The analysis timeout does not guarantee immediate termination of every underlying analysis task.
- Physical mobile devices and cross-browser compatibility have not been comprehensively tested.
- Sustained-load performance and worst-case resource consumption have not been fully evaluated.

These limitations are reflected in the analysis coverage model where applicable.

## Team Contributions

| Member | Main Responsibilities |
| --- | --- |
| Marly | Java Compiler Engine, compiler diagnostics, source-location handling, unsafe type conversion detection, and integration verification |
| Mahmoud | Custom Logic Engine, conditional expressions, loop analysis, division-by-zero detection, and logic defect rules |
| Zyad | PMD & CPD Engine, maintainability rules, duplication detection, and engine integration |
| Adham | Spring Boot application, REST API, frontend, shared analysis services, history, and report generation |
| Farida | Quality assurance, project documentation, presentations, and demonstration video |
| Layla | Integration testing and application verification |

The project combines the individual detection engines with shared analysis, reporting, and testing components.

## Academic Information

- **University:** Misr International University
- **Faculty:** Computer Science
- **Course:** SWE314 — Software Quality Assurance & Evolution
- **Semester:** Fall 2026–2027
- **Instructor:** Dr. Wafaa Samy
- **Project:** Automated Code Quality Checker