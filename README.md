# Automated Code Quality Checker

## Project Overview

A university Software Quality Assurance project for reviewing Java source and reporting findings. Spring Boot serves the Dashboard, Code Analyzer, Analysis Report, and Analysis History at http://localhost:8080.

The Automated Code Quality Checker is a web-based tool that brings Java source submission, static analysis, and defect reporting into one workflow. It is designed to help developers identify issues during development and give reviewers a consistent record of each finding, its location, and the suggested corrective action.

The application validates Java source submissions and reports engine coverage. The Java Compiler and Custom Logic engines are available in live analysis. PMD & CPD is registered and currently skipped. Submitted Java code is never executed.

The Custom Logic Engine uses JavaParser to flag literal `if` conditions, including branches that can never run, and potential array indexing errors in incrementing `for` loops that use `index <= array.length` and access `array[index]`. It also flags division and remainder when an integral literal is used with an integer or long zero divisor. These checks use local syntax and skip source that JavaParser cannot parse. Compiler errors such as unreachable statements after `return` and literal-false `while` or `for` loops belong to the Java Compiler Engine.

## Problem Statement

Manual code inspection requires reviewers to read source carefully, recognize recurring defect patterns, and document findings consistently. The effort grows as the codebase expands or changes frequently, and the issues identified can vary with reviewer experience and available time. Automated checks can apply repeatable rules to Java source and flag candidate issues early, giving reviewers more time to investigate behavior and assess design decisions.

## Project Objectives

- Detect Java source defects early in the development and review cycle.
- Reduce repetitive manual inspection by automating checks for supported defect patterns.
- Classify findings by category and severity and identify the engine that produced each finding.
- Provide source locations, clear descriptions, and actionable suggestions for resolving findings.
- Improve software quality by helping developers prioritize fixes and review maintainability issues consistently.

## Main Features

### Detection engines

| Engine | Status | Scope |
| --- | --- | --- |
| Java Compiler Engine | Enabled | Java 21 syntax and compilation diagnostics with source locations and suggested solutions. |
| Custom Logic Engine | Enabled | JavaParser checks for literal conditions, a supported array-loop pattern, and literal integer division or remainder by zero. |
| PMD & CPD Engine | Skipped | Reserved for maintainability and code duplication checks. |

### Java Compiler Engine

The engine parses one in-memory Java source file with javac and performs semantic analysis when parsing succeeds. It uses Java 21 language and platform APIs, disables annotation processing, and restricts classpath, source path, and module path lookup. It reports compiler errors as high-severity findings and analyzes source without generating class files.

| Category | Supported findings |
| --- | --- |
| Syntax | Missing semicolons, parentheses, braces, and other expected tokens, unexpected end of source, invalid Java syntax, and public type and filename mismatches. |
| Variable and data | Unresolved variables, types, packages, and other symbols, uninitialized variables, incompatible types, duplicate declarations, invalid assignment targets, and final variable reassignment. |
| Logic | Unresolved methods, invalid method or constructor arguments, missing return statements, compiler-detected unreachable statements, invalid access, and unhandled checked exceptions. |

Other compiler errors can appear as generic syntax or compilation findings. The engine uses javac source locations and recovers missing coordinates from valid offsets when possible, including end-of-file positions. When no line can be recovered, it retains the other findings and reports the omitted count.

A compiler run reports partial coverage when syntax errors prevent semantic analysis, diagnostics have to be omitted, or unresolved packages or types may depend on unavailable project files or libraries. Single-file analysis cannot always distinguish a missing dependency from a misspelled type. Restricted lookup limits dependency access, and the shared timeout limits response waiting. Javac may continue after cancellation is requested.

#### MR1 — Unsafe Type Conversion

After a file passes javac without errors, the compiler checks explicit primitive numeric casts for proven range loss and fractional truncation. For example, `(byte) 300` produces 44 and `(int) 3.75` produces 3. Exact casts such as `(byte) 100` and `(int) 3.0` produce no finding. An unknown operand also produces no finding. An illegal assignment such as `byte b = 300;` keeps the existing **Incompatible Types** diagnostic.

