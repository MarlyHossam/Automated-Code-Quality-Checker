import {
    analyzeSource, clearHistory, compareAnalyses, fetchEngines, fetchHistory, fetchHistoryEntry, fetchPdfReport
} from "./api.js";
import { demoReport, sampleFileName, sampleSource } from "./demo-data.js?v=5a";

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
const runStatuses = {
    COMPLETED: "Completed", PARTIAL: "Partial", FAILED: "Failed", TIMED_OUT: "Timed out", SKIPPED: "Not run"
};
const produced = run => run.status === "COMPLETED" || run.status === "PARTIAL";
const reports = { live: null, demo: null };
let selectedDefect = null;
let pending = null;
let inputRevision = 0;
let historyEntries = [];
let historyRequest = 0;

const activeReport = () => reports[mode.checked ? "demo" : "live"];
const matchesSample = () => fileName.value === sampleFileName && source.value === sampleSource;
const hasCoverage = report => report?.origin === "demo" || (report?.engineRuns
    ? report.engineRuns.some(produced)
    : Boolean(report?.engines.some(engine => engine.implemented)));
function scoreText(score, grade, partialCoverage) {
    if (score == null) return "Unavailable";
    return score + " · " + (partialCoverage || !grade ? "Provisional" : grade);
}
const gradeClass = grade => ({ A: "success", B: "success", C: "medium", D: "medium", F: "high" })[grade] ?? "";
const formatTime = iso => new Date(iso).toLocaleString(undefined, { dateStyle: "medium", timeStyle: "medium" });
const signed = value => (value > 0 ? "+" : "") + value;

function element(tag, value, className) {
    const node = document.createElement(tag);
    if (value !== undefined) node.textContent = value;
    if (className) node.className = className;
    return node;
}

function setupSidebar() {
    const sidebar = byId("sidebar");
    const toggle = byId("sidebar-toggle");
    const menu = byId("menu");
    const mobile = matchMedia("(max-width: 760px)");
    let collapsed = false;
    try { collapsed = localStorage.getItem("sidebarCollapsed") === "true"; } catch { /* Session only */ }
    sidebar.querySelectorAll("nav a").forEach(link => {
        link.title = link.querySelector("b").textContent;
        link.setAttribute("aria-label", link.title);
    });

    function display(open = false) {
        const overlay = mobile.matches && open;
        const rail = !mobile.matches && collapsed;
        document.body.classList.toggle("rail", rail);
        document.body.classList.toggle("menu-open", overlay);
        menu.hidden = !mobile.matches;
        document.querySelector("main").inert = overlay;
        byId("shade").hidden = !overlay;
        menu.setAttribute("aria-expanded", String(overlay));
        toggle.setAttribute("aria-expanded", String(mobile.matches ? overlay : !rail));
        toggle.title = mobile.matches ? "Close menu" : rail ? "Expand sidebar" : "Collapse sidebar";
        toggle.setAttribute("aria-label", toggle.title);
        toggle.textContent = mobile.matches ? "\u00d7 Close" : "";
        if (overlay) toggle.focus();
        else if (mobile.matches && sidebar.contains(document.activeElement)) menu.focus();
    }

    menu.onclick = () => display(true);
    toggle.onclick = () => {
        if (!mobile.matches) {
            collapsed = !collapsed;
            try { localStorage.setItem("sidebarCollapsed", String(collapsed)); } catch { /* Session only */ }
        }
        display();
    };
    byId("shade").onclick = () => { display(); menu.focus(); };
    sidebar.addEventListener("click", event => {
        if (mobile.matches && event.target.closest("a")) display();
    });
    document.addEventListener("keydown", event => {
        if (event.key === "Escape" && !byId("shade").hidden) display();
    });
    mobile.addEventListener("change", () => display());
    display();
}

setupSidebar();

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

