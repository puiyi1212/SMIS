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
async function loadDashboard() {
    if (!document.getElementById("welcomeName")) return;
    try {
        const result = await apiRequest("/dashboard");
        if (!result.success) return;
        document.getElementById("welcomeName").textContent = "Welcome back, " + result.data.name + "!";
        document.getElementById("avatar").textContent = result.data.name.charAt(0).toUpperCase();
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
let questionLoadVersion = 0;
let interviewQuestions = [];
let currentQuestionIndex = 0;
let selectedCategory = "";
let selectedDifficulty = "medium";
let interviewCategories = [];

async function loadCategories() {
    const grid = document.getElementById("categoryGrid");
    if (!grid) return;
    const status = document.getElementById("categoryStatus");
    try {
        interviewCategories = await apiRequest("/categories");
        status.textContent = "";
        grid.innerHTML = interviewCategories.map(category => `
            <button type="button" class="category-card" role="radio" aria-checked="false"
                data-category="${escapeHtml(category.name)}">
                <strong>${escapeHtml(category.name)}</strong>
                <small>${escapeHtml(category.description)}</small>
            </button>`).join("");
        grid.addEventListener("click", event => {
            const card = event.target.closest(".category-card");
            if (!card) return;
            selectCategory(card.dataset.category);
        });
        updateStartButton();
    } catch (error) {
        status.textContent = "Could not load categories. Refresh to try again.";
    }
}

function selectCategory(name) {
    selectedCategory = name;
    document.querySelectorAll(".category-select .category-card").forEach(card =>
        card.setAttribute("aria-checked", String(card.dataset.category === name)));
    resetQuestionArea();
    updateStartButton();
}

function updateStartButton() {
    const start = document.getElementById("startInterview");
    if (!start) return;
    start.disabled = !selectedCategory;
}

function initDifficultyPicker() {
    const grid = document.getElementById("difficultyGrid");
    if (!grid) return;
    grid.addEventListener("click", event => {
        const card = event.target.closest(".difficulty-card");
        if (!card) return;
        selectedDifficulty = card.dataset.difficulty;
        grid.querySelectorAll(".difficulty-card").forEach(other =>
            other.setAttribute("aria-checked", String(other === card)));
        resetQuestionArea();
    });
}

function resetQuestionArea() {
    document.getElementById("questionArea").classList.add("hidden");
    interviewQuestions = [];
    currentQuestionIndex = 0;
}

async function generateInterviewQuestions() {
    if (!selectedCategory) return;
    const version = ++questionLoadVersion;
    const panel = document.getElementById("questionArea");
    const status = document.getElementById("questionLoadStatus");
    const startButton = document.getElementById("startInterview");
    resetQuestionArea();
    status.textContent = "Generating your questions with AI…";
    startButton.disabled = true;
    startButton.textContent = "Generating…";
    try {
        const result = await apiRequest("/question-bank?category=" + encodeURIComponent(selectedCategory)
            + "&difficulty=" + encodeURIComponent(selectedDifficulty), {method: "POST"});
        if (version !== questionLoadVersion) return;
        if (!result.success) {
            status.textContent = result.message || "Could not generate questions. Try again.";
            return;
        }
        const questions = result.data;
        if (!Array.isArray(questions) || !questions.length) {
            status.textContent = "The AI did not return any questions. Try again.";
            return;
        }
        status.textContent = `${questions.length} AI-generated ${selectedDifficulty} questions for ${selectedCategory}.`;
        interviewQuestions = questions;
        showQuestion();
        panel.classList.remove("hidden");
    } catch (error) {
        if (version === questionLoadVersion) {
            status.textContent = "Could not reach the AI service. Check the server and try again.";
        }
    } finally {
        if (version === questionLoadVersion) {
            startButton.disabled = !selectedCategory;
            startButton.innerHTML = 'Generate questions <span aria-hidden="true">→</span>';
        }
    }
}
function advanceQuestion() {
    if (currentQuestionIndex + 1 >= interviewQuestions.length) return;
    currentQuestionIndex++;
    showQuestion();
}
function showQuestion() {
    const total = interviewQuestions.length;
    const position = currentQuestionIndex + 1;
    document.getElementById("questionText").textContent = interviewQuestions[currentQuestionIndex];
    document.getElementById("nextQuestion").disabled = position === total;
    const progress = document.getElementById("questionProgress");
    progress.setAttribute("aria-valuemax", total);
    progress.setAttribute("aria-valuenow", position);
    document.getElementById("progressBar").style.width = (position / total * 100) + "%";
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
                ${speech ? "" : `<a class="recent-activity__view" href="results.html?sessionId=${encodeURIComponent(entry.id)}"
                  aria-label="View ${label} from ${date}">View</a>`}
                <details class="recent-activity__options">
                  <summary aria-label="More actions for ${label} from ${date}"><span aria-hidden="true">⋮</span></summary>
                  <div class="recent-activity__popover">
                    <button type="button" data-kind="${speech ? "speech" : "interview"}" data-id="${encodeURIComponent(entry.id)}">Delete from history</button>
                    <small role="status"></small>
                  </div>
                </details>
              </li>`;
        }).join("");
        list.addEventListener("click", async event => {
            const button = event.target.closest(".recent-activity__popover button");
            if (!button || button.disabled || !window.confirm("Delete this practice from My History?")) return;
            const message = button.nextElementSibling;
            button.disabled = true;
            try {
                const result = await apiRequest("/activity/" + button.dataset.kind + "/" + button.dataset.id, {method: "DELETE"});
                if (result.success) {
                    window.location.reload();
                    return;
                }
                message.textContent = result.message;
            } catch (error) {
                message.textContent = "Could not delete the practice. Try again.";
            }
            button.disabled = false;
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
    initDifficultyPicker();
    const startButton = document.getElementById("startInterview");
    if (startButton) startButton.addEventListener("click", generateInterviewQuestions);
    loadHistory();
    renderResults();
});

window.addEventListener("pageshow", event => {
    if (event.persisted) window.location.reload();
});
