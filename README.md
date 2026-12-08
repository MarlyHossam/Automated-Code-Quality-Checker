# Automated Code Quality Checker

## Project Overview

A university Software Quality Assurance project for reviewing Java source and reporting findings. Spring Boot serves three views at http://localhost:8080: Dashboard, Code Analyzer, and Analysis Report.

The Automated Code Quality Checker is a web-based tool that brings Java source submission, static analysis, and defect reporting into one workflow. It is designed to help developers identify issues during development and give reviewers a consistent record of each finding, its location, and the suggested corrective action.

The application validates Java source submissions and reports engine coverage. The Custom Logic Engine is available in live analysis. The Java Compiler and PMD & CPD engines are pending. Submitted Java code is never executed.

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

### Detection engines (planned)

The foundation defines a shared analyzer interface and registers a placeholder for each engine.

| Engine | Planned analysis |
| --- | --- |
| Java Compiler Engine | Use Java Compiler API diagnostics to identify syntax and compilation issues and locate them in the submitted source. |
| Custom Logic Engine | Apply project-defined checks for supported variable handling and logic defect patterns. |
| PMD & CPD Engine | Use selected PMD rules to flag maintainability issues and CPD to identify duplicated code. |

### Web application (completed foundation)

| Feature | Current functionality |
| --- | --- |
| Interactive code editor | Accepts pasted Java source or a `.java` upload. Provides syntax highlighting, line numbers, and source-line highlighting when a finding is selected. |
| Dashboard | Shows the latest analysis summary, severity and category distributions when findings are available, and actual backend implementation status for all three engines. |
| Analysis Report | Presents findings with source locations, engine attribution, category, severity, and suggested solutions. Supports search, filters, expandable details, and JSON export. |
| Demo Mode | Demonstrates the editor, dashboard, and report with an explicitly labeled sample. The dashboard continues to show actual backend engine status. |

## System Architecture

The Spring Boot REST API validates Java source submissions and passes them to the Analysis Service. The service calls only implemented engines, adds engine attribution to returned findings, and aggregates results by category and severity. The frontend uses the unified response for reporting and requests engine statuses independently for the Dashboard.

```mermaid
flowchart TD
    Source["Java source input (paste or .java upload)"] --> API["Spring Boot REST API"]
    API --> Service["Analysis Service"]
    Service -.-> Compiler["Java Compiler Engine"]
    Service -.-> Logic["Custom Logic Engine"]
    Service -.-> Pmd["PMD & CPD Engine"]
    Compiler -.-> Results["Unified defect results and engine status"]
    Logic -.-> Results
    Pmd -.-> Results
    Service --> Results
    Results --> Frontend["Frontend reporting"]
    Frontend --> Dashboard["Dashboard"]
    Frontend --> Analyzer["Code Analyzer"]
    Frontend --> Report["Analysis Report"]
    Service --> Status["Engine status endpoint"]
    Status --> Dashboard
```

Dashed connections show the planned detection paths. The current application returns a report containing engine coverage and empty findings while all three engines are pending.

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
    |   |   |   |-- compiler/JavaCompilerAnalyzer.java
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
        `-- AnalysisServiceTests.java
```

## Team responsibilities

Java package paths in the table are relative to `com.codequality.checker`.

| Member | Recommended branch | Ownership and first task |
| --- | --- | --- |
| Marly | `feature/java-compiler-engine` | Java Compiler Engine in `analyzer/compiler/`. Map syntax and compilation diagnostics using the Java Compiler API. Disable annotation processing and isolate compilation outputs. |
| Mahmoud | `feature/custom-logic-engine` | Custom Logic Engine in `analyzer/logic/`. Develop checks for common logic defects. |
| Zyad | `feature/pmd-cpd-engine` | PMD & CPD Engine in `analyzer/pmd/`. Select PMD rules and map PMD and CPD findings to the shared model. |
| Adham | `feature/app-integration-reporting` | Spring Boot, frontend, integration, and report generation. Owns the bootstrap, `controller/`, `dto/`, `service/`, and `src/main/resources/`. |
| Farida | `feature/qa-documentation-demo` | Test cases, QA, documentation, presentations, and video editing. Owns `src/test/`, `README.md`, and team presentation and video deliverables. |

### Implement an engine

1. Keep the engine’s `@Component` and `engine()` identifier. Spring injects one component per engine into `AnalysisService`.
2. Implement `analyze(String fileName, String sourceCode)`. Treat the submission as data. Keep analysis state local to each request so concurrent submissions remain independent.
3. Return one `Defect` per finding using a UUID, category, severity, file name, one-based line, nullable one-based column, description, and suggested solution. Use the constructor without engine attribution. The service adds the engine identifier from the component and aggregates findings by category and severity. An engine may return findings in several categories.
4. Override `isImplemented()` to return `true` when the engine and its tests are ready. The service skips pending engines. Coordinate changes to the pending-status tests with Farida and Adham.
5. Run the wrapper tests. Include examples with and without findings, correct file and line mapping, and expected error handling.

Coordinate changes to `CodeAnalyzer.java`, `model/`, `dto/`, `controller/`, `AnalysisService.java`, the wrapper, `pom.xml`, and `static/js/api.js` with affected team members before changing a shared contract or build setting.