`UnsafeTypeConversionScanner` walks the attributed javac tree once. It tracks known local values by declaration, applies assignment conversions, and updates or forgets values after writes. `JavacNumericEvaluator` maps literals, constants, primitive types and operators to the parser-independent `analyzer.numeric` package. This supports parentheses, unary and binary arithmetic, bitwise operations, shifts and nested casts with Java 21 promotion and overflow behavior.

Each finding is `VARIABLE_DATA`, provisionally `HIGH`, at the opening parenthesis of the cast. The service attributes it to `JAVA_COMPILER`. Distinct casts can share a line. Each retained HIGH finding costs 10 points. The analyzer, report, history, JSON and PDF use the existing finding format.

Mutable fields, method results and uncertain control flow can leave values unknown. The scanner conservatively forgets local facts across branches and suppresses mutable tracking in loops and other complex regions. It skips direct non-finite operands, reference casts, implicit narrowing and general floating-point precision changes. A depth limit or an unrecoverable finding location can lead to partial coverage.

The MR1 branch passed 570 permanent tests on Java 21, including 78 numeric tests and 115 compiler conversion tests. Separate Java fixtures, live API checks and headless Chrome verification are detailed in the [MR1 handover](docs/MR1-handover.md). These checks cover the agreed scope. The original assignment specification was unavailable.

### Web application (completed foundation)

| Feature | Current functionality |
| --- | --- |
| Interactive code editor | Accepts pasted Java source or a `.java` upload. Provides syntax highlighting, line numbers, and source-line highlighting when a finding is selected. |
| Dashboard | Shows the latest analysis summary, severity and category distributions when findings are available, and actual backend implementation status for all three engines. |
| Analysis Report | Presents findings with source locations, attribution, severity, suggested solutions, and engine coverage. Supports search, filters, JSON export, and PDF export for saved live reports. |
| Analysis History | Reopens and compares recent live reports stored in server memory. |
| Demo Mode | Demonstrates the editor, dashboard, and report with an explicitly labeled sample. The dashboard continues to show actual backend engine status. |

## System Architecture

The Spring Boot REST API validates Java source submissions and passes them to the Analysis Service. The service calls only implemented engines, adds engine attribution to returned findings, and aggregates results by category and severity. The frontend uses the unified response for reporting and requests engine statuses independently for the Dashboard.

```mermaid
flowchart TD
    Source["Java source input (paste or .java upload)"] --> API["Spring Boot REST API"]
    API --> Service["Analysis Service"]
    Service --> Compiler["Java Compiler Engine"]
    Service --> Logic["Custom Logic Engine"]
    Service -.-> Pmd["PMD & CPD Engine"]
    Compiler --> Results["Unified defect results and engine status"]
    Logic --> Results
    Pmd -.-> Results
    Service --> Results
    Results --> Frontend["Frontend reporting"]
    Frontend --> Dashboard["Dashboard"]
    Frontend --> Analyzer["Code Analyzer"]
    Frontend --> Report["Analysis Report"]
    Frontend --> History["Analysis History"]
    Service --> Status["Engine status endpoint"]
    Status --> Dashboard
```

Dashed connections show the currently skipped PMD & CPD path. Live reports include each engine's outcome and indicate incomplete coverage.

## Stack

| Component | Purpose |
| --- | --- |
| JDK 21 and Java Compiler API (`javax.tools`) | Build and runtime, plus compiler diagnostics for the Java Compiler Engine |
| Spring Boot 3.5.14, Web starter and Maven plugin | Embedded Tomcat, static files, JSON REST API, and executable JAR packaging |
| Spring Boot Validation starter | Jakarta Bean Validation for requests |
| PMD Java 7.20.0 | PMD Java rules and CPD duplication analysis libraries for the PMD & CPD Engine |
| JavaParser Core 3.27.1 | Java abstract syntax trees available to the Custom Logic Engine |
| Spring Boot Test starter | JUnit 5, AssertJ, and Spring Boot integration testing |
| Maven Wrapper 3.3.4 and Maven 3.9.14 | Repeatable builds and dependency resolution |
| HTML5, CSS3, and vanilla JavaScript | Static UI, local code editor, and JSON export |
| Git and GitHub | Version control and team pull requests |

## Setup and commands

