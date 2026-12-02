/* My History page: loads practice records, renders summary cards, an SVG score
   bar chart, and the practice records table with create/edit/delete actions. */
const API = "/api";
const SPEECH_TYPES = ["Speech", "Presentation", "Interview answer"];
const INTERVIEW_TYPES = ["Job Interview", "Scholarship Interview"];
const AI_SCORE_LABELS = ["Relevance", "Structure", "Specificity", "Completeness", "Language clarity"];
const RULE_SCORE_LABELS = ["Relevance", "Communication", "Confidence proxy", "Content quality", "Language & grammar"];
const scoreFormat = new Intl.NumberFormat(undefined, {maximumFractionDigits: 1});
const dayFormat = new Intl.DateTimeFormat("en-GB", {dateStyle: "medium", timeZone: "UTC"});
const monthFormat = new Intl.DateTimeFormat("en-GB", {month: "short", year: "numeric", timeZone: "UTC"});
const timeFormat = new Intl.DateTimeFormat("en-US", {hour: "numeric", minute: "2-digit", hour12: true, timeZone: "UTC"});

let records = [];
let chartRange = "week";
const CHART_RANGES = [
    {value: "day", label: "Day", ms: 24 * 60 * 60 * 1000, bucket: "hour"},
    {value: "week", label: "Week", ms: 7 * 24 * 60 * 60 * 1000, bucket: "day"},
    {value: "month", label: "Month", ms: 31 * 24 * 60 * 60 * 1000, bucket: "day"},
    {value: "year", label: "Year", ms: 365 * 24 * 60 * 60 * 1000, bucket: "month"}
];

