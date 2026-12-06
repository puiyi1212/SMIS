const API = "/api";
function clearLegacyLoginData() {
    try {
        localStorage.removeItem("studentId");
        localStorage.removeItem("studentName");
        localStorage.removeItem("lastResult");
    } catch (error) {
        if (error.name !== "SecurityError") throw error;
    }
}
async function apiRequest(path, options = {}) {
    const response = await fetch(API + path, {
        headers: {"Content-Type":"application/json"},
        cache: "no-store",
        ...options
    });
    if (response.status === 401) {
        window.location.replace("index.html");
        throw new Error("Please log in.");
    }
    if (!response.ok) {
        const error = new Error("Server error: " + response.status);
        error.status = response.status;
        throw error;
    }
    return await response.json();
}
async function login() {
    const studentId = document.getElementById("studentId").value.trim();
    const password = document.getElementById("password").value;
    const message = document.getElementById("message");
    try {
        const result = await apiRequest("/login", {method:"POST", body:JSON.stringify({studentId,password})});
        if (result.success) {
            window.location.href = "dashboard.html";
        } else message.textContent = result.message;
    } catch (error) { message.textContent = "Cannot connect to the server. Make sure Spring Boot is running."; }
}
async function registerStudent() {
    const data = {
        studentId:document.getElementById("studentId").value.trim(),
        name:document.getElementById("name").value.trim(),
        email:document.getElementById("email").value.trim(),
        password:document.getElementById("password").value
    };
    const message = document.getElementById("message");
    try {
        const result = await apiRequest("/register", {method:"POST",body:JSON.stringify(data)});
        message.textContent = result.message;
        if (result.success) {
            message.dataset.state = "success";
            setTimeout(() => window.location.href = "index.html", 1000);
        }
        return result.success;
    } catch (error) {
        message.textContent = "Cannot connect to the server.";
        return false;
    }
}
async function logout() {
    try {
        await apiRequest("/logout", {method: "POST", body: "{}"});
        window.location.replace("index.html");
    } catch (error) {
        alert("Could not log out. Please try again.");
    }
}
function profileInitial(name) {
    return Array.from(name.trim())[0]?.toUpperCase() ?? "";
}

async function fetchProfilePicture() {
    const response = await fetch(API + "/profile/picture", {cache: "no-store"});
    if (response.status === 404) return null;
    if (!response.ok) throw new Error("Could not load the profile picture.");
    return response.blob();
}

async function loadDashboardAvatar(name) {
    const initial = document.getElementById("dashboardAvatarInitial");
    const picture = document.getElementById("dashboardAvatarPicture");
    initial.textContent = profileInitial(name);

    let pictureUrl;
    try {
        const blob = await fetchProfilePicture();
        if (!blob) return;
        pictureUrl = URL.createObjectURL(blob);
        picture.src = pictureUrl;
        await picture.decode();
        picture.hidden = false;
        initial.hidden = true;
    } catch {
        picture.removeAttribute("src");
    } finally {
        if (pictureUrl) URL.revokeObjectURL(pictureUrl);
    }
}