Install JDK 21 and Git. Confirm `java -version`, `javac -version`, and `git --version`. Use a JDK on `PATH` or set `JAVA_HOME` for your shell. The first build needs access to Maven Central. The wrapper downloads Maven to the user cache and Maven resolves dependencies and plugins in the local Maven repository. Later runs reuse these downloads. A global Maven installation is optional.

The foundation is available on `main`. Clone the repository using the following commands.

```sh
git clone https://github.com/MarlyHossam/Automated-Code-Quality-Checker.git
cd Automated-Code-Quality-Checker
```

| Task | Windows PowerShell | Linux/macOS |
| --- | --- | --- |
| Check wrapper | `.\mvnw.cmd --version` | `./mvnw --version` |
| Build and verify | `.\mvnw.cmd clean verify` | `./mvnw clean verify` |
| Run tests | `.\mvnw.cmd test` | `./mvnw test` |
| Start Spring Boot | `.\mvnw.cmd spring-boot:run` | `./mvnw spring-boot:run` |

Open http://localhost:8080. Stop the server with Ctrl+C. If the Unix script has lost its executable bit, use `sh ./mvnw` or restore the bit locally with `chmod +x mvnw`.

## Project structure

```text
.
|-- .mvn/wrapper/maven-wrapper.properties
|-- .gitattributes
|-- .gitignore
|-- mvnw
|-- mvnw.cmd
|-- pom.xml
|-- README.md
`-- src/
    |-- main/
    |   |-- java/com/codequality/checker/
    |   |   |-- CodeQualityApplication.java
    |   |   |-- analyzer/
    |   |   |   |-- CodeAnalyzer.java
    |   |   |   |-- compiler/
    |   |   |   |   |-- JavaCompilerAnalyzer.java
    |   |   |   |   |-- InMemoryJavaSource.java
    |   |   |   |   |-- CompilerDiagnosticLocationResolver.java
    |   |   |   |   |-- CompilerDiagnosticMapper.java
    |   |   |   |   `-- CompilerDiagnosticRules.java
    |   |   |   |-- logic/CustomLogicAnalyzer.java
    |   |   |   `-- pmd/PmdCpdAnalyzer.java
    |   |   |-- controller/AnalysisController.java
    |   |   |-- dto/
    |   |   |   |-- AnalysisRequest.java
    |   |   |   |-- AnalysisResponse.java
    |   |   |   `-- EngineStatus.java
    |   |   |-- model/
    |   |   |   |-- Defect.java
    |   |   |   |-- DefectType.java
    |   |   |   |-- DetectionEngine.java
    |   |   |   `-- Severity.java
    |   |   `-- service/AnalysisService.java
    |   `-- resources/
    |       |-- application.properties
    |       `-- static/
    |           |-- index.html
    |           |-- css/style.css
    |           `-- js/
    |               |-- app.js
    |               |-- api.js
    |               `-- demo-data.js
    `-- test/java/com/codequality/checker/
        |-- AnalysisApplicationTests.java
        |-- AnalysisFeatureTests.java
        |-- AnalysisServiceTests.java
        |-- CompilerActivationApiTests.java
        |-- HistoryApiTests.java
        `-- analyzer/compiler/
            |-- CompilerDiagnosticLocationResolverTests.java
            |-- CompilerDiagnosticRulesTests.java
            |-- JavaCompilerAnalyzerTests.java
            `-- JavaCompilerReliabilityTests.java
