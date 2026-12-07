const INTERVIEW_BATTLE_METRICS = ["Content", "Structure", "Clarity", "Confidence", "Engagement"];
const battleScore = new Intl.NumberFormat(undefined, {maximumFractionDigits: 1});

function renderInterviewArena(container, {live = false} = {}) {
    container.innerHTML = `
        <section class="review-card review-answers interview-arena" aria-labelledby="practiceQuestion">
          <header class="review-meta">
            <span id="practiceMeta"></span>
            <div class="interview-rounds">
              <span id="practicePosition"></span>
              <nav id="practiceRounds" aria-label="Rounds"></nav>
            </div>
          </header>
          <h2 id="practiceQuestion" tabindex="-1" aria-live="polite"></h2>
          <div class="interview-call" aria-label="You versus AI Interviewer">
            <div class="interview-fighters">
              <div class="interview-fighter interview-fighter--player">
                <div class="battle-frame interview-call__video">
                  ${live ? '<video id="practiceVideo" playsinline aria-label="Your response video" hidden></video>' : ""}
                  <p id="practiceVideoPlaceholder" class="interview-fighter__placeholder">${live ? "Camera off" : "No video saved"}</p>
                </div>
                <div class="interview-fighter__name">
                  <strong>You</strong>
                  <small id="practiceCameraStatus">${live ? "Camera off" : "No recording"}</small>
                </div>
                ${live ? `<div class="interview-call__status">
                  <span id="practiceRecordingTime" class="battle-recording-time" hidden>
                    <span>Recording</span><span id="practiceRecordingElapsed" aria-hidden="true">00:00</span>
                  </span>
                </div>` : ""}
              </div>
              <div id="practiceInterviewer" class="interview-fighter interview-fighter--coach" data-voice-state="${live ? "ready" : "complete"}">
                <div class="interview-cat-stage">
                  <canvas class="interview-cat-model" aria-label="Animated 3D interviewer" hidden></canvas>
                  <p class="interview-cat-fallback">Loading interviewer…</p>
                </div>
                ${live ? '<span id="practiceInterviewerGesture" class="interviewer-gesture" aria-hidden="true" hidden>👍</span>' : ""}
                <div class="interview-fighter__name">
                  <strong>AI Interviewer</strong>
                  <small id="practiceInterviewerState">${live ? "Ready" : "Interview complete"}</small>
                </div>
              </div>
              <span class="interview-arena__vs" aria-hidden="true">VS</span>
            </div>
            ${live ? `<div id="practiceCallControls" class="battle-media-controls interview-call__controls" role="group" aria-label="Call controls">
              <button id="practiceMic" type="button" aria-pressed="false" aria-label="Turn on microphone and transcribe" title="Turn on microphone and transcribe" disabled></button>
              <button id="practiceSession" type="button" data-active="false" aria-label="Start interview" title="Start interview"></button>
              <button id="practiceCamera" type="button" aria-pressed="false" aria-label="Turn on camera" title="Turn on camera"></button>
            </div>` : ""}
          </div>
          <p class="interview-model-credit">Model: <a href="https://sketchfab.com/3d-models/happy-m-46e5d4315b774bdca03273d1c66442bf">Happy M</a> by <a href="https://sketchfab.com/hfyfjd">hfyfjd</a>, <a href="https://creativecommons.org/licenses/by/4.0/">CC BY 4.0</a>. Poses adapted for this interview.</p>
          ${live ? '<p id="practiceInterviewerReply" class="interview-voice-reply" aria-live="polite" hidden></p>' : ""}
          <section class="battle-transcript interview-call__transcript" aria-labelledby="practiceTranscriptTitle">
            <div id="practiceWaveform" class="interview-waveform" aria-hidden="true">${"<span></span>".repeat(15)}</div>
            <div>
              <div class="battle-transcript__header">
                <h3 id="practiceTranscriptTitle">Response transcript</h3>
                ${live ? '<p id="practiceMediaStatus" role="status"></p>' : ""}
              </div>
              <p id="practiceAnswer" class="battle-transcript__text" aria-live="polite"></p>
            </div>
          </section>
          ${live ? '<p id="practiceReviewStatus" class="battle-status" role="status"></p>' : ""}
          <nav class="review-navigation" aria-label="Question navigation">
            <button id="practiceBack" type="button" aria-label="${live ? "Back to setup" : "Previous round"}">← Back</button>
            <button id="practiceNext" type="button" hidden>Next →</button>
            ${live ? '<button id="practiceAnalyse" type="button" hidden disabled>Analyse interview</button>' : ""}
          </nav>
        </section>`;
}