function escapeHtml(value) {
    return String(value ?? "").replace(/[&<>"']/g, c => ({"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;"}[c]));
}

async function api(path, options = {}) {
    const response = await fetch(API + path, {
        headers: {"Content-Type": "application/json"},
        cache: "no-store",
        ...options
    });
    if (response.status === 401) {
        window.location.replace("index.html");
        throw new Error("Please log in.");
    }
    if (!response.ok) throw new Error("Server error: " + response.status);
    return await response.json();
}

function practiceDate(record) {
    return record.date?.replace(" ", "T") + "Z";
}

function formatRecordDate(record) {
    const date = new Date(practiceDate(record));
    if (!Number.isFinite(date.getTime())) return record.date ?? "Date unavailable";
    return dayFormat.format(date) + " · " + timeFormat.format(date);
}

function formatScore(score) {
    return Number.isFinite(score) ? scoreFormat.format(score) + " / 100" : "Unscored";
}

function formatDuration(seconds) {
    if (!Number.isFinite(seconds)) return null;
    const rounded = Math.round(seconds);
    const minutes = Math.floor(rounded / 60);
    const remainder = rounded % 60;
    return minutes ? `${minutes}m ${remainder}s` : `${remainder}s`;
}

function recordDetails(record) {
    if (record.kind === "speech") {
        const details = [];
        if (Number.isFinite(record.confidencePercent)) details.push(`Confidence ${scoreFormat.format(record.confidencePercent)}%`);
        if (Number.isFinite(record.paceWpm)) details.push(`${scoreFormat.format(record.paceWpm)} words/min`);
        const duration = formatDuration(record.durationSeconds);
        if (duration) details.push(duration);
        return details.length ? escapeHtml(details.join(" · ")) : "No additional metrics";
    }
    const labels = record.aiReviewed ? AI_SCORE_LABELS : RULE_SCORE_LABELS;
    if (!Array.isArray(record.assessmentScores)) return "Assessment breakdown unavailable";
    return record.assessmentScores.map((score, index) =>
        `<span class="history-detail-score">${escapeHtml(labels[index] ?? `Score ${index + 1}`)} <b>${escapeHtml(formatScore(score))}</b></span>`
    ).join("");
}

function renderSummary() {
    const scored = records.filter(record => Number.isFinite(record.score));
    const average = scored.length ? scored.reduce((sum, record) => sum + record.score, 0) / scored.length : null;
    const best = scored.reduce((highest, record) => !highest || record.score > highest.score ? record : highest, null);
    const speechCount = records.filter(record => record.kind === "speech").length;
    document.getElementById("historyTotal").textContent = String(records.length);
    document.getElementById("historyAverage").textContent = average === null ? "—" : scoreFormat.format(average);
    document.getElementById("historyBest").textContent = best ? scoreFormat.format(best.score) : "—";
    document.getElementById("historyBestLabel").textContent = best
        ? `${best.kind === "speech" ? "Speech" : "Interview"} · ${escapeHtml(best.type)}` : "Your highest result";
    document.getElementById("historyMix").textContent = `${speechCount} · ${records.length - speechCount}`;
}

function bucketKey(date, bucket) {
    if (bucket === "hour") return date.getUTCFullYear() + "-" + date.getUTCMonth() + "-" + date.getUTCDate() + "-" + date.getUTCHours();
    if (bucket === "month") return date.getUTCFullYear() + "-" + date.getUTCMonth();
    return date.getUTCFullYear() + "-" + date.getUTCMonth() + "-" + date.getUTCDate();
}

function bucketLabel(date, bucket) {
    if (bucket === "hour") return timeFormat.format(date) + " – " + timeFormat.format(new Date(date.getTime() + 60 * 60 * 1000));
    if (bucket === "month") return monthFormat.format(date);
    return dayFormat.format(date);
}

function renderChart() {
    const chart = document.getElementById("historyChart");
    const status = document.getElementById("historyChartStatus");
    const range = CHART_RANGES.find(option => option.value === chartRange) ?? CHART_RANGES[1];
    const now = Date.now();
    const filtered = records.filter(record => {
        const time = new Date(practiceDate(record)).getTime();
        return Number.isFinite(time) && now - time < range.ms;
    }).sort((a, b) => new Date(practiceDate(a)) - new Date(practiceDate(b)));
    if (!filtered.length) {
        chart.innerHTML = "";
        status.textContent = `No scored practices in the last ${range.label.toLowerCase()}.`;
        return;
    }
    const buckets = [];
    const indexByKey = new Map();
    filtered.forEach(record => {
        const date = new Date(practiceDate(record));
        const key = bucketKey(date, range.bucket);
        if (!indexByKey.has(key)) {
            indexByKey.set(key, buckets.length);
            buckets.push({date, records: []});
        }
        buckets[indexByKey.get(key)].records.push(record);
    });
    status.textContent = `${filtered.length} practice${filtered.length === 1 ? "" : "s"} in the last ${range.label.toLowerCase()}.`;

    const width = 900, height = 280;
    const margin = {top: 20, right: 24, bottom: 42, left: 54};
    const plotWidth = width - margin.left - margin.right;
    const plotHeight = height - margin.top - margin.bottom;
    const band = plotWidth / buckets.length;
    const barWidth = Math.min(46, band * 0.62);
    const x = index => margin.left + index * band + band / 2;
    const y = score => margin.top + (100 - score) * plotHeight / 100;
    const grid = [0, 25, 50, 75, 100].map(score => {
        const position = y(score);
        return `<line x1="${margin.left}" y1="${position}" x2="${width - margin.right}" y2="${position}" class="history-chart__grid"></line>` +
            `<text x="${margin.left - 12}" y="${position + 4}" text-anchor="end" class="history-chart__axis-label">${score}</text>`;
    }).join("");

    const bars = buckets.map((bucket, index) => {
        const scored = bucket.records.filter(record => Number.isFinite(record.score));
        if (!scored.length) return "";
        const average = scored.reduce((sum, record) => sum + record.score, 0) / scored.length;
        const kind = scored.length === 1
            ? (scored[0].kind === "speech" ? "speech" : "interview")
            : (scored.filter(record => record.kind === "speech").length >= scored.length / 2 ? "speech" : "interview");
        const height = Math.max(y(0) - y(average), 2);
        const top = y(0) - height;
        const label = escapeHtml(bucketLabel(bucket.date, range.bucket));
        const scoreNote = scored.length === 1
            ? formatScore(scored[0].score)
            : `Average of ${scored.length}: ${scoreFormat.format(average)} / 100`;
        const title = scored.length === 1
            ? `${scored[0].label} · ${scored[0].type} · ${formatRecordDate(scored[0])} · ${formatScore(scored[0].score)}`
            : `${scored.length} practices · ${label} · ${scoreNote}`;
        return `<rect x="${x(index) - barWidth / 2}" y="${top}" width="${barWidth}" height="${height}" rx="3"` +
            ` class="history-chart__bar history-chart__bar--${kind}"><title>${escapeHtml(title)}</title></rect>` +
            `<text x="${x(index)}" y="${top - 7}" text-anchor="middle" class="history-chart__axis-label">${scoreFormat.format(average)}</text>`;
    }).join("");

    const labelStep = Math.ceil(buckets.length / Math.max(2, Math.floor(plotWidth / 110)));
    const dateLabels = buckets.map((bucket, index) => index % labelStep === 0
        ? `<text x="${x(index)}" y="${height - 10}" text-anchor="middle" class="history-chart__axis-label">${escapeHtml(bucketLabel(bucket.date, range.bucket))}</text>`
        : "").join("");
    chart.innerHTML = `<title>Practice scores over time</title>` +
        `<desc>Bar chart of practice scores over the last ${range.label.toLowerCase()}.</desc>` +
        `${grid}${bars}${dateLabels}`;
}

function renderTable() {
    const body = document.getElementById("practiceRows");
    const status = document.getElementById("historyTableStatus");
    if (!records.length) {
        status.textContent = "Add your first practice to start tracking your progress.";
        body.innerHTML = '<tr><td colspan="5">No practices yet.</td></tr>';
        return;
    }
    status.textContent = `${records.length} practice record${records.length === 1 ? "" : "s"}.`;
    body.innerHTML = records.map(record => `<tr>
        <td><strong>${escapeHtml(record.label)}</strong><span class="history-cell-subtitle">${escapeHtml(record.type)}</span></td>
        <td>${escapeHtml(formatRecordDate(record))}</td>
        <td><span class="history-score">${escapeHtml(formatScore(record.score))}</span></td>
        <td class="history-details">${recordDetails(record)}</td>
        <td class="history-row-actions">
          <button type="button" class="secondary history-edit-button" data-action="edit" data-id="${record.id}">Edit</button>
          <button type="button" class="secondary history-delete-button" data-action="delete" data-id="${record.id}">Delete</button>
        </td>
      </tr>`).join("");
}

async function loadHistory() {
    try {
        const result = await api("/practices");
        if (!result.success) throw new Error(result.message);
        records = result.data;
        renderSummary();
        renderChart();
        renderTable();
    } catch (error) {
        document.getElementById("historyTableStatus").textContent = "Could not load history.";
        document.getElementById("historyChartStatus").textContent = "Could not load score history.";
        document.getElementById("practiceRows").innerHTML = '<tr><td colspan="5">Could not load history.</td></tr>';
    }
}

function fillTypeSelect(kind, selected) {
    const select = document.getElementById("practiceType");
    const options = kind === "speech" ? SPEECH_TYPES : INTERVIEW_TYPES;
    select.innerHTML = options.map(option =>
        `<option value="${escapeHtml(option)}"${option === selected ? " selected" : ""}>${escapeHtml(option)}</option>`).join("");
}

function fillInterviewScores(scores) {
    const labels = document.getElementById("practiceAiReviewed").checked ? AI_SCORE_LABELS : RULE_SCORE_LABELS;
    document.getElementById("interviewScoreFields").innerHTML = labels.map((label, index) => `<label for="practiceScore${index}">${label}</label>
      <input id="practiceScore${index}" name="assessmentScore${index}" type="number" min="0" max="100" step="0.1"
        value="${Number.isFinite(scores?.[index]) ? scores[index] : ""}" required>`).join("");
}

function openDialog(record) {
    const dialog = document.getElementById("practiceDialog");
    const form = document.getElementById("practiceForm");
    const status = document.getElementById("practiceStatus");
    const editing = Boolean(record);
    document.getElementById("practiceDialogEyebrow").textContent = editing ? "EDIT PRACTICE" : "NEW PRACTICE";
    document.getElementById("practiceDialogTitle").textContent = editing ? "Edit practice" : "Add practice";
    document.getElementById("practiceSubmit").textContent = editing ? "Save changes" : "Add practice";
    document.getElementById("practiceKind").value = record?.kind ?? "speech";
    document.getElementById("practiceKind").disabled = editing;
    fillTypeSelect(record?.kind ?? "speech", record?.type);
    document.getElementById("practiceDate").value = record ? (record.date ?? "").replace(" ", "T").slice(0, 16) : "";
    document.getElementById("practiceScore").value = Number.isFinite(record?.score) ? record.score : "";
    document.getElementById("practiceConfidence").value = Number.isFinite(record?.confidencePercent) ? record.confidencePercent : "";
    document.getElementById("practicePace").value = Number.isFinite(record?.paceWpm) ? record.paceWpm : "";
    document.getElementById("practiceDuration").value = Number.isFinite(record?.durationSeconds) ? record.durationSeconds : "";
    document.getElementById("practiceAiReviewed").checked = Boolean(record?.aiReviewed);
    fillInterviewScores(record?.assessmentScores);
    const speech = (record?.kind ?? "speech") === "speech";
    document.getElementById("speechFields").hidden = !speech;
    document.getElementById("interviewFields").hidden = speech;
    status.textContent = "";
    dialog.dataset.editId = editing ? String(record.id) : "";
    if (!dialog.open) dialog.showModal();
    form.querySelector("input:not([hidden])")?.focus();
}

function readForm() {
    const kind = document.getElementById("practiceKind").value;
    const optional = id => {
        const value = document.getElementById(id).value;
        return value === "" ? null : Number(value);
    };
    const data = {
        kind,
        type: document.getElementById("practiceType").value,
        date: document.getElementById("practiceDate").value,
        score: Number(document.getElementById("practiceScore").value),
        confidencePercent: optional("practiceConfidence"),
        paceWpm: optional("practicePace"),
        durationSeconds: optional("practiceDuration"),
        aiReviewed: document.getElementById("practiceAiReviewed").checked,
        assessmentScores: Array.from({length: 5}, (_, index) => Number(document.querySelector(`#interviewScoreFields input[name="assessmentScore${index}"]`)?.value ?? ""))
    };
    return data;
}

async function submitPractice(event) {
    event.preventDefault();
    const dialog = document.getElementById("practiceDialog");
    const status = document.getElementById("practiceStatus");
    const submitButton = document.getElementById("practiceSubmit");
    const data = readForm();
    const editing = dialog.dataset.editId !== "";
    submitButton.disabled = true;
    status.textContent = "Saving…";
    try {
        const options = {method: editing ? "PUT" : "POST", body: JSON.stringify(data)};
        const result = await api(editing ? `/practices/${encodeURIComponent(dialog.dataset.editId)}` : "/practices", options);
        if (!result.success) throw new Error(result.message);
        dialog.close();
        await loadHistory();
    } catch (error) {
        status.textContent = error.message || "Could not save the practice. Try again.";
    } finally {
        submitButton.disabled = false;
    }
}

async function deletePractice(id) {
    if (!window.confirm("Delete this practice from My History? This cannot be undone.")) return;
    try {
        const result = await api("/practices/" + encodeURIComponent(id), {method: "DELETE"});
        if (!result.success) throw new Error(result.message);
        await loadHistory();
    } catch (error) {
        document.getElementById("historyTableStatus").textContent = error.message || "Could not delete the practice. Try again.";
    }
}

function init() {
    const rangePicker = document.querySelectorAll(".history-range-picker button[data-range]");
    rangePicker.forEach(button => button.addEventListener("click", () => {
        chartRange = button.dataset.range;
        rangePicker.forEach(other => {
            const active = other === button;
            other.classList.toggle("active", active);
            other.setAttribute("aria-pressed", String(active));
        });
        renderChart();
    }));
    const kindSelect = document.getElementById("practiceKind");
    kindSelect.addEventListener("change", () => {
        const kind = kindSelect.value;
        fillTypeSelect(kind);
        fillInterviewScores(null);
        document.getElementById("speechFields").hidden = kind !== "speech";
        document.getElementById("interviewFields").hidden = kind === "speech";
    });
    document.getElementById("practiceAiReviewed").addEventListener("change", () => {
        const existing = Array.from(document.querySelectorAll('#interviewScoreFields input'))
            .map(input => input.value === "" ? undefined : Number(input.value));
        fillInterviewScores(existing);
    });
    document.getElementById("addPracticeButton").addEventListener("click", () => openDialog(null));
    document.getElementById("practiceForm").addEventListener("submit", submitPractice);
    document.querySelectorAll("[data-close-dialog]").forEach(button =>
        button.addEventListener("click", () => document.getElementById("practiceDialog").close()));
    document.getElementById("practiceRows").addEventListener("click", event => {
        const button = event.target.closest("button[data-action]");
        if (!button || button.disabled) return;
        if (button.dataset.action === "edit") {
            openDialog(records.find(record => String(record.id) === button.dataset.id));
        } else {
            deletePractice(button.dataset.id);
        }
    });
    loadHistory();
}

document.addEventListener("DOMContentLoaded", init);