function runSummary(run) {
    if (run.status === "SKIPPED") return "";
    return "Last run: " + runStatuses[run.status] + " · " + run.durationMs + " ms" +
        (produced(run) ? " · " + run.defectsFound + " findings" : "");
}

function renderEngines(engines, runs = []) {
    const status = byId("engine-status");
    status.hidden = true;
    byId("engine-list").replaceChildren(...engines.map(engine => {
        const card = element("div", undefined, "engine-card");
        card.append(element("h3", engine.name),
            element("p", engine.owner),
            element("p", engine.purpose),
            element("p", engine.implemented ? "Implemented" : "Pending implementation",
                engine.implemented ? "engine-state success" : "engine-state"));
        const run = runs.find(candidate => candidate.id === engine.id);
        if (run && runSummary(run)) {
            card.append(element("p", runSummary(run),
                run.status === "COMPLETED" ? "muted" : run.status === "PARTIAL" ? "medium" : "error"));
        }
        return card;
    }));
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
    const quality = report?.qualityScore;
    const available = hasCoverage(report);
    const entries = [
        ["Quality score", report ? scoreText(quality.score, quality.grade, quality.partialCoverage) : "—",
            quality?.partialCoverage ? "medium" : gradeClass(quality?.grade)],
        ["Total defects", available ? report.totalDefects : "—"],
        ...severities.map(severity => [
            severity[0] + severity.slice(1).toLowerCase(), available ? report.severityCounts[severity] : "—", severity.toLowerCase()
        ])];
    byId(id).replaceChildren(...entries.map(([label, count, style]) => {
        const card = element("div", undefined, "stat");
        const value = element("strong", count, style);
        if (quality && label === "Quality score") {
            if (quality.score == null) value.classList.add("unavailable");
            else if (quality.partialCoverage || !quality.grade) {
                value.replaceChildren(String(quality.score), element("small", "Provisional"));
            }
        }
        card.append(element("span", label), value);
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
    const runs = report.engineRuns ?? report.engines.map(engine => ({
        ...engine, status: engine.implemented ? "COMPLETED" : "SKIPPED"
    }));
    const names = status => runs.filter(run => run.status === status).map(run => run.name);
    const failed = [...names("FAILED"), ...names("TIMED_OUT")];
    const skipped = names("SKIPPED");
    const incomplete = names("PARTIAL");
    const failure = (failed.length ? " Did not finish: " + failed.join(", ") + "." : "") +
        (incomplete.length ? " Incomplete results: " + incomplete.join(", ") + "." : "");
    const details = (skipped.length ? " Skipped: " + skipped.join(", ") + "." : "") + failure;
    if (report.qualityScore.score == null) {
        return "Quality score unavailable. No engine returned usable results." + details;
    }
    if (report.qualityScore.partialCoverage) {
        return "Partial coverage. The score is provisional because some checks did not finish. " +
            "Additional defects may exist. A letter grade requires complete coverage." + details;
    }
    return "All detection engines completed their checks.";
}

function renderEngineRuns(report) {
    const rows = document.createDocumentFragment();
    const runs = report?.engineRuns ?? [];
    runs.forEach(run => {
        const row = element("tr");
        const style = { COMPLETED: "success", PARTIAL: "medium", SKIPPED: "muted" }[run.status] ?? "error";
        row.append(element("td", run.name),
            element("td", report.origin === "demo" ? "Sample: " + runStatuses[run.status] : runStatuses[run.status] ?? run.status, style),
            element("td", run.durationMs == null || run.status === "SKIPPED" ? "—" : run.durationMs + " ms"),
            element("td", produced(run) ? run.defectsFound : "—"),
            element("td", run.message ?? "", "muted"));
        rows.append(row);
    });
    byId("engine-run-rows").replaceChildren(rows);
    const note = !report ? "" : report.origin === "demo" ? "Detection engines are not run in Demo Mode." :
        (report.duplicatesRemoved ? report.duplicatesRemoved + " duplicate finding" +
            (report.duplicatesRemoved === 1 ? " was" : "s were") + " removed. " : "") +
        "Findings counts are before duplicates are removed.";
    byId("engine-run-note").textContent = note;
    byId("engine-run-note").className = "muted";
}

function engineName(report, defect) {
    const engines = report.engines ?? report.engineRuns ?? [];
    return engines.find(engine => engine.id === defect.engine)?.name || "Engine unavailable";
}

function emptyFindings(report) {
    if (report.qualityScore.score == null) return "Code quality could not be assessed.";
    return report.qualityScore.partialCoverage
        ? "The completed checks found no defects. Other checks were unavailable."
        : "No defects were detected.";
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
    const current = report && report.sourceCode === source.value && report.fileName === fileName.value;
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
        card.append(element("small", engineName(report, defect)),
            element("span", defect.description, "muted"));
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
        report.analyzedAt ? formatTime(report.analyzedAt) : "",
        report.origin === "live" ? report.executionTimeMs + " ms" : "",
        hasCoverage(report) ? report.totalDefects + " findings" : "No usable results",
        report.duplicatesRemoved ? report.duplicatesRemoved + " duplicates removed" : ""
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
    const pdf = byId("pdf-report");
    pdf.disabled = !report?.id || report.origin !== "live";
    pdf.title = report?.origin === "demo" ? "PDF reports are available for live analyses." : "";
    byId("report-status").textContent = "";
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
    // Submit the name exactly as entered or uploaded: leading and trailing spaces are part of a valid name.
    const name = fileName.value;
    const text = source.value;
    if (mode.checked) {
        if (!matchesSample()) {
            setStatus("Use Load Sample Code to restore the original example, or copy your edits before leaving Demo Mode.", "error");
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
        renderEngines(result.engines, result.engineRuns);
        setStatus("Analysis finished. See Detected defects for coverage.", result.qualityScore.score == null ? "error" :
            result.qualityScore.partialCoverage ? "medium" : "success");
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

const serverError = error => error instanceof TypeError
    ? "Could not reach the server. Check that Spring Boot is running." : error.message;

function showStatus(id, message, type = "") {
    byId(id).textContent = message;
    byId(id).className = type;
}

function download(blob, name) {
    const url = URL.createObjectURL(blob);
    const link = element("a");
    link.href = url;
    link.download = name;
    link.click();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
}

async function downloadPdf(id, javaFileName, statusId) {
    showStatus(statusId, "Creating the PDF report…");
    try {
        download(await fetchPdfReport(id), javaFileName.replace(/\.java$/i, "") + "-report.pdf");
        showStatus(statusId, "PDF report downloaded.", "success");
    } catch (error) {
        showStatus(statusId, serverError(error), "error");
    }
}

function historyLabel(entry) {
    return formatTime(entry.analyzedAt) + " · " + entry.fileName + " · score " +
        scoreText(entry.qualityScore, entry.grade, entry.partialCoverage);
}

async function loadHistory() {
    const request = ++historyRequest;
    showStatus("history-status", "Loading history…");
    try {
        const entries = await fetchHistory();
        if (request !== historyRequest) return;
        historyEntries = entries;
        renderHistory();
    } catch (error) {
        if (request === historyRequest) showStatus("history-status", serverError(error), "error");
    }
}

function renderHistory() {
    const rows = document.createDocumentFragment();
    historyEntries.forEach(entry => {
        const row = element("tr");
        const actions = element("td", undefined, "row-actions");
        const open = element("button", "Open");
        open.setAttribute("aria-label", "Open the analysis of " + entry.fileName + " from " + formatTime(entry.analyzedAt));
        open.addEventListener("click", () => openHistoryEntry(entry.id));
        const pdf = element("button", "PDF");
        pdf.setAttribute("aria-label", "Download the PDF report of " + entry.fileName + " from " + formatTime(entry.analyzedAt));
        pdf.addEventListener("click", () => downloadPdf(entry.id, entry.fileName, "history-status"));
        actions.append(open, pdf);
        const counts = severities.map(level => entry.severityCounts[level]).join(" · ");
        row.append(element("td", formatTime(entry.analyzedAt)), element("td", entry.fileName),
            element("td", scoreText(entry.qualityScore, entry.grade, entry.partialCoverage),
                entry.partialCoverage ? "medium" : gradeClass(entry.grade)),
            element("td", entry.qualityScore == null ? "—" : entry.totalDefects),
            element("td", entry.qualityScore == null ? "—" : counts), actions);
        rows.append(row);
    });
    byId("history-rows").replaceChildren(rows);
    showStatus("history-status", historyEntries.length
        ? historyEntries.length + " saved " + (historyEntries.length === 1 ? "analysis" : "analyses") + ", newest first."
        : "No saved analyses yet. Live analyses appear here. Demo Mode results are not saved.");
    byId("clear-history").disabled = !historyEntries.length;

    const base = byId("compare-base");
    const target = byId("compare-target");
    const previous = [base.value, target.value];
    [base, target].forEach(select => select.replaceChildren(...historyEntries.map(entry => {
        const option = element("option", historyLabel(entry));
        option.value = entry.id;
        return option;
    })));
    const known = id => historyEntries.some(entry => entry.id === id);
    base.value = known(previous[0]) ? previous[0] : (historyEntries[1] ?? historyEntries[0])?.id ?? "";
    target.value = known(previous[1]) ? previous[1] : historyEntries[0]?.id ?? "";
    [base, target].forEach(select => {
        const update = () => {
            select.nextElementSibling.textContent = select.selectedOptions[0]?.textContent ?? "";
        };
        select.onchange = update;
        update();
    });
    byId("compare-run").disabled = historyEntries.length < 2;
}

async function openHistoryEntry(id) {
    showStatus("history-status", "Opening the analysis…");
    try {
        const entry = await fetchHistoryEntry(id);
        if (mode.checked) {
            mode.checked = false;
            mode.dispatchEvent(new Event("change"));
        }
        setEditor(entry.report.fileName, entry.sourceCode);
        reports.live = { ...entry.report, origin: "live", sourceCode: entry.sourceCode };
        renderEngines(entry.report.engines, entry.report.engineRuns);
        renderReports();
        location.hash = "#report";
    } catch (error) {
        showStatus("history-status", serverError(error), "error");
    }
}

function defectList(title, defects, emptyMessage, neutral) {
    const section = element("div");
    section.append(element("h3", title));
    if (!defects.length) {
        section.append(element("p", emptyMessage, "muted"));
        return section;
    }
    const list = element("ul", undefined, "defect-list");
    defects.forEach(defect => {
        const item = element("li");
        item.append(element("strong", defect.name), element("span",
            defect.severity + " · " + categories[defect.category] + " · Line " + defect.lineNumber,
            neutral ? "" : defect.severity.toLowerCase()));
        list.append(item);
    });
    section.append(list);
    return section;
}

function renderComparison(comparison) {
    const { base, target } = comparison;
    const output = byId("comparison");
    if (base.qualityScore == null || target.qualityScore == null) {
        output.replaceChildren(element("p", "Comparison unavailable. At least one analysis returned no usable results.", "medium"));
        return;
    }
    const partial = base.partialCoverage || target.partialCoverage;
    const later = partial ? "Detected only in the later analysis" : "New defects";
    const earlier = partial ? "Detected only in the earlier analysis" : "Resolved defects";
    const card = (label, value, style) => {
        const stat = element("div", undefined, "stat");
        stat.append(element("span", label), element("strong", value, value === "Unavailable" ? "unavailable" : partial ? "" : style));
        return stat;
    };
    const change = (value, betterWhenLower) => value === 0 ? "" :
        (value < 0) === betterWhenLower ? "success" : "high";
    const statCards = element("div", undefined, "stats");
    statCards.append(
        card("Score change", partial || comparison.scoreChange == null ? "Unavailable" : signed(comparison.scoreChange),
            comparison.scoreChange == null ? "" : change(comparison.scoreChange, false)),
        card(partial ? "Change in detected findings" : "Defect change", signed(comparison.totalDefectsChange), change(comparison.totalDefectsChange, true)),
        card(later, comparison.newDefects.length, comparison.newDefects.length ? "high" : ""),
        card(earlier, comparison.resolvedDefects.length, comparison.resolvedDefects.length ? "success" : ""),
        card(partial ? "Detected in both analyses" : "Unchanged", comparison.unchangedDefects));
    const severityText = severities.map(level => level + " " + signed(comparison.severityChanges[level])).join(" · ");
    const summary = element("p", "From " + historyLabel(comparison.base) + " to " + historyLabel(comparison.target) +
        ". Severity changes: " + severityText + ".", "compare-summary");
    const lists = element("div", undefined, "compare-lists");
    lists.append(defectList(later, comparison.newDefects, partial ? "None." : "No new defects.", partial),
        defectList(earlier, comparison.resolvedDefects, partial ? "None." : "No resolved defects.", partial));
    output.replaceChildren(summary, statCards, lists);
    if (partial) {
        output.prepend(element("p", "Quality scores cannot be compared because coverage is incomplete. " +
            "Differences may reflect unavailable checks. A missing finding does not confirm a fix.", "medium"));
    }
}

async function runComparison() {
    const baseId = byId("compare-base").value;
    const targetId = byId("compare-target").value;
    if (baseId === targetId) {
        showStatus("compare-status", "Choose two different analyses.", "error");
        return;
    }
    showStatus("compare-status", "Comparing…");
    try {
        renderComparison(await compareAnalyses(baseId, targetId));
        showStatus("compare-status", "");
    } catch (error) {
        byId("comparison").replaceChildren();
        showStatus("compare-status", serverError(error), "error");
    }
}

byId("compare-run").addEventListener("click", runComparison);
byId("clear-history").addEventListener("click", async () => {
    if (!confirm("Delete all saved analyses from the server? Their PDF reports will no longer be available.")) return;
    try {
        await clearHistory();
        byId("comparison").replaceChildren();
        showStatus("compare-status", "");
        await loadHistory();
    } catch (error) {
        showStatus("history-status", serverError(error), "error");
    }
});
byId("pdf-report").addEventListener("click", () => {
    const report = activeReport();
    if (report?.id) downloadPdf(report.id, report.fileName, "report-status");
});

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
    setEditor(sampleFileName, sampleSource);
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

let liveEditor;
mode.checked = false;
mode.addEventListener("change", () => {
    cancelPending();
    selectedDefect = null;
    renderEditor();
    if (mode.checked) {
        liveEditor = { name: fileName.value, text: source.value };
        setEditor(sampleFileName, sampleSource);
        if (reports.live) renderEngines(reports.live.engines);
    } else {
        setEditor(liveEditor.name, liveEditor.text);
        if (reports.live) renderEngines(reports.live.engines, reports.live.engineRuns);
    }
    byId("mode-notice").hidden = !mode.checked;
    setStatus("");
    renderReports();
});
byId("analyze-code").addEventListener("click", runAnalysis);
byId("export-report").addEventListener("click", () => {
    const { sourceCode, ...report } = activeReport();
    download(new Blob([JSON.stringify(report, null, 2)], { type: "application/json" }),
        (report.origin === "demo" ? "demo-" : "") + report.fileName + "-report.json");
});

navigate();
renderEditor();
renderReports();
fetchEngines().then(engines => {
    if (!reports.live) renderEngines(engines);
}).catch(() => {
    if (!reports.live) byId("engine-status").textContent = "Live engine status is unavailable. Try refreshing the page.";
});