async function loadDashboard() {
    if (!document.getElementById("welcomeName")) return;
    try {
        const result = await apiRequest("/dashboard");
        if (!result.success) return;
        document.getElementById("welcomeName").textContent = "Welcome back, " + result.data.name + "!";
        loadDashboardAvatar(result.data.name);
        document.getElementById("totalInterviews").textContent = result.data.totalInterviews;
        const interviewAverage = result.data.averageScore;
        document.getElementById("averageScore").textContent = Number.isFinite(interviewAverage)
            ? interviewAverage.toFixed(1) : "—";
        document.getElementById("speechPractices").textContent = result.data.speechPractices ?? "—";
        const speechAverage = result.data.speechAverage;
        document.getElementById("speechAverage").textContent = Number.isFinite(speechAverage)
            ? speechAverage.toFixed(1) : "—";
        document.getElementById("speechScoreScale").hidden = !Number.isFinite(speechAverage);
        document.getElementById("interviewScoreScale").hidden = !Number.isFinite(interviewAverage);
        for (const field of ["speechPracticeChange", "speechAverageChange", "interviewCountChange", "interviewAverageChange"]) {
            showStatChange(document.getElementById(field), result.data[field]);
        }
    } catch(error) { console.error(error); }
}
function showStatChange(element, change) {
    if (!element) return;
    const rounded = Math.round(change * 10) / 10;
    element.hidden = !Number.isFinite(change) || rounded === 0;
    if (element.hidden) return;
    const formatted = new Intl.NumberFormat(undefined, {maximumFractionDigits: 1, signDisplay: "always"})
        .format(rounded) + "%";
    element.textContent = (rounded > 0 ? "↑ " : "↓ ") + formatted;
    element.dataset.direction = rounded > 0 ? "up" : "down";
    element.title = "Last 7 days compared with the previous 7 days";
    element.setAttribute("aria-label", formatted + " compared with the previous 7 days");
}
async function loadCategories() {
    const grid = document.getElementById("categoryGrid");
    if (!grid) return;
    const status = document.getElementById("categoryStatus");
    try {
        const categories = await apiRequest("/categories");
        status.textContent = "";
        grid.innerHTML = categories.map(category => `
            <button type="button" class="category-card" role="radio" aria-checked="false">
                <strong>${escapeHtml(category.name)}</strong>
                <small>${escapeHtml(category.description)}</small>
            </button>`).join("");
    } catch (error) {
        status.textContent = "Could not load categories. Refresh to try again.";
    }
}

function initInterviewOptions() {
    const options = document.getElementById("interviewOptions");
    if (!options) return;

    options.addEventListener("click", event => {
        const selected = event.target.closest('[role="radio"]');
        if (!selected) return;

        const group = selected.closest('[role="radiogroup"]');
        group.querySelectorAll('[role="radio"]').forEach(card => {
            card.setAttribute("aria-checked", String(card === selected));
        });
    });
}

