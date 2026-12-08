import {
    analyzeSource, compareAnalyses, deleteAnalysis, fetchAnalysis, fetchDemoPdf, fetchEngines, fetchHistory, pdfUrl
} from "./api.js";
import { demoEngineNames, demoReport, sampleFileName, sampleSource } from "./demo-data.js";

const byId = id => document.getElementById(id);
const source = byId("source");
const fileName = byId("file-name");
const mode = byId("demo-mode");
const code = byId("highlight");
const gutter = byId("gutter");
const severities = ["HIGH", "MEDIUM", "LOW"];
const categories = {
    SYNTAX: "Syntax", VARIABLE_DATA: "Variable & data", LOGIC: "Logic", MAINTAINABILITY: "Maintainability"
};
const statusLabels = { COMPLETE: "Complete", PARTIAL: "Partial", NOT_ANALYZED: "Not analyzed" };
const liveSample = `public class LogicSample {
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
}`;
const reports = { live: null, demo: null };
let historyEntries = [];
let selectedDefect = null;
let pending = null;
let inputRevision = 0;

const activeReport = () => reports[mode.checked ? "demo" : "live"];
const matchesSample = () => fileName.value === sampleFileName && source.value === sampleSource;
const hasCoverage = report => report?.origin === "demo" ||
    (report?.status ? report.status !== "NOT_ANALYZED" : Boolean(report?.engines.some(engine => engine.implemented)));
const formatMs = ms => ms == null ? "—" : (ms < 10 ? ms.toFixed(2) : ms.toFixed(1)) + " ms";
const formatDate = iso => iso ? new Date(iso).toLocaleString() : "—";
const signed = value => value > 0 ? "+" + value : String(value);
const scoreClass = score => score == null ? "" : score >= 80 ? "success" : score >= 50 ? "medium" : "high";

function element(tag, value, className) {
    const node = document.createElement(tag);
    if (value !== undefined) node.textContent = value;
    if (className) node.className = className;
    return node;
}

function navigate() {
    const requested = location.hash.slice(1);
    const active = ["dashboard", "analyzer", "report", "history"].includes(requested) ? requested : "analyzer";
    document.querySelectorAll("[data-view]").forEach(view => { view.hidden = view.id !== active; });
    document.querySelectorAll("nav a").forEach(link => {
        if (link.hash === "#" + active) link.setAttribute("aria-current", "page");
        else link.removeAttribute("aria-current");
    });
    if (active === "analyzer") syncScroll();
    if (active === "history") loadHistory();
}

function setStatus(message, type = "") {
    const status = byId("editor-status");
    status.textContent = message;
    status.className = type;
}

function syncScroll() {
    code.scrollTop = source.scrollTop;
    code.scrollLeft = source.scrollLeft;
    gutter.style.setProperty("--editor-scrollbar", source.offsetHeight - source.clientHeight + "px");
    gutter.scrollTop = source.scrollTop;
}

const runStateClass = { SUCCESS: "success", PARTIAL: "medium", FAILED: "high", SKIPPED: "muted" };

function renderEngines(engines, results = []) {
    const status = byId("engine-status");
    status.hidden = true;
    byId("engine-list").replaceChildren(...engines.map(engine => {
        const card = element("div", undefined, "engine-card");
        card.append(element("h3", engine.name),
            element("p", engine.owner),
            element("p", engine.purpose),
            element("p", engine.implemented ? "Implemented" : "Pending implementation",
                engine.implemented ? "engine-state success" : "engine-state"));
        const run = results.find(result => result.engine === engine.id);
        if (run) {
            card.append(element("p", "Last live run: " + run.status + " · " +
                (run.status === "SKIPPED" ? "not run" : formatMs(run.durationMs) + " · " + run.findings + " findings"),
                "engine-run " + runStateClass[run.status]));
        }
        return card;
    }));
    const summary = byId("engine-run-summary");
    const live = reports.live;
    summary.hidden = !live?.metrics;
    if (live?.metrics) {
        summary.textContent = "Latest live analysis took " + formatMs(live.metrics.totalTimeMs) + " · " +
            live.metrics.succeededEngines + " succeeded, " + live.metrics.partialEngines + " partial, " +
            live.metrics.failedEngines + " failed, " + live.metrics.skippedEngines + " skipped.";
    }
}

