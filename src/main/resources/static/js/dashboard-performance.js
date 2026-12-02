const performanceChart = document.getElementById("performanceChart");
const performancePeriod = document.getElementById("performancePeriod");
const performanceStatus = document.getElementById("performanceStatus");
const performanceData = document.getElementById("performanceData");
const performanceWeekdays = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"];
const performanceSeries = [
    {field: "speechScore", color: "#284976", fill: "#28497626"},
    {field: "interviewScore", color: "#8d633e", fill: "#bda07e31"}
];
const performanceDate = new Intl.DateTimeFormat("en", {dateStyle: "medium", timeZone: "UTC"});
let dailyPerformance = [];
let performanceReport;

function showStatTrends(report) {
    const today = new Date(report.throughDate + "T00:00:00Z");
    if (!Number.isFinite(today.getTime()) || !Array.isArray(report.practiceCounts)) return;

    const countsByDate = new Map(report.practiceCounts.map(day => [day.date, day]));
    const scoresByDate = new Map(report.scoredDays.map(day => [day.date, day]));
    const dates = performanceWeekdays.map((_, index) => {
        const date = new Date(today);
        date.setUTCDate(today.getUTCDate() - 6 + index);
        return date.toISOString().slice(0, 10);
    });

    for (const {field, color, fill} of performanceSeries) {
        const practice = field.replace("Score", "");
        const counts = dates.map(date => countsByDate.get(date)?.[practice + "Count"] ?? 0);
        if (counts.filter(count => count > 0).length > 1) {
            drawStatTrend(practice + "CountTrend", counts, Math.max(...counts), color, fill);
        }
        const scores = dates.map(date => scoresByDate.get(date)?.[field]);
        drawStatTrend(practice + "AverageTrend", scores, 100, color, fill);
    }
}

function drawStatTrend(id, values, maximum, color, tint) {
    const canvas = document.getElementById(id);
    const {width, height} = canvas;
    const points = values.flatMap((value, index) => Number.isFinite(value)
        ? [[index * width / (values.length - 1), height - 7 - value * (height - 17) / maximum]]
        : []);
    if (points.length < 2) return;

    const context = canvas.getContext("2d");
    if (!context) return;
    const line = new Path2D();
    line.moveTo(...points[0]);
    for (const point of points.slice(1)) line.lineTo(...point);
    const area = new Path2D(line);
    area.lineTo(points.at(-1)[0], height);
    area.lineTo(points[0][0], height);
    area.closePath();
    const fill = context.createLinearGradient(0, 0, 0, height);
    fill.addColorStop(0, tint);
    fill.addColorStop(1, "#ffffff00");
    context.fillStyle = fill;
    context.fill(area);
    context.strokeStyle = color;
    context.lineWidth = 2.5;
    context.lineJoin = "round";
    context.stroke(line);
    canvas.hidden = false;
}

function showPerformancePeriod() {
    const start = new Date(performanceReport.weekStart + "T00:00:00Z");
    start.setUTCDate(start.getUTCDate() + Number(performancePeriod.value));
    const scoresByDate = new Map(performanceReport.scoredDays.map(day => [day.date, day]));
    const rows = performanceWeekdays.map((_, index) => {
        const date = new Date(start);
        date.setUTCDate(start.getUTCDate() + index);
        const scores = scoresByDate.get(date.toISOString().slice(0, 10));
        return {
            date: performanceDate.format(date),
            speechScore: scores?.speechScore ?? null,
            interviewScore: scores?.interviewScore ?? null
        };
    });
    dailyPerformance = rows;
    const hasScores = rows.some(day => Number.isFinite(day.speechScore) || Number.isFinite(day.interviewScore));
    const periodLabel = performancePeriod.selectedOptions[0].textContent.toLowerCase();
    performanceStatus.textContent = hasScores ? "" : "No scored practices for " + periodLabel + ".";
    performanceData.replaceChildren(...(hasScores ? rows.map(day => {
        const row = document.createElement("tr");
        for (const value of [day.date, day.speechScore ?? "No score", day.interviewScore ?? "No score"]) {
            row.insertCell().textContent = value;
        }
        return row;
    }) : []));
    drawPerformanceChart();
}