## API contract

### GET /api/engines

Returns an array containing one entry per configured engine. The dashboard requests this endpoint on load, including in Demo Mode. The status describes the actual backend and is separate from demo attribution.

```json
[
  {"id":"JAVA_COMPILER","name":"Java Compiler Engine","owner":"Marly","purpose":"Reports Java syntax and compilation diagnostics.","implemented":false},
  {"id":"CUSTOM_LOGIC","name":"Custom Logic Engine","owner":"Mahmoud","purpose":"Checks common logic mistakes in Java source.","implemented":true},
  {"id":"PMD_CPD","name":"PMD & CPD Engine","owner":"Zyad","purpose":"Flags maintainability issues and duplicated code using PMD and CPD.","implemented":false}
]
```

### POST /api/analyze

Send `Content-Type: application/json` with a base file name ending in `.java` (case-insensitive, maximum 255 characters) and nonblank source (maximum 200,000 UTF-16 code units).

```json
{"fileName":"Main.java","sourceCode":"public class Main {}"}
```

HTTP 200 returns the submitted file name, severity and category counts, defects, elapsed server time in milliseconds, and the same engine-status entries described above. Here is the response shape with the engine entries abbreviated for readability:

```json
{
  "fileName": "Main.java",
  "totalDefects": 0,
  "severityCounts": {"HIGH": 0, "MEDIUM": 0, "LOW": 0},
  "categoryCounts": {"SYNTAX": 0, "VARIABLE_DATA": 0, "LOGIC": 0, "MAINTAINABILITY": 0},
  "defects": [],
  "executionTimeMs": 0,
  "engines": [
    {"id":"JAVA_COMPILER","name":"Java Compiler Engine","owner":"Marly","purpose":"Reports Java syntax and compilation diagnostics.","implemented":false},
    {"id":"CUSTOM_LOGIC","name":"Custom Logic Engine","owner":"Mahmoud","purpose":"Checks common logic mistakes in Java source.","implemented":true},
    {"id":"PMD_CPD","name":"PMD & CPD Engine","owner":"Zyad","purpose":"Flags maintainability issues and duplicated code using PMD and CPD.","implemented":false}
  ]
}
```

A defect contains `id`, `name`, `category`, `severity`, `fileName`, `lineNumber`, `columnNumber`, `description`, `suggestedSolution`, and `engine`. The engine is one of the three engine IDs above. The category remains an independent classification. Invalid fields return HTTP 400 with a `message` and a keyed `fields` object. Malformed JSON returns HTTP 400 with a `message`.

## Demo Mode and reports

Turn on Demo Mode, open Code Analyzer, select **Load Sample Code**, then **Analyze Code**. The three views show the same sample report. Engine labels indicate illustrative attribution, and the dashboard status cards continue to show real backend implementation status. Editing or renaming the sample invalidates its report. Reload the original sample to run the demo again, or turn Demo Mode off to submit your edited source to the live API.

The tab keeps live and demo reports separately until reload. A JSON export includes `origin` (`live` or `demo`) and excludes the submitted source. Demo exports use a `demo-` file name prefix and have a null execution time.

## Testing and Quality Assurance

The foundation includes nine baseline JUnit 5 test invocations across two test classes.

- `AnalysisApplicationTests` verifies Spring Boot startup, frontend serving, the valid analysis response, the engine-status endpoint, validation for invalid request fields, and handling of malformed JSON.
- `AnalysisServiceTests` uses a test analyzer to verify engine attribution, aggregation across categories and severities, and skipping pending engines.

Future engine tests will use controlled Java fixtures with and without expected findings.

| Engine | Planned test coverage |
| --- | --- |
| Java Compiler Engine | Valid source, representative syntax and compilation errors, and diagnostic mapping to the correct file, line, and column. |
| Custom Logic Engine | Positive and negative examples for each implemented rule, including boundary cases and similar code that should produce no finding. |
| PMD & CPD Engine | Examples that trigger or pass selected PMD rules, duplicate and distinct code samples, and mapping of findings to shared categories, severities, and source locations. |

After integration, end-to-end tests should verify that real findings flow through the REST API, appear in the relevant views, and export with the expected metadata. Coverage reporting should continue to reflect which engines ran.

## Expected Outcome

The intended outcome is an integrated tool that accepts Java source, runs the three static analysis engines, and presents their findings in a single report. Developers will be able to locate issues in the editor, prioritize them by severity, review suggested fixes, and export the results for follow-up. The current foundation provides the submission, reporting, and integration infrastructure. Live defect detection depends on implementing and testing the three engines.

## GitHub workflow

The project foundation has been published and merged into `main`. Use `main` as the starting point for future work and open pull requests into `main` for team review.

Review the working tree and stage only the project files for each change. If you update the Unix wrapper, stage it with executable mode using `git add --chmod=+x mvnw`. Review the staged diff before committing. Keep `target/`, temporary files, and local IDE settings out of commits.

Each member should pull the latest `main`, create their assigned feature branch, and run the wrapper tests before editing. For example, run the following from the checked-out default branch.

```sh
git pull --ff-only
git switch -c feature/java-compiler-engine
```

Commit the module changes and tests, push the feature branch, and open a pull request for team review. Use the demo workflow to verify the UI independently of engine implementation.