const javaTokens = /\/\/[^\n]*|\/\*[\s\S]*?(?:\*\/|$)|"""[\s\S]*?(?:"""|$)|"(?:\\.|[^"\\\n])*"|'(?:\\.|[^'\\\n])*'|\b(?:abstract|assert|boolean|break|byte|case|catch|char|class|const|continue|default|do|double|else|enum|exports|extends|final|finally|float|for|goto|if|implements|import|instanceof|int|interface|long|module|native|new|null|open|opens|package|permits|private|protected|public|record|requires|return|sealed|short|static|strictfp|super|switch|synchronized|this|throw|throws|to|transient|transitive|try|uses|var|void|volatile|while|with|yield|true|false)\b|\b\d[\w.]*\b/g;

function renderEditor() {
    const lines = [element("div", undefined, "code-line")];
    const text = source.value;
    let offset = 0;

    function append(value, style) {
        value.split("\n").forEach((part, index) => {
            if (index > 0) lines.push(element("div", undefined, "code-line"));
            if (part) lines.at(-1).append(style ? element("span", part, style) : document.createTextNode(part));
        });
    }

    for (const match of text.matchAll(javaTokens)) {
        append(text.slice(offset, match.index));
        const token = match[0];
        const style = token.startsWith("/") ? "comment" : /^["'\d]/.test(token) ? "literal" : "keyword";
        append(token, style);
        offset = match.index + token.length;
    }
    append(text.slice(offset));

    const numbers = lines.map((line, index) => {
        const number = element("div", index + 1);
        if (index + 1 === selectedDefect?.lineNumber) {
            line.classList.add("selected-line");
            number.classList.add("selected-line");
        }
        return number;
    });
    // A range contains at most 200,001 lines, so avoid spreading the arrays into function calls.
    const codeFragment = document.createDocumentFragment();
    const gutterFragment = document.createDocumentFragment();
    lines.forEach(line => codeFragment.append(line));
    numbers.forEach(number => gutterFragment.append(number));
    code.replaceChildren(codeFragment);
    gutter.replaceChildren(gutterFragment);
    syncScroll();
}

function updateSelection(defect) {
    const previous = selectedDefect;
    selectedDefect = defect;
    for (const line of [previous?.lineNumber, defect.lineNumber]) {
        const selected = line === defect.lineNumber;
        code.children[line - 1]?.classList.toggle("selected-line", selected);
        gutter.children[line - 1]?.classList.toggle("selected-line", selected);
    }
    renderFindings();
    byId("findings").querySelector('[aria-pressed="true"]')?.focus({ preventScroll: true });
    if (code.children[defect.lineNumber - 1]) {
        source.scrollTop = (defect.lineNumber - 1) * code.children[0].offsetHeight - source.clientHeight / 3;
        syncScroll();
    }
}

function stats(id, report) {
    const entries = [["Total defects", report?.totalDefects], ...severities.map(severity => [
        severity[0] + severity.slice(1).toLowerCase(), report?.severityCounts[severity], severity.toLowerCase()
    ])];
    byId(id).replaceChildren(...entries.map(([label, count, style]) => {
        const card = element("div", undefined, "stat");
        card.append(element("span", label), element("strong", hasCoverage(report) ? count : "—", style));
        return card;
    }));
}

function categorySummary(id, report) {
    byId(id).replaceChildren(...Object.entries(categories).map(([key, title]) => {
        const row = element("div", undefined, "category-row");
        const count = report?.categoryCounts[key] ?? 0;
        const bar = element("progress");
        bar.max = report?.totalDefects || 1;
        bar.value = count;
        bar.setAttribute("aria-label", title + " share of total defects");
        row.append(element("span", title), element("strong", hasCoverage(report) ? count : "—"), bar);
        return row;
    }));
}

function chart(report) {
    const total = hasCoverage(report) ? report.totalDefects : null;
    const ring = element("div", undefined, "ring");
    ring.setAttribute("aria-hidden", "true");
    const high = total ? report.severityCounts.HIGH / total * 100 : 0;
    const medium = total ? high + report.severityCounts.MEDIUM / total * 100 : 0;
    ring.style.background = total
        ? "conic-gradient(var(--high) 0 " + high + "%, var(--medium) " + high + "% " + medium + "%, var(--low) " + medium + "% 100%)"
        : "#28364e";
    ring.append(element("strong", total ?? "—"));

    const legend = element("ul");
    severities.forEach(level => legend.append(element("li", level + " · " +
        (hasCoverage(report) ? report.severityCounts[level] : "—"), level.toLowerCase())));
    const visual = element("div", undefined, "chart");
    visual.append(ring, legend);
    byId("severity-chart").replaceChildren(visual);
}

function coverage(report) {
    if (report.origin === "demo") return "Demo report · Illustrative findings only.";
    if (!report.engineResults) {
        const pending = report.engines.filter(engine => !engine.implemented);
        if (pending.length === report.engines.length) return "All detection engines are pending implementation. Defect status is undetermined.";
        if (pending.length) return "Partial coverage. Pending engines: " + pending.map(engine => engine.name).join(", ") + ".";
        return "All detection engines ran.";
    }
    const named = status => report.engineResults.filter(result => result.status === status).map(result => result.name);
    const failed = named("FAILED");
    const skipped = named("SKIPPED");
    const partial = named("PARTIAL");
    const details = [
        failed.length ? "Failed: " + failed.join(", ") + "." : "",
        partial.length ? "Incomplete: " + partial.join(", ") + "." : "",
        skipped.length ? "Pending: " + skipped.join(", ") + "." : ""
    ].filter(Boolean).join(" ");
    if (report.status === "COMPLETE") return "All detection engines ran successfully.";
    if (report.status === "PARTIAL") return "Partial analysis. " + details + " Results may be incomplete.";
    if (!failed.length && !partial.length) return "All detection engines are pending implementation. Defect status is undetermined.";
    return "No detection engine completed successfully. " + details + " Defect status is undetermined.";
}

function warning(report) {
    if (!report || report.origin === "demo" || !report.status || report.status === "COMPLETE") return "";
    return coverage(report);
}

function engineName(report, defect) {
    const ids = defect.detectedBy?.length ? defect.detectedBy : [defect.engine].filter(Boolean);
    if (report.origin === "demo") {
        const names = ids.map(id => demoEngineNames[id]).filter(Boolean);
        return names.length ? "Sample attribution · " + names.join(", ") : "";
    }
    return ids.map(id => report.engines.find(engine => engine.id === id)?.name).filter(Boolean).join(", ");
}

function emptyFindings(report) {
    return hasCoverage(report) ? "The report contains no findings." : "No live detection was performed.";
}

function describe(defect) {
    const detail = element("div", undefined, "defect-detail");
    const position = "Line " + defect.lineNumber + (defect.columnNumber ? " · Column " + defect.columnNumber : "");
    detail.append(element("strong", position), element("p", defect.description),
        element("p", "Suggested solution — " + defect.suggestedSolution));
    return detail;
}

function renderFindings() {
    const box = byId("findings");
    const report = activeReport();
    const current = report && report.sourceCode === source.value && report.fileName === fileName.value.trim();
    byId("open-report").hidden = !report;
    box.replaceChildren();
    if (pending) {
        box.append(element("p", "Analyzing the submitted source…", "empty"));
        return;
    }
    if (!current) {
        const message = mode.checked ? "Load the built-in sample, then select Analyze Code to view its illustrative findings." :
            report ? "The editor has changed. Analyze the current source to update these findings." :
                "Analyze Java source to see its findings here.";
        box.append(element("p", message, "empty"));
        return;
    }
    box.append(element("p", coverage(report)));
    if (!report.defects.length) {
        box.append(element("p", emptyFindings(report), "empty"));
    }
    report.defects.forEach(defect => {
        const card = element("button", undefined, "defect-card");
        card.setAttribute("aria-pressed", String(defect.id === selectedDefect?.id));
        card.append(element("strong", defect.name),
            element("span", defect.severity + " · " + categories[defect.category] + " · Line " + defect.lineNumber,
                defect.severity.toLowerCase()));
        card.append(element("span", defect.description, "muted"));
        card.addEventListener("click", () => updateSelection(defect));
        box.append(card);
        if (defect.id === selectedDefect?.id) box.append(describe(defect));
    });
}

function renderTable() {
    const report = activeReport();
    const query = byId("search").value.trim().toLowerCase();
    const severity = byId("severity-filter").value;
    const category = byId("category-filter").value;
    const matching = (report?.defects ?? []).filter(defect =>
        (!severity || defect.severity === severity) &&
        (!category || defect.category === category) &&
        [defect.name, defect.description, defect.suggestedSolution, categories[defect.category], defect.lineNumber,
            engineName(report, defect)]
            .join(" ").toLowerCase().includes(query));

    const rows = document.createDocumentFragment();
    matching.forEach(defect => {
        const row = element("tr");
        const cell = element("td");
        const details = element("details");
        details.append(element("summary", defect.name), describe(defect));
        cell.append(details);
        row.append(cell, element("td", defect.severity, defect.severity.toLowerCase()),
            element("td", categories[defect.category]), element("td", engineName(report, defect) || "—"),
            element("td", defect.lineNumber));
        rows.append(row);
    });
    byId("defect-rows").replaceChildren(rows);
    byId("table-status").textContent = !report ? "" : !report.defects.length ? emptyFindings(report) :
        matching.length + " of " + report.defects.length + " findings shown";
}

function renderQuality(id, report, detailed) {
    const box = byId(id);
    box.replaceChildren();
    if (!report?.quality) {
        box.append(element("p", report ? "This report has no quality score." : "Run an analysis to see its quality score.", "empty"));
        return;
    }
    const quality = report.quality;
    const head = element("div", undefined, "score");
    head.append(element("strong", quality.score ?? "—", scoreClass(quality.score)),
        element("span", quality.score == null ? "Not scored" : "out of 100"));
    box.append(head, element("p", quality.basis));
    if (detailed) {
        const table = element("table", undefined, "compact");
        const thead = element("thead");
        const headRow = element("tr");
        ["Severity", "Findings", "Weight", "Points"].forEach(title => {
            const cell = element("th", title);
            cell.scope = "col";
            headRow.append(cell);
        });
        thead.append(headRow);
        const body = element("tbody");
        quality.breakdown.forEach(line => {
            const row = element("tr");
            row.append(element("td", line.severity, line.severity.toLowerCase()), element("td", line.count),
                element("td", "× " + line.weight), element("td", "−" + line.points));
            body.append(row);
        });
        table.append(thead, body);
        box.append(table, element("p", "Formula: " + quality.formula, "formula"));
    }
    box.append(element("p", quality.disclaimer, "muted small"));
}

function renderMetrics(report) {
    const box = byId("report-metrics");
    box.replaceChildren();
    const metrics = report?.metrics;
    if (!metrics) {
        box.append(element("p", "No execution metrics are available for this report.", "empty"));
        return;
    }
    const demo = report.origin === "demo";
    const list = element("dl", undefined, "metrics");
    [
        ["Total analysis time", demo ? "Not measured in Demo Mode" : formatMs(metrics.totalTimeMs)],
        ["Findings returned by engines", metrics.rawFindings],
        ["Duplicate findings merged", metrics.duplicatesRemoved],
        ["Findings in this report", metrics.reportedFindings],
        ["Engines succeeded / partial", metrics.succeededEngines + " / " + metrics.partialEngines],
        ["Engines failed / skipped", metrics.failedEngines + " / " + metrics.skippedEngines]
    ].forEach(([label, value]) => list.append(element("dt", label), element("dd", value)));
    box.append(list);
}

function renderEngineRuns(report) {
    const rows = document.createDocumentFragment();
    (report?.engineResults ?? []).forEach(result => {
        const row = element("tr");
        const time = report.origin === "demo" || result.status === "SKIPPED" ? "—" : formatMs(result.durationMs);
        row.append(element("td", result.name), element("td", result.status, runStateClass[result.status]),
            element("td", time), element("td", result.findings), element("td", result.message));
        rows.append(row);
    });
    byId("engine-run-rows").replaceChildren(rows);
    byId("engine-run-rows").closest("article").hidden = !report?.engineResults;
}

function renderReports() {
    const report = activeReport();
    const latest = byId("latest-analysis");
    stats("dashboard-stats", report);
    stats("report-stats", report);
    categorySummary("dashboard-categories", report);
    categorySummary("report-categories", report);
    chart(report);
    latest.replaceChildren();
    const meta = report ? [
        report.fileName,
        report.origin === "live" ? report.executionTimeMs + " ms" : "",
        hasCoverage(report) ? report.totalDefects + " findings" : "No engines ran"
    ].filter(Boolean).join(" · ") : "";
    if (report) {
        const link = element("a", "View analysis report");
        link.href = "#report";
        latest.append(element("strong", meta), element("p", coverage(report)), link);
    } else {
        latest.append(element("p", "No analyses in this mode yet. Start a new analysis to see a summary."));
    }
    byId("report-meta").textContent = report ? meta + " · " + coverage(report) : "Run an analysis to create a report.";
    byId("report-body").hidden = !report;
    byId("report-empty").hidden = Boolean(report);
    byId("export-report").disabled = !report;
    byId("download-pdf").disabled = !report || (report.origin === "live" && !report.analysisId);
    byId("download-pdf").title = report?.origin === "live" && !report.analysisId
        ? "This report could not be saved, so a PDF is unavailable." : "";
    byId("report-action-status").textContent = "";
    const alert = warning(report);
    byId("report-warning").hidden = !alert;
    byId("report-warning").textContent = alert;
    renderQuality("dashboard-score", report, false);
    renderQuality("report-score", report, true);
    renderMetrics(report);
    renderEngineRuns(report);
    renderFindings();
    renderTable();
}

function editorChanged() {
    inputRevision++;
    if (pending) cancelPending();
    selectedDefect = null;
    renderEditor();
    if (reports.demo && !matchesSample()) {
        reports.demo = null;
        renderReports();
    } else {
        renderFindings();
    }
    setStatus("");
}

function setEditor(name, text) {
    fileName.value = name;
    source.value = text;
    source.scrollTop = 0;
    source.scrollLeft = 0;
    editorChanged();
}

function cancelPending() {
    pending?.abort();
    pending = null;
    byId("analyze-code").disabled = false;
}

async function runAnalysis() {
    const name = fileName.value.trim();
    const text = source.value;
    if (mode.checked) {
        if (!matchesSample()) {
            setStatus("Use Load Sample Code to restore the original example, or turn off Demo Mode to submit your edits.", "error");
            return;
        }
        reports.demo = { ...demoReport, origin: "demo", sourceCode: sampleSource };
        renderReports();
        setStatus("Sample report ready.", "success");
        return;
    }
    if (!/^[^/\\\x00-\x1f\x7f]+\.java$/i.test(name) || name.length > 255) {
        setStatus("Use a .java file name without a directory.", "error");
        fileName.focus();
        return;
    }
    if (!text.trim() || text.length > 200000) {
        setStatus("Enter between 1 and 200,000 characters of Java source.", "error");
        source.focus();
        return;
    }
    const request = new AbortController();
    pending = request;
    selectedDefect = null;
    renderEditor();
    byId("analyze-code").disabled = true;
    renderFindings();
    setStatus("Analysis request in progress…");

    try {
        const result = await analyzeSource(name, text, request.signal);
        if (pending !== request) return;
        reports.live = { ...result, origin: "live", sourceCode: text };
        renderEngines(result.engines, result.engineResults);
        loadHistory();
        setStatus(coverage(reports.live), hasCoverage(reports.live) ? "success" : "");
    } catch (error) {
        if (!request.signal.aborted) {
            setStatus(error instanceof TypeError ? "Could not reach the server. Check that Spring Boot is running." : error.message, "error");
        }
    } finally {
        if (pending === request) {
            cancelPending();
            renderReports();
        }
    }
}

for (const title of Object.entries(categories)) {
    const option = element("option", title[1]);
    option.value = title[0];
    byId("category-filter").append(option);
}
["search", "severity-filter", "category-filter"].forEach(id => byId(id).addEventListener("input", renderTable));
source.addEventListener("input", editorChanged);
source.addEventListener("scroll", syncScroll);
fileName.addEventListener("input", editorChanged);
window.addEventListener("hashchange", navigate);
byId("start-analysis").addEventListener("click", () => setTimeout(() => source.focus()));
byId("load-sample").addEventListener("click", () => {
    if (mode.checked) {
        setEditor(sampleFileName, sampleSource);
    } else {
        setEditor("LogicSample.java", liveSample);
    }
});
byId("clear-code").addEventListener("click", () => {
    setEditor("Main.java", "");
    source.focus();
});
byId("file-upload").addEventListener("change", async event => {
    const file = event.target.files[0];
    event.target.value = "";
    if (!file) return;
    if (!/\.java$/i.test(file.name) || file.name.length > 255 || file.size > 800000) {
        setStatus("Upload a .java file with up to 200,000 characters and a name up to 255 characters.", "error");
        return;
    }
    const revision = ++inputRevision;
    try {
        const text = await file.text();
        if (revision !== inputRevision) return;
        if (text.length > 200000 || !text.trim()) {
            setStatus("The file must contain between 1 and 200,000 characters of Java source.", "error");
            return;
        }
        setEditor(file.name, text);
        setStatus("Java file loaded.", "success");
    } catch {
        if (revision === inputRevision) setStatus("The file could not be read.", "error");
    }
});

mode.checked = false;
mode.addEventListener("change", () => {
    cancelPending();
    selectedDefect = null;
    renderEditor();
    byId("mode-notice").hidden = !mode.checked;
    setStatus("");
    renderReports();
});
byId("analyze-code").addEventListener("click", runAnalysis);
byId("export-report").addEventListener("click", () => {
    const { sourceCode, ...report } = activeReport();
    const url = URL.createObjectURL(new Blob([JSON.stringify(report, null, 2)], { type: "application/json" }));
    const link = element("a");
    link.href = url;
    link.download = (report.origin === "demo" ? "demo-" : "") + report.fileName + "-report.json";
    link.click();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
});

function downloadBlob(blob, name) {
    const url = URL.createObjectURL(blob);
    const link = element("a");
    link.href = url;
    link.download = name;
    link.click();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
}

async function downloadPdf() {
    const report = activeReport();
    if (!report) return;
    const status = byId("report-action-status");
    if (report.origin === "live") {
        const link = element("a");
        link.href = pdfUrl(report.analysisId);
        link.click();
        return;
    }
    const button = byId("download-pdf");
    button.disabled = true;
    status.textContent = "Creating the demo PDF…";
    try {
        const { sourceCode, origin, ...payload } = report;
        downloadBlob(await fetchDemoPdf(payload), "demo-" + report.fileName + "-report.pdf");
        status.textContent = "";
    } catch (error) {
        status.textContent = error instanceof TypeError ? "Could not reach the server. Check that Spring Boot is running." : error.message;
    } finally {
        button.disabled = false;
    }
}

function setHistoryStatus(message, type = "") {
    const status = byId("history-status");
    status.textContent = message;
    status.className = type;
}

function historyLabel(entry) {
    return entry.fileName + " · " + formatDate(entry.analyzedAt) + " · " +
        (entry.score == null ? "not scored" : "score " + entry.score);
}

function renderHistory() {
    const rows = document.createDocumentFragment();
    historyEntries.forEach(entry => {
        const row = element("tr");
        const actionsCell = element("td");
        const actions = element("div", undefined, "row-actions");
        actionsCell.append(actions);
        const open = element("button", "Open");
        open.addEventListener("click", () => openAnalysis(entry.id));
        const pdf = element("a", "PDF", "button");
        pdf.href = pdfUrl(entry.id);
        pdf.setAttribute("aria-label", "Download PDF for " + entry.fileName);
        const remove = element("button", "Delete");
        remove.addEventListener("click", () => removeAnalysis(entry));
        actions.append(open, pdf, remove);
        const defects = entry.status === "NOT_ANALYZED" ? "—" :
            entry.totalDefects + " (H " + entry.highCount + " · M " + entry.mediumCount + " · L " + entry.lowCount + ")";
        row.append(element("td", entry.fileName), element("td", formatDate(entry.analyzedAt)),
            element("td", statusLabels[entry.status] ?? entry.status),
            element("td", entry.score ?? "—", scoreClass(entry.score)), element("td", defects), actionsCell);
        rows.append(row);
    });
    byId("history-rows").replaceChildren(rows);

    for (const [id, fallback] of [["compare-base", 1], ["compare-target", 0]]) {
        const select = byId(id);
        const previous = select.value;
        select.replaceChildren(...historyEntries.map(entry => {
            const option = element("option", historyLabel(entry));
            option.value = entry.id;
            return option;
        }));
        if (historyEntries.some(entry => entry.id === previous)) select.value = previous;
        else if (historyEntries[fallback]) select.value = historyEntries[fallback].id;
    }
    byId("compare-run").disabled = historyEntries.length < 2;
    if (!historyEntries.length) setHistoryStatus("No saved analyses yet. Live analyses are saved automatically.");
    else if (historyEntries.length < 2) setHistoryStatus("Run at least two live analyses to compare them.");
}

async function loadHistory() {
    try {
        historyEntries = await fetchHistory();
        setHistoryStatus("");
        renderHistory();
    } catch (error) {
        setHistoryStatus(error instanceof TypeError ? "Could not reach the server. Check that Spring Boot is running." : error.message, "error");
    }
}

async function openAnalysis(id) {
    try {
        const { report, sourceCode } = await fetchAnalysis(id);
        if (mode.checked) {
            mode.checked = false;
            mode.dispatchEvent(new Event("change"));
        }
        setEditor(report.fileName, sourceCode);
        reports.live = { ...report, origin: "live", sourceCode };
        renderReports();
        location.hash = "#report";
    } catch (error) {
        setHistoryStatus(error.message, "error");
        loadHistory();
    }
}

async function removeAnalysis(entry) {
    if (!confirm("Delete the saved analysis of " + entry.fileName + " from " + formatDate(entry.analyzedAt) + "?")) return;
    try {
        await deleteAnalysis(entry.id);
        if (reports.live?.analysisId === entry.id) {
            reports.live = { ...reports.live, analysisId: null };
            renderReports();
        }
        byId("comparison").replaceChildren();
        await loadHistory();
        setHistoryStatus("Analysis deleted.", "success");
    } catch (error) {
        await loadHistory();
        setHistoryStatus(error.message, "error");
    }
}

function changeCard(label, value, betterWhenHigher) {
    const card = element("div", undefined, "stat");
    const good = value === 0 || value == null ? "" : (value > 0) === betterWhenHigher ? "success" : "high";
    card.append(element("span", label), element("strong", value == null ? "—" : signed(value), good));
    return card;
}

function defectList(title, defects) {
    const section = element("div", undefined, "change-list");
    section.append(element("h3", title + " (" + defects.length + ")"));
    if (!defects.length) section.append(element("p", "None.", "muted"));
    const list = element("ul");
    defects.forEach(defect => list.append(element("li", defect.severity + " · " + categories[defect.category] +
        " · Line " + defect.lineNumber + " · " + defect.name, defect.severity.toLowerCase())));
    section.append(list);
    return section;
}

async function runComparison() {
    const baseId = byId("compare-base").value;
    const targetId = byId("compare-target").value;
    const box = byId("comparison");
    if (baseId === targetId) {
        box.replaceChildren(element("p", "Choose two different analyses.", "error"));
        return;
    }
    box.replaceChildren(element("p", "Comparing…", "muted"));
    try {
        const result = await compareAnalyses(baseId, targetId);
        const cards = element("div", undefined, "stats");
        cards.append(changeCard("Score change", result.scoreChange, true),
            changeCard("Total defects", result.totalDefectChange, false),
            ...severities.map(level => changeCard(level[0] + level.slice(1).toLowerCase() + " severity",
                result.severityChanges[level], false)));
        const byCategory = element("p", "By category: " + Object.entries(categories)
            .map(([key, title]) => title + " " + signed(result.categoryChanges[key])).join(" · "));
        const summary = element("p", historyLabel(result.base) + "  →  " + historyLabel(result.target));
        const lists = element("div", undefined, "overview");
        lists.append(defectList("New findings", result.newDefects), defectList("Resolved findings", result.resolvedDefects));
        box.replaceChildren(summary, cards, byCategory,
            element("p", result.unchangedDefects + " findings appear in both analyses.", "muted"), lists);
        result.notes.forEach(note => box.prepend(element("div", note, "notice warning")));
    } catch (error) {
        box.replaceChildren(element("p", error.message, "error"));
        loadHistory();
    }
}

byId("download-pdf").addEventListener("click", downloadPdf);
byId("refresh-history").addEventListener("click", loadHistory);
byId("compare-run").addEventListener("click", runComparison);

navigate();
renderEditor();
renderReports();
fetchEngines().then(engines => {
    if (!reports.live) renderEngines(engines);
}).catch(() => {
    if (!reports.live) byId("engine-status").textContent = "Live engine status is unavailable. Try refreshing the page.";
});