async function renderResults() {
    const container=document.getElementById("resultContent");
    if (!container) return;
    const sessionId = new URLSearchParams(window.location.search).get("sessionId");
    if (!sessionId) {
        container.textContent = "No result found. Complete an interview first.";
        return;
    }
    let r;
    try {
        const result = await apiRequest("/result?sessionId=" + encodeURIComponent(sessionId));
        if (!result.success) {
            container.textContent = result.message;
            return;
        }
        r = result.data;
    } catch (error) {
        container.textContent = "Could not load result.";
        return;
    }
    const names=r.aiReviewed ? ["Relevance · 25%","Structure · 20%","Specificity · 15%","Completeness · 25%","Language clarity · 15%"] : ["Relevance · 25%","Communication · 20%","Confidence proxy · 15%","Content quality · 25%","Language & grammar · 15%"];
    let scoreHtml="";
    for(let i=0;i<5;i++) scoreHtml+=`<div class="score-item"><strong>${Number(r.scores[i]).toFixed(1)}</strong><span>${names[i]}</span></div>`;
    container.innerHTML=`<p class="eyebrow">${escapeHtml(r.category)} · ${escapeHtml(r.date)}</p>
    <div class="score-number">${Number(r.totalScore).toFixed(1)}<small style="font-size:18px"> / 100</small></div>
    <h2>${escapeHtml(r.feedback)}</h2><p class="muted">Your transcript-based practice score</p>
    <div class="score-grid">${scoreHtml}</div>
    <div class="feedback-grid">
    <div class="feedback-card"><h3>Strengths</h3><p>${escapeHtml(r.strengths)}</p></div>
    <div class="feedback-card"><h3>Areas to improve</h3><p>${escapeHtml(r.weaknesses)}</p></div>
    <div class="feedback-card"><h3>Suggestions</h3><p>${escapeHtml(r.suggestions)}</p></div></div>
    ${r.aiReviewed && r.evidence ? `<h3>Evidence from your answer</h3><blockquote>${escapeHtml(r.evidence)}</blockquote>` : ""}
    <p class="muted" style="margin-top:22px"><b>Scoring limitation:</b> ${r.aiReviewed ? "This AI review assesses answer content and wording. Delivery, pronunciation, and confidence are outside its scope." : "This saved result uses the original rule-based text assessment."}</p>`;
}
function escapeHtml(value) {
    return String(value ?? "").replace(/[&<>"']/g, c => ({"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;"}[c]));
}

const activityDayFormat = new Intl.DateTimeFormat("en-GB", {dateStyle: "medium", timeZone: "UTC"});
const activityTimeFormat = new Intl.DateTimeFormat("en-US", {
    hour: "numeric", minute: "2-digit", hour12: true, timeZone: "UTC"
});
const activityScoreFormat = new Intl.NumberFormat(undefined, {maximumFractionDigits: 1});

function formatActivityDate(storedDate) {
    const date = new Date(storedDate?.replace(" ", "T") + "Z");
    if (!Number.isFinite(date.getTime())) return storedDate ?? "Date unavailable";
    return activityDayFormat.format(date) + " · " + activityTimeFormat.format(date);
}

function formatActivityScore(score) {
    return Number.isFinite(score) ? activityScoreFormat.format(score) + " / 100" : "Unscored";
}

function speechPracticeMetrics(record) {
    const duration = Number.isFinite(record.durationSeconds) ? Math.round(record.durationSeconds) : null;
    const minutes = Math.floor(duration / 60);
    const seconds = duration % 60;
    return [
        ["Confidence", Number.isFinite(record.confidencePercent) ? `${activityScoreFormat.format(record.confidencePercent)}%` : null],
        ["Speaking pace", Number.isFinite(record.paceWpm) ? `${activityScoreFormat.format(record.paceWpm)} wpm` : null],
        ["Duration", duration === null ? null : minutes ? `${minutes}m ${seconds}s` : `${seconds}s`]
    ].filter(([, value]) => value !== null);
}

function renderPracticeActions(record, label, showView = true) {
    const kind = record.kind === "speech" ? "speech" : "interview";
    const recordId = encodeURIComponent(record.id);
    const menuId = `practice-actions-${kind}-${recordId}`;
    const date = escapeHtml(formatActivityDate(record.date));
    const view = kind === "speech"
        ? '<button type="button" data-practice-action="view">View feedback</button>'
        : `<a href="results.html?sessionId=${recordId}">View feedback</a>`;
    return `<button type="button" class="practice-actions__trigger" popovertarget="${menuId}"
      aria-label="More actions for ${escapeHtml(label)} from ${date}"><span aria-hidden="true">⋮</span></button>
      <div id="${menuId}" class="practice-actions__menu" popover data-practice-kind="${kind}" data-practice-id="${recordId}">
        ${showView ? view : ""}
        <button type="button" data-practice-action="delete">Delete</button>
      </div>`;
}

function feedbackParagraphs(text) {
    const paragraphs = text.trim().split(/\n\s*\n/);
    if (paragraphs.length > 1) return paragraphs;

    const transition = text.match(/[.!?]\s+(?=(?:however|to improve|for your next|one way to improve|try|consider)\b)/i);
    if (transition) {
        const boundary = transition.index + transition[0].length;
        return [text.slice(0, boundary).trim(), text.slice(boundary).trim()];
    }
    return paragraphs;
}

function initPracticeActions(container, getRecords, onDeleted, onError) {
    document.body.insertAdjacentHTML("beforeend", `<dialog id="deletePracticeDialog" class="practice-dialog practice-delete-dialog" aria-labelledby="deletePracticeTitle" aria-describedby="deletePracticeDescription deletePracticeWarning">
    <form method="dialog" class="practice-dialog__form">
      <header class="practice-dialog__header">
        <h2 id="deletePracticeTitle">Are you sure want to delete?</h2>
      </header>
      <div class="practice-dialog__body practice-delete-dialog__details">
        <p id="deletePracticeDescription"></p>
        <p id="deletePracticeWarning">This action cannot be undone.</p>
      </div>
      <footer class="practice-dialog__actions">
        <button type="submit" class="practice-dialog__cancel" value="cancel" autofocus>Cancel</button>
        <button type="submit" class="practice-dialog__primary" value="delete">Delete</button>
      </footer>
    </form>
  </dialog>
      <dialog id="viewSpeechDialog" class="practice-dialog practice-view-dialog" aria-labelledby="viewSpeechTitle" aria-describedby="viewSpeechSummary">
        <form method="dialog" class="practice-dialog__form">
          <header class="practice-dialog__header">
            <h2 id="viewSpeechTitle">Speech feedback</h2>
            <p id="viewSpeechSummary"></p>
          </header>
          <div class="practice-dialog__body">
            <div class="practice-view-dialog__recording">
              <h3>Recording</h3>
              <audio id="viewSpeechRecording" controls preload="none" aria-label="Practice recording" hidden></audio>
              <p id="viewSpeechRecordingStatus" role="status"></p>
            </div>
            <section class="practice-view-dialog__feedback" aria-label="AI feedback">
              <div id="viewSpeechFeedback" aria-live="polite"></div>
              <button id="viewSpeechFeedbackToggle" class="practice-view-dialog__feedback-toggle" type="button"
                aria-controls="viewSpeechFeedback" aria-expanded="false" hidden>Show more</button>
            </section>
          </div>
          <footer class="practice-dialog__actions">
            <button class="practice-dialog__cancel" autofocus>Close</button>
          </footer>
        </form>
      </dialog>`);
    const deleteDialog = document.getElementById("deletePracticeDialog");
    const deleteDescription = document.getElementById("deletePracticeDescription");
    const viewDialog = document.getElementById("viewSpeechDialog");
    const viewSummary = document.getElementById("viewSpeechSummary");
    const viewFeedback = document.getElementById("viewSpeechFeedback");
    const feedbackToggle = document.getElementById("viewSpeechFeedbackToggle");
    let fullFeedback = [];
    let previewFeedback = [];
    const recording = document.getElementById("viewSpeechRecording");
    const recordingStatus = document.getElementById("viewSpeechRecordingStatus");
    let speechViewRequest;
    let speechPracticeId;
    let pendingDelete;
    let deleting = false;

    deleteDialog.addEventListener("close", async () => {
        const record = pendingDelete;
        pendingDelete = undefined;
        if (!record || deleteDialog.returnValue !== "delete") return;

        deleting = true;
        try {
            const response = await apiRequest(`/activity/${encodeURIComponent(record.kind)}/${encodeURIComponent(record.id)}`, {method: "DELETE"});
            if (!response.success) throw new Error(response.message);
            await onDeleted();
        } catch (error) {
            onError(error.message || "Could not delete the practice. Try again.");
        } finally {
            deleting = false;
        }
    });

    function stopRecording() {
        if (!recording.hasAttribute("src")) return;
        recording.pause();
        recording.removeAttribute("src");
        recording.load();
    }

    function renderFeedback(expanded) {
        const restoreFocus = document.activeElement === feedbackToggle;
        const paragraphs = expanded ? fullFeedback : previewFeedback;
        viewFeedback.replaceChildren(...paragraphs.map(text => {
            const paragraph = document.createElement("p");
            paragraph.textContent = text;
            return paragraph;
        }));

        if (!feedbackToggle.hidden) {
            feedbackToggle.textContent = expanded ? "Show less" : "Show more";
            feedbackToggle.setAttribute("aria-expanded", String(expanded));
            viewFeedback.lastElementChild.append(" ", feedbackToggle);
            if (restoreFocus) feedbackToggle.focus({preventScroll: true});
        }
    }

    feedbackToggle.addEventListener("click", () => {
        renderFeedback(feedbackToggle.getAttribute("aria-expanded") !== "true");
    });

    async function showFeedback() {
        const {signal} = speechViewRequest;
        feedbackToggle.hidden = true;
        viewFeedback.textContent = "Loading feedback…";
        try {
            const result = await apiRequest(`/speech/feedback?practiceId=${encodeURIComponent(speechPracticeId)}`, {signal});
            if (signal.aborted || !viewDialog.open) return;

            const text = result.data?.feedback?.trim();
            if (!text) {
                viewFeedback.textContent = "AI feedback wasn’t saved for this attempt.";
                return;
            }
            fullFeedback = feedbackParagraphs(text);
            const previewLimit = 210;
            const characters = Array.from(text);
            feedbackToggle.hidden = characters.length <= previewLimit;
            if (feedbackToggle.hidden) {
                previewFeedback = fullFeedback;
            } else {
                const prefix = characters.slice(0, previewLimit).join("");
                const wordBoundary = Math.max(prefix.lastIndexOf(" "), prefix.lastIndexOf("\n"));
                const end = wordBoundary >= previewLimit - 40 ? wordBoundary : prefix.length;
                previewFeedback = feedbackParagraphs(prefix.slice(0, end).trimEnd() + "…");
            }
            renderFeedback(false);
        } catch {
            if (!signal.aborted && viewDialog.open) {
                viewFeedback.textContent = "Could not load AI feedback. Close this dialog and try again.";
            }
        }
    }

    viewDialog.addEventListener("close", () => {
        if (!viewDialog.open) {
            speechViewRequest?.abort();
            stopRecording();
        }
    });
    recording.addEventListener("error", () => {
        if (viewDialog.open && recording.hasAttribute("src")) {
            recording.hidden = true;
            recordingStatus.textContent = "Could not play this recording.";
        }
    });

    container.addEventListener("click", event => {
        const trigger = event.target.closest(".practice-actions__trigger");
        if (trigger) {
            const menu = trigger.popoverTargetElement;
            const bounds = trigger.getBoundingClientRect();
            menu.style.right = `${Math.max(8, window.innerWidth - bounds.right)}px`;
            const spaceBelow = window.innerHeight - bounds.bottom;
            menu.style.top = spaceBelow >= 96 ? `${bounds.bottom + 4}px` : "auto";
            menu.style.bottom = spaceBelow >= 96 ? "auto" : `${window.innerHeight - bounds.top + 4}px`;
            return;
        }

        const action = event.target.closest("[data-practice-action]");
        if (!action) return;
        const menu = action.closest(".practice-actions__menu");
        const record = getRecords().find(entry =>
            entry.kind === menu.dataset.practiceKind && String(entry.id) === menu.dataset.practiceId);
        if (!record || deleting) return;

        menu.hidePopover();
        menu.previousElementSibling.focus({preventScroll: true});
        if (action.dataset.practiceAction === "view") {
            viewSummary.textContent = [record.type, formatActivityDate(record.date)].filter(Boolean).join(" · ");
            stopRecording();
            recording.hidden = !record.hasRecording;
            recordingStatus.textContent = record.hasRecording ? "" : "No recording was saved for this practice.";
            speechViewRequest?.abort();
            speechViewRequest = new AbortController();
            speechPracticeId = record.id;
            transcriptLoaded = false;
            viewDialog.showModal();
            showFeedback();
            if (record.hasRecording) recording.src = `/api/speech/recording?practiceId=${encodeURIComponent(record.id)}`;
        } else {
            pendingDelete = record;
            deleteDialog.returnValue = "cancel";
            const label = record.kind === "speech" ? "Speech Practice" : "AI Interview";
            deleteDescription.textContent = `${label} · ${formatActivityDate(record.date)}`;
            deleteDialog.showModal();
        }
    });

    const closeMenu = () => container.querySelector(".practice-actions__menu:popover-open")?.hidePopover();
    window.addEventListener("scroll", closeMenu, {capture: true});
    window.addEventListener("resize", closeMenu);
}

async function loadRecentActivity() {
    const list = document.getElementById("recentActivityRows");
    if (!list) return;
    const status = document.getElementById("recentActivityStatus");
    try {
        const result = await apiRequest("/activity?recent=true");
        if (!result.success) throw new Error(result.message);
        status.textContent = result.data.length ? "" : "Your completed practices will appear here.";
        list.innerHTML = result.data.map(entry => {
            const speech = entry.kind === "speech";
            const icon = speech ? "microphone" : "gamepad";
            const label = speech ? "Speech Practice" : "AI Interview";
            const date = escapeHtml(formatActivityDate(entry.date));
            const unscored = Number.isFinite(entry.score) ? "" : " recent-activity__score--empty";
            return `<li class="recent-activity__item">
                <div class="recent-activity__info">
                  <span class="recent-activity__icon${speech ? "" : " recent-activity__icon--interview"}" aria-hidden="true">
                    <i class="sidebar-icon sidebar-icon--${icon}"></i>
                  </span>
                  <div><strong>${label}</strong><span class="recent-activity__date">${date}</span></div>
                </div>
                <span class="recent-activity__score${unscored}">${formatActivityScore(entry.score)}</span>
                ${renderPracticeActions(entry, label, false)}
              </li>`;
        }).join("");
        initPracticeActions(list, () => result.data, () => window.location.reload(), message => {
            status.textContent = message;
        });
    } catch (error) {
        status.textContent = "Could not load recent activity.";
    }
}

async function loadHistory() {
    const body = document.getElementById("historyRows");
    if (!body) return;
    try {
        const result = await apiRequest("/activity");
        if (!result.success) throw new Error(result.message);
        if (result.data.length === 0) {
            body.innerHTML = '<tr><td colspan="3">Your completed practices will appear here.</td></tr>';
            return;
        }
        body.innerHTML = result.data.map(entry => {
            const label = entry.kind === "speech" ? "Speech Practice" : "AI Interview";
            const date = escapeHtml(formatActivityDate(entry.date));
            return `<tr>
                <td>${label} · ${escapeHtml(entry.type)}</td>
                <td>${date}</td>
                <td>${formatActivityScore(entry.score)}</td>
              </tr>`;
        }).join("");
    } catch (error) {
        body.innerHTML = '<tr><td colspan="3">Could not load history.</td></tr>';
    }
}

function initAuthForm() {
    const registerForm = document.getElementById("registerForm");
    const form = registerForm || document.getElementById("loginForm");
    if (!form) return;

    const passwordInput = document.getElementById("password");
    const passwordToggle = document.getElementById("togglePassword");
    const message = document.getElementById("message");
    const submitButton = form.querySelector('button[type="submit"]');

    passwordToggle.addEventListener("click", () => {
        const showPassword = passwordInput.type === "password";
        passwordInput.type = showPassword ? "text" : "password";
        passwordToggle.setAttribute("aria-label", showPassword ? "Hide password" : "Show password");
    });

    form.addEventListener("submit", async event => {
        event.preventDefault();
        if (submitButton.disabled) return;

        submitButton.disabled = true;
        message.textContent = "";
        delete message.dataset.state;
        let registeringCompleted = false;
        try {
            registeringCompleted = await (registerForm ? registerStudent() : login());
        } finally {
            if (!registeringCompleted) submitButton.disabled = false;
        }
    });
}
document.addEventListener("DOMContentLoaded",()=>{
    initAuthForm();
    clearLegacyLoginData();
    loadDashboard();
    loadRecentActivity();
    loadCategories();
    initInterviewOptions();
    loadHistory();
    renderResults();
});

window.addEventListener("pageshow", event => {
    if (event.persisted) window.location.reload();
});