function createInterviewRoundButtons(container, count, selectRound) {
    const buttons = Array.from({length: count}, (_, index) => {
        const button = document.createElement("button");
        button.type = "button";
        button.addEventListener("click", () => selectRound(index));
        return button;
    });
    container.replaceChildren(...buttons);
    return buttons;
}

function renderInterviewRounds(position, buttons, answers, currentRound) {
    position.textContent = `Round ${currentRound + 1} of ${buttons.length}`;
    buttons.forEach((button, index) => {
        const completed = Boolean(answers[index]?.trim());
        button.textContent = completed ? "✓" : String(index + 1);
        button.dataset.completed = String(completed);
        button.setAttribute("aria-label", `Round ${index + 1}${completed ? ", response recorded" : ""}`);
        if (index === currentRound) button.setAttribute("aria-current", "step");
        else button.removeAttribute("aria-current");
    });
}

function interviewTrend(questionCount, scores, reviewed = false) {
    const hasScores = Array.isArray(scores) && scores.length === questionCount
        && scores.every(score => Number.isFinite(score) && score >= 0 && score <= 100);
    const x = index => 34 + index * 284 / Math.max(1, questionCount - 1);
    const y = score => 132 - score * 1.14;
    const grid = [0, 25, 50, 75, 100].map(score => `
        <line x1="34" y1="${y(score)}" x2="318" y2="${y(score)}"></line>
        <text x="28" y="${y(score) + 3}" text-anchor="end">${score}</text>`).join("");
    const questions = Array.from({length: questionCount}, (_, index) => `
        <line x1="${x(index)}" y1="18" x2="${x(index)}" y2="132"></line>
        <text x="${x(index)}" y="148" text-anchor="middle">Q${index + 1}</text>`).join("");
    const description = hasScores ? scores.map((score, index) =>
        `Question ${index + 1}: ${battleScore.format(score)} out of 100`).join("; ")
        : reviewed ? "Question scores were not saved for this interview." : "Question scores pending AI review.";
    return `<section class="interview-metric interview-trend">
        <h3>Performance Trend</h3>
        <div class="interview-trend__legend"><span>You</span></div>
        <svg viewBox="0 0 335 154" role="img" aria-label="${escapeHtml(description)}">
            <g class="interview-trend__grid">${grid}${questions}</g>
            ${hasScores ? `<polyline points="${scores.map((score, index) => `${x(index)},${y(score)}`).join(" ")}"></polyline>
                ${scores.map((score, index) => `<circle cx="${x(index)}" cy="${y(score)}" r="3">
                    <title>Q${index + 1}: ${battleScore.format(score)} / 100</title></circle>`).join("")}` : ""}
        </svg>
        ${reviewed && !hasScores ? '<p class="review-limitation">Question scores were not saved for this interview.</p>' : ""}
    </section>`;
}

function battleAnalytics(metrics, scores) {
    const colors = ["#357ded", "#6099ee", "#817ee9", "#956de2", "#aa8aeb"];
    const sector = 100 / metrics.length;
    const stops = [];
    const rows = metrics.map((name, index) => {
        const score = scores?.[index];
        const hasScore = Number.isFinite(score);
        const value = hasScore ? battleScore.format(score) + "%" : "—";
        const percent = hasScore ? Math.min(100, Math.max(0, score)) : 0;
        const start = index * sector;
        const end = start + sector - 0.65;
        const filled = start + (end - start) * percent / 100;
        const color = colors[index];
        const track = color + "50";
        stops.push(`${color} ${start}% ${filled}%`, `${track} ${filled}% ${end}%`, `transparent ${end}% ${start + sector}%`);
        return `<li><span class="interview-score-key" style="--skill-color: ${color}">${name}</span><strong>${value}</strong></li>`;
    }).join("");
    return `<section class="interview-metric interview-breakdown" aria-labelledby="${scores ? "reviewBreakdown" : "pendingBreakdown"}">
        <h3 id="${scores ? "reviewBreakdown" : "pendingBreakdown"}" class="battle-breakdown-title">Score Breakdown</h3>
        <div class="interview-breakdown__body">
            <div class="interview-score-ring" style="--score-ring: conic-gradient(${stops.join(", ")})" aria-hidden="true"></div>
            <ul class="interview-skill-scores">${rows}</ul>
        </div>
    </section>`;
}

function formatInterviewDuration(seconds) {
    if (!Number.isSafeInteger(seconds) || seconds < 0) return "—";
    const minutes = Math.floor(seconds / 60);
    return `${minutes}:${String(seconds % 60).padStart(2, "0")}`;
}