```

## Team responsibilities

Java package paths in the table are relative to `com.codequality.checker`.

| Member | Recommended branch | Ownership and first task |
| --- | --- | --- |
| Marly | `feature/java-compiler-engine` | Java Compiler Engine in `analyzer/compiler/`, including javac diagnostics, source-location recovery, and compiler integration tests. |
| Mahmoud | `feature/custom-logic-engine` | Custom Logic Engine in `analyzer/logic/`. Develop checks for common logic defects. |
| Zyad | `feature/pmd-cpd-engine` | PMD & CPD Engine in `analyzer/pmd/`. Select PMD rules and map PMD and CPD findings to the shared model. |
| Adham | `feature/app-integration-reporting` | Spring Boot, frontend, integration, and report generation. Owns the bootstrap, `controller/`, `dto/`, `service/`, and `src/main/resources/`. |
| Farida | `feature/qa-documentation-demo` | Test cases, QA, documentation, presentations, and video editing. Owns `src/test/`, `README.md`, and team presentation and video deliverables. |

### Implement an engine

1. Keep the engine’s `@Component` and `engine()` identifier. Spring injects one component per engine into `AnalysisService`.
2. Implement `analyzeWithStatus(String fileName, String sourceCode)` to report request-level coverage, or use the original `analyze(String fileName, String sourceCode)` for engines that complete or throw. Treat submissions as data and keep analysis state local to each request.
3. Return one `Defect` per finding using a UUID, category, severity, file name, one-based line, nullable one-based column, description, and suggested solution. Use the constructor without engine attribution. The service adds the engine identifier from the component and aggregates findings by category and severity. An engine may return findings in several categories.
4. Override `isImplemented()` to return `true` when the engine and its tests are ready. The service skips pending engines. Coordinate changes to the pending-status tests with Farida and Adham.
5. Run the wrapper tests. Include examples with and without findings, correct file and line mapping, and expected error handling.

Coordinate changes to `CodeAnalyzer.java`, `model/`, `dto/`, `controller/`, `AnalysisService.java`, the wrapper, `pom.xml`, and `static/js/api.js` with affected team members before changing a shared contract or build setting.

## API contract

### GET /api/engines

Returns an array containing one entry per configured engine. The dashboard requests this endpoint on load, including in Demo Mode. The status describes the actual backend and is separate from demo attribution.

```json
[
  {"id":"JAVA_COMPILER","name":"Java Compiler Engine","owner":"Marly","purpose":"Reports Java syntax and compilation diagnostics.","implemented":true},
  {"id":"CUSTOM_LOGIC","name":"Custom Logic Engine","owner":"Mahmoud","purpose":"Checks common logic mistakes in Java source.","implemented":true},
  {"id":"PMD_CPD","name":"PMD & CPD Engine","owner":"Zyad","purpose":"Flags maintainability issues and duplicated code using PMD and CPD.","implemented":false}
]
```

### POST /api/analyze

Send `Content-Type: application/json` with a base file name ending in `.java` (case-insensitive, maximum 255 characters) and nonblank source (maximum 200,000 UTF-16 code units).

```json
{"fileName":"Main.java","sourceCode":"public class Main {}"}
```

HTTP 200 returns a report with its ID, timestamp, filename, line count, findings and counts, elapsed time, engine configuration, individual engine runs, deduplication metrics, and quality score. The example below is an excerpt.

```json
{
  "fileName": "Main.java",
  "totalDefects": 0,
  "severityCounts": {"HIGH": 0, "MEDIUM": 0, "LOW": 0},
  "categoryCounts": {"SYNTAX": 0, "VARIABLE_DATA": 0, "LOGIC": 0, "MAINTAINABILITY": 0},
  "defects": [],
  "executionTimeMs": 30,
  "duplicatesRemoved": 0,
  "qualityScore": {"score": 100, "grade": null, "penalty": 0, "partialCoverage": true},
  "engineRuns": [
    {"id":"JAVA_COMPILER","name":"Java Compiler Engine","status":"COMPLETED","durationMs":12,"defectsFound":0,"message":null},
    {"id":"CUSTOM_LOGIC","name":"Custom Logic Engine","status":"COMPLETED","durationMs":8,"defectsFound":0,"message":null},
    {"id":"PMD_CPD","name":"PMD & CPD Engine","status":"SKIPPED","durationMs":0,"defectsFound":0,"message":"Not implemented yet."}
  ],
  "engines": [
    {"id":"JAVA_COMPILER","name":"Java Compiler Engine","owner":"Marly","purpose":"Reports Java syntax and compilation diagnostics.","implemented":true},
    {"id":"CUSTOM_LOGIC","name":"Custom Logic Engine","owner":"Mahmoud","purpose":"Checks common logic mistakes in Java source.","implemented":true},
    {"id":"PMD_CPD","name":"PMD & CPD Engine","owner":"Zyad","purpose":"Flags maintainability issues and duplicated code using PMD and CPD.","implemented":false}
  ]
}
```

A defect contains `id`, `name`, `category`, `severity`, `fileName`, `lineNumber`, `columnNumber`, `description`, `suggestedSolution`, and `engine`. The engine is one of the three engine IDs above. The category remains an independent classification. Invalid fields return HTTP 400 with a `message` and a keyed `fields` object. Malformed JSON returns HTTP 400 with a `message`.

### Quality scores and coverage

The score starts at 100 and loses 10 points per HIGH finding, 5 per MEDIUM and 2 per LOW after deduplication, with a floor of zero. Unavailable checks add no penalty.

- **Complete** — All engines completed. Grades are A from 90, B from 80, C from 70, D from 60 and F below 60.
- **Provisional** — At least one engine returned usable results and coverage is incomplete. A numeric score now has an explicit `grade: null` when `partialCoverage` is true. A provisional 100 means only that the available checks reported no findings. Additional defects may exist.
- **Unavailable** — No engine returned usable results. Both `score` and `grade` are null. Check for a null score first.

`GET /api/history` and the base and target summaries in `GET /api/history/compare` now include the boolean `partialCoverage` alongside the existing numeric `qualityScore` and nullable `grade`. Reopening a report restores its full assessment.

`scoreChange` is explicitly null unless both scores are complete and available. With incomplete coverage, count differences and the existing `newDefects` and `resolvedDefects` arrays describe observed differences only. Findings seen only in the later or earlier analysis may reflect unavailable checks. They do not establish that defects were introduced or fixed.

## Demo Mode and reports

Turn on Demo Mode, open Code Analyzer, select **Load Sample Code**, then **Analyze Code**. The Dashboard, Code Analyzer, and Analysis Report show the same sample report. Engine labels indicate illustrative attribution, and the dashboard status cards continue to show real backend implementation status. Editing or renaming the sample invalidates its report. Reload the original sample to run the demo again, or turn Demo Mode off to submit your edited source to the live API.

The tab keeps live and demo reports separately until reload. A JSON export includes `origin` (`live` or `demo`) and excludes the submitted source. Demo exports use a `demo-` file name prefix and have a null execution time.

## Testing and Quality Assurance

`clean verify` on the compiler integration branch passed 149 tests with zero failures, errors, or skips. This includes 98 compiler-specific tests and 14 live compiler API integration cases.

- Compiler tests cover classification, location recovery, direct input validation, dependency isolation, concurrency, and activation.
- Integration tests verify request validation, compiler and Custom Logic attribution, engine outcomes, scoring, saved history, and compiler findings in decoded PDF text.
- A headless Edge check verified live submission, source highlighting, report coverage, charts, JSON and PDF downloads, and reopening a saved analysis.

### Bounded compiler performance measurements

These direct analyzer measurements used JDK 21.0.11, with five runs per input after warm-up on the development machine.

| Input | Min / median / max |
| --- | --- |
| Valid Java with a JDK import | 37.3 / 46.9 / 58.7 ms |
| Two syntax errors | 10.8 / 11.5 / 72.7 ms |
| Two semantic errors | 28.8 / 30.0 / 45.8 ms |
| Valid 200,000-character source with 2,000 methods | 51.3 / 67.1 / 143.8 ms |

Twelve concurrent submissions through one analyzer on four workers completed in 144.8 ms wall time, with isolated diagnostics. These measurements describe the tested fixtures and environment. Worst-case latency and sustained resource use remain unmeasured.

## Expected Outcome

The application accepts Java source and presents live Java Compiler and Custom Logic findings in a single report. Developers can locate issues in the editor, prioritize them by severity, review suggested fixes, and export the results. Three-engine coverage remains a team integration goal.


## GitHub workflow

The project foundation has been published and merged into `main`. Use `main` as the starting point for future work and open pull requests into `main` for team review.

Review the working tree and stage only the project files for each change. If you update the Unix wrapper, stage it with executable mode using `git add --chmod=+x mvnw`. Review the staged diff before committing. Keep `target/`, temporary files, and local IDE settings out of commits.

Each member should pull the latest `main`, create their assigned feature branch, and run the wrapper tests before editing. For example, run the following from the checked-out default branch.

```sh
git pull --ff-only
git switch -c feature/java-compiler-engine
```

Commit the module changes and tests, push the feature branch, and open a pull request for team review. Use the demo workflow to verify the UI independently of engine implementation.
