/* My History page: loads practice records, renders summary cards, an SVG score
   bar chart, and the practice records table with edit/delete actions. */
const API = "/api";
const INTERVIEW_BATTLE_METRICS = ["Content", "Structure", "Clarity", "Confidence", "Engagement"];
const AI_SCORE_LABELS = ["Relevance", "Structure", "Specificity", "Completeness", "Language clarity"];
const RULE_SCORE_LABELS = ["Relevance", "Communication", "Confidence proxy", "Content quality", "Language & grammar"];
const scoreFormat = new Intl.NumberFormat(undefined, {maximumFractionDigits: 1});
const dayFormat = new Intl.DateTimeFormat("en-GB", {dateStyle: "medium", timeZone: "UTC"});
const shortDayFormat = new Intl.DateTimeFormat("en-GB", {day: "numeric", month: "short", timeZone: "UTC"});
const monthFormat = new Intl.DateTimeFormat("en-GB", {month: "short", year: "numeric", timeZone: "UTC"});
const timeFormat = new Intl.DateTimeFormat("en-US", {hour: "numeric", minute: "2-digit", hour12: true, timeZone: "UTC"});

let records = [];
let chartRange = "week";
const periodOffsets = {day: 0, week: 0, month: 0, year: 0};
const CHART_RANGES = [
    {value: "day", bucket: "hour"},
    {value: "week", bucket: "day"},
    {value: "month", bucket: "day"},
    {value: "year", bucket: "month"}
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

function recordDetails(record) {
    if (record.kind === "speech") {
        return speechPracticeMetrics(record).map(([label, value]) =>
            `<span class="history-detail-score">${label} <b>${escapeHtml(value)}</b></span>`
        ).join("") || "No additional metrics";
    }
    const labels = record.battleRubric ? INTERVIEW_BATTLE_METRICS
        : record.aiReviewed ? AI_SCORE_LABELS : RULE_SCORE_LABELS;
    const scores = Array.isArray(record.assessmentScores) ? record.assessmentScores : [];
    const details = scores.flatMap((score, index) => Number.isFinite(score)
        ? [[labels[index] ?? `Score ${index + 1}`, formatScore(score)]] : []);
    if (record.difficulty) {
        const difficulty = record.difficulty.charAt(0).toUpperCase() + record.difficulty.slice(1);
        details.unshift(["Difficulty", difficulty]);
    }
    return details.map(([label, value]) =>
        `<span class="history-detail-score">${escapeHtml(label)} <b>${escapeHtml(value)}</b></span>`
    ).join("") || "Assessment breakdown unavailable";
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
    document.getElementById("historyChartLabel").hidden = true;
    const status = document.getElementById("historyChartStatus");
    const range = CHART_RANGES.find(option => option.value === chartRange) ?? CHART_RANGES[1];
    // Stored dates are local wall times. Use the same basis for the range cutoff.
    const localNow = new Date();
    const now = localNow.getTime() - localNow.getTimezoneOffset() * 60_000;
    const offset = periodOffsets[range.value];
    const firstDay = new Date(now);
    firstDay.setUTCHours(0, 0, 0, 0);
    const lastDay = new Date(firstDay);
    let dateLabel;
    switch (range.value) {
        case "week":
            firstDay.setUTCDate(firstDay.getUTCDate() - 6 + offset * 7);
            lastDay.setTime(firstDay.getTime());
            lastDay.setUTCDate(firstDay.getUTCDate() + 6);
            dateLabel = dayFormat.formatRange(firstDay, lastDay);
            break;
        case "month":
            firstDay.setUTCMonth(firstDay.getUTCMonth() + offset, 1);
            lastDay.setTime(firstDay.getTime());
            lastDay.setUTCMonth(firstDay.getUTCMonth() + 1, 0);
            dateLabel = monthFormat.format(firstDay);
            break;
        case "year":
            firstDay.setUTCFullYear(firstDay.getUTCFullYear() + offset, 0, 1);
            lastDay.setUTCFullYear(firstDay.getUTCFullYear(), 11, 31);
            dateLabel = String(firstDay.getUTCFullYear());
            break;
        default:
            firstDay.setUTCDate(firstDay.getUTCDate() + offset);
            lastDay.setTime(firstDay.getTime());
            dateLabel = dayFormat.format(firstDay);
    }
    const start = firstDay.getTime();
    lastDay.setUTCDate(lastDay.getUTCDate() + 1);
    const end = lastDay.getTime();
    document.getElementById("historyPeriodNav").hidden = false;
    document.getElementById("historyPeriodLabel").textContent = dateLabel;
    document.getElementById("historyNextPeriod").disabled = offset === 0;
    const filtered = records.filter(record => {
        const time = new Date(practiceDate(record)).getTime();
        return time >= start && time < end && time <= now;
    });
    document.getElementById("historyChartWrap").hidden = false;
    status.textContent = "";
    status.hidden = true;

    const recordsByBucket = new Map();
    for (const record of filtered) {
        const key = bucketKey(new Date(practiceDate(record)), range.bucket);
        if (!recordsByBucket.has(key)) recordsByBucket.set(key, []);
        recordsByBucket.get(key).push(record);
    }

    const first = new Date(start);
    first.setUTCMinutes(0, 0, 0);
    if (range.bucket !== "hour") first.setUTCHours(0);
    if (range.bucket === "month") first.setUTCDate(1);

    const buckets = [];
    for (const date = first; date.getTime() < end;) {
        buckets.push({date: new Date(date), records: recordsByBucket.get(bucketKey(date, range.bucket)) ?? []});
        if (range.bucket === "hour") date.setUTCHours(date.getUTCHours() + 1);
        else if (range.bucket === "day") date.setUTCDate(date.getUTCDate() + 1);
        else date.setUTCMonth(date.getUTCMonth() + 1);
    }

    const width = 900;
    const height = 280;
    const margin = {top: 34, right: 54, bottom: 42, left: 54};
    const plotWidth = width - margin.left - margin.right;
    const plotHeight = height - margin.top - margin.bottom;
    const band = plotWidth / buckets.length;
    const barWidth = Math.min(44, band * 0.56);
    const x = index => margin.left + index * band + band / 2;
    const maximumCount = Math.max(1, ...buckets.map(bucket => bucket.records.length));
    const countStep = Math.max(1, Math.ceil(maximumCount / 4));
    const countY = count => margin.top + (1 - count / (countStep * 4)) * plotHeight;
    const markY = mark => margin.top + (1 - mark / 100) * plotHeight;

    const series = [
        {kind: "speech", label: "Speech"},
        {kind: "interview", label: "Interview"}
    ];
    const grid = [0, 25, 50, 75, 100].map((mark, index) => {
        const position = markY(mark);
        const right = width - margin.right;
        return `<line x1="${margin.left}" y1="${position}" x2="${right}" y2="${position}" class="history-chart__grid"></line>` +
            `<text x="${margin.left - 10}" y="${position + 4}" text-anchor="end" class="history-chart__axis-label">${countStep * index}</text>` +
            `<text x="${right + 10}" y="${position + 4}" class="history-chart__axis-label">${mark}</text>`;
    }).join("");

    const countBars = buckets.map((bucket, index) => {
        let total = 0;
        return series.map(({kind, label}) => {
            const count = bucket.records.filter(record => record.kind === kind).length;
            if (!count) return "";

            const bottom = countY(total);
            total += count;
            const top = countY(total);
            const caption = `${label} practice${count === 1 ? "" : "s"}`;
            const detail = `${bucketLabel(bucket.date, range.bucket)} · ${count} ${caption}`;
            return `<rect x="${x(index) - barWidth / 2}" y="${top}" width="${barWidth}" height="${bottom - top}"` +
                ` class="history-chart__count history-chart__count--${kind}" tabindex="0" data-chart-value="${count}" data-chart-caption="${caption}" role="img" aria-label="${escapeHtml(detail)}"></rect>`;
        }).join("");
    }).join("");

    const averageMarks = series.map(({kind, label}) => {
        const points = buckets.map((bucket, index) => {
            const scored = bucket.records.filter(record => record.kind === kind && Number.isFinite(record.score));
            if (!scored.length) return null;

            const average = scored.reduce((sum, record) => sum + record.score, 0) / scored.length;
            return {x: x(index), y: markY(average), average, date: bucket.date};
        });
        return points.map((point, index) => {
            if (!point) return "";
            const previous = points[index - 1];
            const trace = previous
                ? `<line x1="${previous.x}" y1="${previous.y}" x2="${point.x}" y2="${point.y}" class="history-chart__trace history-chart__mark--${kind}"></line>`
                : "";
            const detail = `${bucketLabel(point.date, range.bucket)} · ${label} average ${formatScore(point.average)}`;
            const marker = kind === "speech"
                ? `<circle cx="${point.x}" cy="${point.y}" r="4"`
                : `<rect x="${point.x - 4}" y="${point.y - 4}" width="8" height="8"`;
            return trace + marker +
                ` class="history-chart__marker history-chart__mark--${kind}" tabindex="0" data-chart-value="${escapeHtml(scoreFormat.format(point.average))}" data-chart-caption="${label} average" role="img" aria-label="${escapeHtml(detail)}"/>`;
        }).join("");
    }).join("");

    const labelStep = Math.ceil(buckets.length / 8);
    const dateLabels = buckets.map((bucket, index) => {
        if (index % labelStep !== 0) return "";
        const label = range.bucket === "hour"
            ? timeFormat.format(bucket.date)
            : range.bucket === "month"
                ? monthFormat.format(bucket.date)
                : shortDayFormat.format(bucket.date);
        return `<text x="${x(index)}" y="${height - 10}" text-anchor="middle" class="history-chart__axis-label">${escapeHtml(label)}</text>`;
    }).join("");
    chart.innerHTML = `<desc id="historyChartDescription">Stacked practice counts and average scores for ${dateLabel}.</desc>` +
        `<text x="${margin.left}" y="16" class="history-chart__axis-label">Practice count</text>` +
        `<text x="${width - margin.right}" y="16" text-anchor="end" class="history-chart__axis-label">Average score</text>` +
        `${grid}${countBars}${averageMarks}${dateLabels}`;
}

function renderTable() {
    const body = document.getElementById("practiceRows");
    const status = document.getElementById("historyTableStatus");
    if (!records.length) {
        status.textContent = "Your Speech Studio and Interview Game attempts will appear here.";
        body.innerHTML = '<tr><td colspan="5">No practices yet.</td></tr>';
        return;
    }
    status.textContent = `${records.length} practice record${records.length === 1 ? "" : "s"}.`;
    body.innerHTML = records.map((record, index) => `<tr>
        <td><strong>${escapeHtml(record.label)}</strong><span class="history-cell-subtitle">${escapeHtml(record.type)}</span></td>
        <td><div class="history-date-cell">
          <span>${escapeHtml(formatRecordDate(record))}</span>
          <button type="button" class="secondary history-date-edit" data-action="edit" data-index="${index}"
            aria-label="Edit date and time for ${escapeHtml(formatRecordDate(record))}"><span aria-hidden="true">&#9998;&#65038;</span></button>
        </div></td>
        <td><span class="history-score">${escapeHtml(formatScore(record.score))}</span></td>
        <td class="history-details">${recordDetails(record)}</td>
        <td class="history-row-actions">
          ${renderPracticeActions(record, record.label)}
        </td>
      </tr>`).join("");
}

async function loadHistory() {
    try {
        const activity = await api("/activity");
        if (!activity.success) throw new Error(activity.message);
        records = activity.data.map(record => ({
            ...record,
            label: record.kind === "speech" ? "Speech Practice" : "AI Interview"
        }));
        renderSummary();
        renderChart();
        renderTable();
    } catch (error) {
        document.getElementById("historyTableStatus").textContent = "Could not load history.";
        const chartStatus = document.getElementById("historyChartStatus");
        chartStatus.textContent = "Could not load score history.";
        chartStatus.hidden = false;
        document.getElementById("practiceRows").innerHTML = '<tr><td colspan="5">Could not load history.</td></tr>';
    }
}

function openDialog(record) {
    const dialog = document.getElementById("practiceDialog");
    const status = document.getElementById("practiceStatus");
    document.getElementById("practiceEditSummary").textContent =
        record.type ? `${record.label} · ${record.type}` : record.label;
    const dateField = document.getElementById("practiceDate");
    const timeField = document.getElementById("practiceTime");
    const includeSeconds = record.kind === "speech";
    const [date, time = ""] = (record.date ?? "").replace(" ", "T").split("T");
    dateField.value = date;
    timeField.step = includeSeconds ? "1" : "60";
    timeField.value = time.slice(0, includeSeconds ? 8 : 5);
    document.getElementById("practiceScore").textContent = formatScore(record.score);
    status.textContent = "";
    const id = encodeURIComponent(record.id);
    dialog.dataset.editPath = `/activity/${encodeURIComponent(record.kind)}/${id}`;
    if (!dialog.open) dialog.showModal();
    dateField.focus();
}

async function submitPractice(event) {
    event.preventDefault();
    const dialog = document.getElementById("practiceDialog");
    const status = document.getElementById("practiceStatus");
    const submitButton = document.getElementById("practiceSubmit");
    const date = document.getElementById("practiceDate").value;
    const time = document.getElementById("practiceTime").value;
    submitButton.disabled = true;
    status.textContent = "Saving…";
    try {
        const options = {method: "PUT", body: JSON.stringify({date: `${date}T${time}`})};
        const result = await api(dialog.dataset.editPath, options);
        if (!result.success) throw new Error(result.message);
        dialog.close();
        await loadHistory();
    } catch (error) {
        status.textContent = error.message || "Could not save the practice. Try again.";
    } finally {
        submitButton.disabled = false;
    }
}

function initChartLabel() {
    const chart = document.getElementById("historyChart");
    const wrap = document.getElementById("historyChartWrap");
    const label = document.getElementById("historyChartLabel");
    const value = label.querySelector("strong");
    const caption = label.querySelector("span");

    function show(event) {
        const mark = event.target.closest("[data-chart-value]");
        if (!mark) return;

        value.textContent = mark.dataset.chartValue;
        caption.textContent = mark.dataset.chartCaption;
        label.hidden = false;

        const bounds = wrap.getBoundingClientRect();
        const anchor = mark.getBoundingClientRect();
        const center = anchor.left - bounds.left + wrap.scrollLeft + anchor.width / 2;
        const edge = wrap.scrollLeft;
        const left = Math.max(edge, Math.min(center - label.offsetWidth / 2,
            edge + wrap.clientWidth - label.offsetWidth));
        const above = anchor.top - bounds.top - label.offsetHeight - 8;
        const below = above < 0;

        label.style.left = `${left}px`;
        const belowAnchor = anchor.bottom - bounds.top + 8;
        const insidePlot = Math.min(anchor.top - bounds.top + 8, wrap.clientHeight - label.offsetHeight);
        const fitsBelow = belowAnchor + label.offsetHeight <= wrap.clientHeight;
        const top = below ? (fitsBelow ? belowAnchor : insidePlot) : above;
        label.style.top = `${Math.max(0, top)}px`;
        const pointer = Math.max(8, Math.min(center - left, label.offsetWidth - 8));
        label.style.setProperty("--label-pointer", `${pointer}px`);
        label.dataset.placement = below ? "below" : "above";
    }

    chart.addEventListener("pointerover", show);
    chart.addEventListener("pointerout", event => {
        if (event.target !== document.activeElement) label.hidden = true;
    });
    chart.addEventListener("focusin", show);
    chart.addEventListener("focusout", () => { label.hidden = true; });
    chart.addEventListener("click", show);
    chart.addEventListener("keydown", event => {
        if (event.key === "Escape") label.hidden = true;
    });
    document.addEventListener("pointerdown", event => {
        if (!wrap.contains(event.target)) label.hidden = true;
    });
}

function init() {
    initChartLabel();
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
    document.getElementById("historyPreviousPeriod").addEventListener("click", () => {
        periodOffsets[chartRange]--;
        renderChart();
    });
    document.getElementById("historyNextPeriod").addEventListener("click", () => {
        periodOffsets[chartRange] = Math.min(0, periodOffsets[chartRange] + 1);
        renderChart();
    });
    document.getElementById("practiceForm").addEventListener("submit", submitPractice);
    document.querySelectorAll("[data-close-dialog]").forEach(button =>
        button.addEventListener("click", () => document.getElementById("practiceDialog").close()));
    const rows = document.getElementById("practiceRows");
    initPracticeActions(rows, () => records, loadHistory, message => {
        document.getElementById("historyTableStatus").textContent = message;
    });
    rows.addEventListener("click", event => {
        const button = event.target.closest(".history-date-edit");
        if (!button) return;
        const record = records[Number(button.dataset.index)];
        if (record) openDialog(record);
    });
    loadHistory();
}

document.addEventListener("DOMContentLoaded", init);