function interviewScoreMetrics(score, durationSeconds) {
    const hasScore = Number.isFinite(score);
    const ringFill = hasScore ? Math.max(0, Math.min(100, score)) : 0;
    return `
        <div class="interview-score-metric">
            <div class="interview-overall-ring" style="--overall-score: ${ringFill}%">
                <div class="interview-score-readout">
                    <strong class="interview-score-value">${hasScore ? battleScore.format(score) : "—"}</strong>
                </div>
            </div>
            <span class="interview-score-label">Overall score</span>
        </div>
        <div class="interview-score-metric">
            <div class="interview-overall-ring interview-duration-ring">
                <div class="interview-score-readout">
                    <strong class="interview-duration-value">${formatInterviewDuration(durationSeconds)}</strong>
                </div>
            </div>
            <span class="interview-score-label">Duration</span>
        </div>`;
}

function renderInterviewPerformance(container, result) {
    const comparison = result.comparison;
    const usesSkillRubric = comparison?.rubric === "interview-skills" || Array.isArray(comparison?.benchmarkScores);
    const metrics = usesSkillRubric ? INTERVIEW_BATTLE_METRICS : result.aiReviewed
        ? ["Relevance", "Structure", "Specificity", "Completeness", "Language clarity"]
        : ["Relevance", "Communication", "Confidence proxy", "Content quality", "Language & grammar"];
    container.innerHTML = `
        <h2>Your Performance</h2>
        <div class="interview-score-summary">
            <div class="interview-score-metrics">
                ${interviewScoreMetrics(result.totalScore, comparison?.durationSeconds)}
            </div>
        </div>
        ${interviewTrend(comparison?.questions?.length || 5, comparison?.questionScores, true)}
        ${battleAnalytics(metrics, result.scores)}
        <section class="interview-metric interview-score-feedback">
            <h3>${result.aiReviewed ? "AI Feedback" : "Practice Feedback"}</h3>
            <dl>
                <dt>Try next</dt><dd>${escapeHtml(result.suggestions)}</dd>
                <dt>Areas to improve</dt><dd>${escapeHtml(result.weaknesses)}</dd>
                ${result.evidence ? `<dt>From your answer</dt><dd>${escapeHtml(result.evidence)}</dd>` : ""}
            </dl>
            <p class="review-limitation">${usesSkillRubric ? "Scores reflect all five responses. Confidence measures wording and engagement measures the examples you give."
                : result.aiReviewed ? "Scores reflect the written content across your answers." : "This result uses the original rule-based text assessment."}</p>
        </section>`;
}

function showInterviewBattle(container, result) {
    const comparison = result.comparison;
    const questions = comparison?.questions;
    const hasQuestions = Array.isArray(questions) && questions.length > 0;
    container.innerHTML = `
        <div class="battle-left"></div>
        <aside class="review-card interview-analytics" aria-label="Your Performance"></aside>`;
    renderInterviewPerformance(container.querySelector(".interview-analytics"), result);

    const left = container.querySelector(".battle-left");
    const meta = [result.category, comparison?.difficulty].filter(Boolean).join(" · ");
    if (!hasQuestions) {
        left.innerHTML = `<section class="review-card review-answers interview-arena">
            <header class="review-meta"><span>${escapeHtml(meta)}</span></header>
            <h2>Interview feedback</h2>
            <p class="muted">${escapeHtml(result.date)}</p>
        </section>`;
        return;
    }

    renderInterviewArena(left);
    if (typeof mountInterviewerMotion === "function") {
        mountInterviewerMotion(left.querySelector("#practiceInterviewer"));
    }

    left.querySelector("#practiceMeta").textContent = meta;
    const question = left.querySelector("#practiceQuestion");
    const position = left.querySelector("#practicePosition");
    const response = left.querySelector("#practiceAnswer");
    const previous = left.querySelector("#practiceBack");
    const next = left.querySelector("#practiceNext");
    const answers = Array.isArray(comparison.answers) ? comparison.answers : [];
    let index = 0;
    const roundButtons = createInterviewRoundButtons(left.querySelector("#practiceRounds"), questions.length, selectRound);

    function renderQuestion() {
        question.textContent = questions[index];
        response.textContent = answers[index] || "Response unavailable.";
        renderInterviewRounds(position, roundButtons, answers, index);
        previous.disabled = index === 0;
        next.hidden = index === questions.length - 1;
    }

    function selectRound(round) {
        if (round === index || round < 0 || round >= questions.length) return;
        index = round;
        renderQuestion();
        question.focus({preventScroll: true});
    }

    previous.addEventListener("click", () => selectRound(index - 1));
    next.addEventListener("click", () => selectRound(index + 1));
    renderQuestion();
}
