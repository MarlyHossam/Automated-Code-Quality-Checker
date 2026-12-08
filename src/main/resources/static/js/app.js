import { analyzeSource, fetchEngines } from "./api.js";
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
let selectedDefect = null;
let pending = null;
let inputRevision = 0;

const activeReport = () => reports[mode.checked ? "demo" : "live"];
const matchesSample = () => fileName.value === sampleFileName && source.value === sampleSource;
const hasCoverage = report => report?.origin === "demo" || report?.engines.some(engine => engine.implemented);

function element(tag, value, className) {
    const node = document.createElement(tag);
    if (value !== undefined) node.textContent = value;
    if (className) node.className = className;
    return node;
}

function navigate() {
    const requested = location.hash.slice(1);
    const active = ["dashboard", "analyzer", "report"].includes(requested) ? requested : "analyzer";
    document.querySelectorAll("[data-view]").forEach(view => { view.hidden = view.id !== active; });
    document.querySelectorAll("nav a").forEach(link => {
        if (link.hash === "#" + active) link.setAttribute("aria-current", "page");
        else link.removeAttribute("aria-current");
    });
    if (active === "analyzer") syncScroll();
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

function renderEngines(engines) {
    const status = byId("engine-status");
    status.hidden = true;
    byId("engine-list").replaceChildren(...engines.map(engine => {
        const card = element("div", undefined, "engine-card");
        card.append(element("h3", engine.name),
            element("p", engine.owner),
            element("p", engine.purpose),
            element("p", engine.implemented ? "Implemented" : "Pending implementation",
                engine.implemented ? "engine-state success" : "engine-state"));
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
    const pending = report.engines.filter(engine => !engine.implemented);
    if (pending.length === report.engines.length) return "All detection engines are pending implementation. Defect status is undetermined.";
    if (pending.length) return "Partial coverage. Pending engines: " + pending.map(engine => engine.name).join(", ") + ".";
    return "All detection engines ran.";
}

function engineName(report, defect) {
    if (report.origin === "demo") {
        const name = demoEngineNames[defect.engine];
        return name ? "Sample attribution · " + name : "";
    }
    return report.engines.find(engine => engine.id === defect.engine)?.name ?? "";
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
        renderEngines(result.engines);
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

navigate();
renderEditor();
renderReports();
fetchEngines().then(engines => {
    if (!reports.live) renderEngines(engines);
}).catch(() => {
    if (!reports.live) byId("engine-status").textContent = "Live engine status is unavailable. Try refreshing the page.";
});