function drawPerformanceChart() {
    const context = performanceChart.getContext("2d");
    const {width, height} = performanceChart.getBoundingClientRect();
    if (!context || width <= 0 || height <= 0) return;
    const scale = window.devicePixelRatio || 1;
    performanceChart.width = Math.round(width * scale);
    performanceChart.height = Math.round(height * scale);
    context.scale(scale, scale);

    const left = 27;
    const top = 13;
    const right = width - 38;
    const bottom = height - 23;
    const xFor = index => left + index * (right - left) / (performanceWeekdays.length - 1);
    const yFor = score => bottom - score * (bottom - top) / 100;
    const font = getComputedStyle(performanceChart).fontFamily;
    context.font = "11px " + font;
    context.textBaseline = "middle";
    context.textAlign = "right";
    context.fillStyle = "#655e69";
    context.strokeStyle = "#e4e9f1";
    for (const score of [0, 25, 50, 75, 100]) {
        const y = yFor(score);
        context.fillText(score, left - 6, y);
        context.beginPath();
        context.moveTo(left, y);
        context.lineTo(right, y);
        context.stroke();
    }
    context.textAlign = "center";
    performanceWeekdays.forEach((label, index) => context.fillText(label, xFor(index), height - 7));

    const endpoints = [];
    for (const {field, color, fill} of performanceSeries) {
        const points = dailyPerformance.flatMap((day, index) => Number.isFinite(day[field])
            ? [{x: xFor(index), y: yFor(day[field]), score: day[field], index}] : []);
        if (!points.length) continue;
        context.strokeStyle = color;
        context.lineWidth = 1.8;
        context.lineCap = "round";
        for (let index = 1; index < points.length; index++) {
            const previous = points[index - 1];
            const point = points[index];
            const adjacent = point.index === previous.index + 1;
            if (adjacent) {
                const gradient = context.createLinearGradient(0, top, 0, bottom);
                gradient.addColorStop(0, fill);
                gradient.addColorStop(1, "#ffffff00");
                context.fillStyle = gradient;
                context.beginPath();
                context.moveTo(previous.x, bottom);
                context.lineTo(previous.x, previous.y);
                context.lineTo(point.x, point.y);
                context.lineTo(point.x, bottom);
                context.fill();
            }
            context.setLineDash(adjacent ? [] : [3, 4]);
            context.beginPath();
            context.moveTo(previous.x, previous.y);
            context.lineTo(point.x, point.y);
            context.stroke();
        }
        context.setLineDash([]);
        context.fillStyle = color;
        for (const point of points) {
            context.beginPath();
            context.arc(point.x, point.y, 2.8, 0, 2 * Math.PI);
            context.fill();
        }
        const latest = points.at(-1);
        endpoints.push({...latest, color, labelY: latest.y});
    }

    if (endpoints.length === 2 && Math.abs(endpoints[0].x - endpoints[1].x) < 32) {
        endpoints.sort((a, b) => a.y - b.y);
        const [upper, lower] = endpoints;
        if (lower.y - upper.y < 18) {
            upper.labelY = Math.min(upper.y, bottom - 18);
            lower.labelY = upper.labelY + 18;
        }
    }
    context.font = "600 10px " + font;
    for (const {x, labelY, score, color} of endpoints) {
        const label = String(score);
        const labelWidth = context.measureText(label).width + 10;
        context.fillStyle = color;
        context.beginPath();
        context.roundRect(x + 5, labelY - 8, labelWidth, 16, 4);
        context.fill();
        context.fillStyle = "#fff";
        context.fillText(label, x + 5 + labelWidth / 2, labelY);
    }
}

new ResizeObserver(drawPerformanceChart).observe(performanceChart);
performancePeriod.addEventListener("change", () => {
    if (performanceReport) showPerformancePeriod();
});
apiRequest("/dashboard/performance").then(result => {
    if (!result.success) throw new Error(result.message);
    performanceReport = result.data;
    showPerformancePeriod();
    showStatTrends(performanceReport);
}).catch(() => {
    performanceStatus.textContent = "Couldn’t load performance scores.";
});
