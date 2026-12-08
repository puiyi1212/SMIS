document.addEventListener("DOMContentLoaded", () => {
    const setup = document.getElementById("interviewSetup");
    const options = document.getElementById("interviewOptions");
    const battle = document.getElementById("practiceBattle");
    renderInterviewArena(battle.querySelector(".battle-left"), {live: true});
    const performancePanel = document.getElementById("practicePerformance");
    const callControls = document.getElementById("practiceCallControls");
    const interviewer = document.getElementById("practiceInterviewer");
    if (typeof mountInterviewerMotion === "function") mountInterviewerMotion(interviewer);
    const interviewerStatus = document.getElementById("practiceInterviewerState");
    const interviewerReply = document.getElementById("practiceInterviewerReply");
    const interviewerGesture = document.getElementById("practiceInterviewerGesture");
    const trend = document.getElementById("practiceTrend");
    document.getElementById("practiceBreakdown").innerHTML = battleAnalytics(INTERVIEW_BATTLE_METRICS);
    const practiceMetrics = document.getElementById("practiceMetrics");
    practiceMetrics.innerHTML = interviewScoreMetrics();
    const durationValue = practiceMetrics.querySelector(".interview-duration-value");
    const progressBar = document.getElementById("practiceProgress");
    const progressLabel = document.getElementById("practiceProgressLabel");
    const setupStatus = document.getElementById("interviewSetupStatus");
    const categoryGrid = document.getElementById("categoryGrid");
    const difficultyGrid = document.getElementById("difficultyGrid");
    const meta = document.getElementById("practiceMeta");
    const position = document.getElementById("practicePosition");
    const roundNav = document.getElementById("practiceRounds");
    const categoryStatus = document.getElementById("categoryStatus");
    const question = document.getElementById("practiceQuestion");
    const back = document.getElementById("practiceBack");
    const next = document.getElementById("practiceNext");
    const analyseButton = document.getElementById("practiceAnalyse");

    const answer = document.getElementById("practiceAnswer");
    const reviewStatus = document.getElementById("practiceReviewStatus");
    const video = document.getElementById("practiceVideo");
    const placeholder = document.getElementById("practiceVideoPlaceholder");
    const cameraStatus = document.getElementById("practiceCameraStatus");
    const cameraButton = document.getElementById("practiceCamera");
    const sessionButton = document.getElementById("practiceSession");
    const micButton = document.getElementById("practiceMic");
    const timer = document.getElementById("practiceRecordingTime");
    const elapsed = document.getElementById("practiceRecordingElapsed");
    const waveform = document.getElementById("practiceWaveform");
    const waveformBars = Array.from(waveform.children);
    const mediaStatus = document.getElementById("practiceMediaStatus");

    let roundButtons = [];
    let recordings = [];
    let cameraStream;
    let cameraRequest;
    let micRequest;
    let capture;
    let videoUrl;
    let transcriptRequest;
    let replyRequest;
    let interviewerVoice;
    let interviewActive = false;
    let interviewStarted = false;
    let interviewEnding = false;
    let interviewReviewed = false;
    let interviewElapsedMs = null;
    let interviewStartedAt = null;
    let interviewClock;
    let controlsBusy = false;
    let recordingCompletion;
    let greetingTimer;
    let gestureTimer;
    let followUp = false;
    let followUpsAsked = [];
    let answers = [];
    let interview;
    let questions = [];
    let questionIndex = 0;
    let questionRequest;
    let setupControl;

    let draftWrite = Promise.resolve();

    function queueDraftWrite(options) {
        draftWrite = draftWrite.then(async () => {
            const result = await apiRequest("/interview/draft", options);
            if (!result.success) throw new Error(result.message);
        }).catch(() => {
            const status = battle.hidden ? setupStatus : reviewStatus;
            status.textContent = "Could not sync the interview draft. Refresh or try again when SMIS is available.";
        });
    }

    function saveDraft() {
        if (interviewReviewed || !interview) return;
        const body = JSON.stringify({
            interview, answers, questionIndex, followUpsAsked, elapsedMs: currentInterviewElapsedMs()
        });
        try {
            sessionStorage.setItem(INTERVIEW_DRAFT_KEY, body);
        } catch {
            // The server can still save the draft if browser storage is unavailable.
        }
        queueDraftWrite({method: "PUT", body, keepalive: true});
    }

    function openDraft(draft) {
        ({interview, answers, questionIndex} = draft);
        interviewElapsedMs = Number.isFinite(draft.elapsedMs) && draft.elapsedMs >= 0 ? draft.elapsedMs : null;
        updateInterviewDuration();
        questions = interview.questions;
        followUpsAsked = questions.map((_, index) => draft.followUpsAsked?.[index] === true);
        recordings = questions.map(() => null);
        roundButtons = createInterviewRoundButtons(roundNav, questions.length, index => {
            if (!controlsBusy && !interviewEnding && index !== questionIndex) goToRound(index);
        });
        trend.innerHTML = interviewTrend(questions.length);
        meta.textContent = `${interview.category} · ${interview.difficulty}`;
        setupStatus.textContent = "";
        setup.hidden = true;
        battle.hidden = false;
        window.scrollTo(0, 0);
        renderQuestion();
    }

    async function restoreDraft() {
        let draft;
        options.disabled = true;
        try {
            const result = await apiRequest("/interview/draft");
            if (!result.success) throw new Error(result.message);
            draft = result.data;
        } catch {
            try {
                draft = JSON.parse(sessionStorage.getItem(INTERVIEW_DRAFT_KEY));
            } catch {
                clearInterviewDraft();
            }
        } finally {
            options.disabled = false;
        }
        if (!draft) return;
        const storedQuestions = draft.interview?.questions;
        if (typeof draft.interview?.category !== "string"
            || !["easy", "medium", "hard"].includes(draft.interview?.difficulty)
            || !Array.isArray(storedQuestions) || !storedQuestions.length
            || !storedQuestions.every(value => typeof value === "string" && value.trim())
            || !Array.isArray(draft.answers) || draft.answers.length !== storedQuestions.length
            || !draft.answers.every(value => typeof value === "string")
            || !Number.isInteger(draft.questionIndex) || draft.questionIndex < 0
            || draft.questionIndex >= storedQuestions.length) {
            clearInterviewDraft();
            return;
        }
        openDraft(draft);
    }

    async function loadCategories() {
        try {
            const categories = await apiRequest("/categories");
            categoryGrid.innerHTML = categories.map((category, index) => `
                <button type="button" class="category-card" role="radio" aria-checked="false"
                    data-value="${escapeHtml(category.name)}" tabindex="${index === 0 ? 0 : -1}">
                    <strong>${escapeHtml(category.name)}</strong>
                    <small>${escapeHtml(category.description)}</small>
                </button>`).join("");
        } catch (error) {
            categoryStatus.textContent = "Could not load categories. Refresh to try again.";
        }
    }

    function renderQuestion() {
        const lastQuestion = questionIndex === questions.length - 1;
        question.textContent = questions[questionIndex];
        renderTranscript();
        reviewStatus.textContent = "";
        mediaStatus.textContent = "";
        resetInterviewer();
        if (interviewReviewed) setInterviewerState("complete", "Interview complete");
        showVideo();
        renderProgress();
        saveDraft();
        back.setAttribute("aria-label", interviewReviewed || questionIndex > 0 ? "Previous round" : "Back to setup");
        next.hidden = lastQuestion;
        analyseButton.hidden = interviewReviewed || !lastQuestion;
        const active = document.activeElement;
        if (!battle.contains(active) || active.hidden) question.focus({preventScroll: true});
    }

    function setInterviewerState(state, label) {
        interviewer.dataset.voiceState = state;
        interviewerStatus.textContent = label;
    }

    function cancelInterviewer() {
        replyRequest?.abort();
        replyRequest = undefined;
        delete interviewer.dataset.speechStart;
        if (interviewerVoice) {
            interviewerVoice = undefined;
            window.speechSynthesis.cancel();
        }
    }

    function resetInterviewer() {
        cancelInterviewer();
        followUp = false;
        delete interviewer.dataset.clarifying;
        clearTimeout(greetingTimer);
        delete interviewer.dataset.reaction;
        clearInterviewerGesture();
        interviewerReply.textContent = "";
        interviewerReply.hidden = true;
        setInterviewerState("ready", "Ready");
    }

    function speakInterviewer(message, needsAnswer, greeting = false) {
        cancelInterviewer();
        interviewerReply.textContent = message;
        interviewerReply.hidden = message === questions[questionIndex];
        if (greeting) {
            interviewer.dataset.reactionStart = String(performance.now());
            interviewer.dataset.reaction = "wave";
            greetingTimer = setTimeout(() => { delete interviewer.dataset.reaction; }, 1850);
        }
        const clarifying = interviewer.dataset.clarifying === "true";
        const readyLabel = clarifying ? "Waiting for clarification" : needsAnswer ? "Your turn" : "Round complete";
        if (!window.speechSynthesis || !window.SpeechSynthesisUtterance) {
            setInterviewerState(needsAnswer ? "ready" : "complete", readyLabel);
            return;
        }
        const utterance = new window.SpeechSynthesisUtterance(greeting ? "Hi! Let’s begin. " + message : message);
        utterance.lang = document.documentElement.lang;
        interviewerVoice = utterance;
        delete interviewer.dataset.voiceBeat;
        setInterviewerState("speaking", clarifying ? "Asking for clarification" : "Speaking");
        utterance.onstart = () => {
            if (interviewerVoice === utterance) interviewer.dataset.speechStart = String(performance.now());
        };
        utterance.onboundary = () => {
            if (interviewerVoice === utterance) interviewer.dataset.voiceBeat = String(performance.now());
        };
        utterance.onend = () => {
            if (interviewerVoice !== utterance) return;
            interviewerVoice = undefined;
            setInterviewerState(needsAnswer ? "ready" : "complete", readyLabel);
        };
        utterance.onerror = () => {
            if (interviewerVoice !== utterance) return;
            interviewerVoice = undefined;
            setInterviewerState(needsAnswer ? "ready" : "complete", readyLabel);
            mediaStatus.textContent = "Voice playback is unavailable. Read the prompt and use the microphone to answer.";
        };
        window.speechSynthesis.speak(utterance);
    }

    function clearInterviewerGesture() {
        clearTimeout(gestureTimer);
        interviewerGesture.hidden = true;
        delete interviewer.dataset.feedback;
    }

    function showInterviewerGesture(gesture, needsFollowUp) {
        clearInterviewerGesture();
        if (needsFollowUp) interviewer.dataset.clarifying = "true";
        else delete interviewer.dataset.clarifying;
        const feedback = needsFollowUp || gesture === "encourage" ? "encourage"
            : gesture === "clap" ? "clap" : "approve";
        interviewer.dataset.feedback = feedback;
        interviewer.dataset.feedbackStart = String(performance.now());
        interviewerGesture.textContent = needsFollowUp ? "?" : {clap: "👏", approve: "👍", encourage: "💬"}[feedback];
        interviewerGesture.hidden = false;
        gestureTimer = setTimeout(clearInterviewerGesture, 2400);
    }

    async function requestInterviewerReply() {
        const allowFollowUp = !followUpsAsked[questionIndex] && answers[questionIndex].length < 4000;
        cancelInterviewer();
        const request = new AbortController();
        replyRequest = request;
        setInterviewerState("thinking", "Thinking…");
        try {
            const result = await apiRequest("/interview/reply", {
                method: "POST",
                signal: request.signal,
                body: JSON.stringify({
                    category: interview.category,
                    difficulty: interview.difficulty,
                    question: questions[questionIndex],
                    answer: answers[questionIndex],
                    allowFollowUp,
                    previousReply: interviewerReply.hidden ? "" : interviewerReply.textContent.slice(0, 600)
                })
            });
            if (replyRequest !== request) return;
            if (!result?.success || typeof result.data?.reply !== "string" || !result.data.reply.trim()) {
                throw new Error(result?.message || "The interviewer could not reply. You can continue.");
            }
            replyRequest = undefined;
            if (!allowFollowUp && (result.data.followUp === true || /[?？]/.test(result.data.reply))) {
                showInterviewerGesture("encourage", false);
                speakInterviewer("Thank you for your response.", false);
                return;
            }
            followUp = result.data.followUp === true;
            if (followUp) {
                followUpsAsked[questionIndex] = true;
                saveDraft();
            }
            showInterviewerGesture(result.data.gesture, followUp);
            speakInterviewer(result.data.reply, followUp);
        } catch (error) {
            if (replyRequest !== request) return;
            replyRequest = undefined;
            setInterviewerState("ready", "Ready");
            mediaStatus.textContent = error.status === 404
                ? "This server needs the latest interview update. Restart Spring Boot and refresh. Your answer is saved."
                : error.message || "The interviewer could not reply. You can continue.";
        }
    }

    function promptRound(greeting = false) {
        followUp = false;
        speakInterviewer(questions[questionIndex], true, greeting);
    }

    function goToRound(index) {
        questionIndex = index;
        renderQuestion();
        if (interviewActive) promptRound();
    }

    async function startInterview() {
        const category = categoryGrid.querySelector('[aria-checked="true"]');
        const difficulty = difficultyGrid.querySelector('[aria-checked="true"]');
        if (!category || !difficulty || questionRequest) return;

        const params = new URLSearchParams({category: category.dataset.value, difficulty: difficulty.dataset.value});
        const controller = new AbortController();
        const retryHint = "Select a category or difficulty to retry.";
        questionRequest = controller;
        options.disabled = true;
        setupStatus.textContent = "Preparing your questions…";

        try {
            const result = await apiRequest(`/question-bank?${params}`, {method: "POST", signal: controller.signal});
            if (questionRequest !== controller) return;
            if (!result.success || !Array.isArray(result.data) || !result.data.length ||
                !result.data.every(questionText => typeof questionText === "string" && questionText.trim())) {
                setupStatus.textContent = `${result.message || "Could not prepare your questions."} ${retryHint}`;
                return;
            }

            openDraft({
                interview: {category: category.dataset.value, difficulty: difficulty.dataset.value, questions: result.data},
                answers: result.data.map(() => ""),
                questionIndex: 0
            });
        } catch (error) {
            if (questionRequest !== controller) return;
            setupStatus.textContent = error.status === 404 || error.status === 405
                ? "This server is missing the latest interview update. Restart the app to generate questions."
                : `Could not prepare your questions. ${retryHint}`;
        } finally {
            if (questionRequest === controller) {
                questionRequest = undefined;
                options.disabled = false;
                if (!setup.hidden) setupControl?.focus();
            }
        }
    }

    function leavePractice() {
        questionRequest?.abort();
        questionRequest = undefined;
        options.disabled = false;
        setupStatus.textContent = "";
        stopInterviewClock();
        interviewActive = interviewStarted = interviewEnding = false;
        stopMedia();
        setBusy(false);
    }

    function showSetup() {
        leavePractice();
        clearInterviewDraft();
        queueDraftWrite({method: "DELETE", keepalive: true});
        battle.hidden = true;
        setup.hidden = false;
        setupControl?.focus();
    }

    function renderTranscript() {
        answer.textContent = answers[questionIndex] || "Record a response to see its transcript.";
    }

    function renderProgress() {
        renderInterviewRounds(position, roundButtons, answers, questionIndex);
        if (interviewReviewed) return;
        const answered = answers.filter(value => value.trim()).length;
        progressLabel.textContent = `${answered} / ${questions.length} rounds complete`;
        progressBar.max = questions.length;
        progressBar.value = answered;
    }

    function labelCallButton(button, label) {
        button.setAttribute("aria-label", label);
        button.title = label;
    }

    function updateRecordingTime(startedAt) {
        const seconds = Math.min(90, Math.floor((Date.now() - startedAt) / 1000));
        elapsed.textContent = `${String(Math.floor(seconds / 60)).padStart(2, "0")}:${String(seconds % 60).padStart(2, "0")}`;
    }

    function startWaveform(stream) {
        const AudioContext = window.AudioContext || window.webkitAudioContext;
        if (!AudioContext) return;
        let context;
        let frame;
        try {
            context = new AudioContext();
            const analyser = context.createAnalyser();
            analyser.fftSize = 256;
            const source = context.createMediaStreamSource(stream);
            source.connect(analyser);
            const samples = new Float32Array(analyser.fftSize);
            const levels = waveformBars.map(() => 0);
            let lastUpdate = -100;
            const draw = time => {
                if (time - lastUpdate > 80) {
                    analyser.getFloatTimeDomainData(samples);
                    const power = samples.reduce((sum, value) => sum + value * value, 0);
                    levels.shift();
                    levels.push(Math.min(1, Math.sqrt(power / samples.length) * 5));
                    waveformBars.forEach((bar, index) => bar.style.setProperty("--wave-level", 0.14 + levels[index] * 0.86));
                    lastUpdate = time;
                }
                frame = window.requestAnimationFrame(draw);
            };
            waveform.classList.add("is-live");
            context.resume().catch(() => {});
            frame = window.requestAnimationFrame(draw);
            return () => {
                window.cancelAnimationFrame(frame);
                source.disconnect();
                context.close().catch(() => {});
                waveform.classList.remove("is-live");
                waveformBars.forEach(bar => bar.style.removeProperty("--wave-level"));
            };
        } catch {
            waveform.classList.remove("is-live");
            context?.close().catch(() => {});
        }
    }

    function stopRecordingClock(pending) {
        clearTimeout(pending.timer);
        clearInterval(pending.clock);
        pending.stopWaveform?.();
        timer.hidden = true;
    }

    function interviewComplete() {
        return questions.length > 0 && answers.every(response => response.trim());
    }

    function syncCallControls() {
        back.disabled = controlsBusy || interviewEnding || (interviewReviewed && questionIndex === 0);
        analyseButton.disabled = interviewReviewed || controlsBusy || interviewEnding || !interviewComplete();
        sessionButton.dataset.active = String(interviewActive);
        sessionButton.disabled = interviewReviewed || interviewEnding;
        labelCallButton(sessionButton, interviewEnding ? "Ending interview"
            : interviewActive ? "End interview" : interviewStarted ? "Resume interview" : "Start interview");
        micButton.disabled = !interviewActive || interviewEnding || (controlsBusy && !capture) || Boolean(capture?.stopping);
        const recording = Boolean(capture && !capture.stopping);
        micButton.setAttribute("aria-pressed", String(recording));
        labelCallButton(micButton, recording ? "Turn off microphone and get feedback" : "Turn on microphone and transcribe");
    }

    function setBusy(busy) {
        controlsBusy = busy;
        next.disabled = busy || interviewEnding;
        roundButtons.forEach(button => { button.disabled = busy || interviewEnding; });
        syncCallControls();
    }

    function showVideo(preview = false) {
        video.pause();
        video.srcObject = null;
        video.removeAttribute("src");
        if (videoUrl) URL.revokeObjectURL(videoUrl);
        const recording = preview ? null : recordings[questionIndex];
        videoUrl = recording ? URL.createObjectURL(recording) : undefined;
        video.muted = !recording;
        video.controls = Boolean(recording);
        video.autoplay = Boolean(cameraStream && !recording);
        if (recording) {
            video.src = videoUrl;
        } else {
            video.srcObject = cameraStream ?? null;
            if (cameraStream) video.play().catch(() => {});
            else video.load();
        }
        video.hidden = !(recording || cameraStream);
        placeholder.hidden = !video.hidden;
        cameraStatus.textContent = recording ? "Replay" : cameraStream ? "Camera live"
            : interviewReviewed ? "No recording" : "Camera off";
        cameraButton.setAttribute("aria-pressed", String(Boolean(cameraStream)));
        labelCallButton(cameraButton, cameraStream ? "Turn off camera" : "Turn on camera");
        syncCallControls();
    }

    function stopCapture(pending) {
        stopRecordingClock(pending);
        pending.recognition?.abort();
        for (const recorder of [pending.video, pending.audio]) {
            if (recorder && recorder.state !== "inactive") recorder.stop();
        }
        pending.mic.getTracks().forEach(track => track.stop());
    }

    function stopMedia() {
        resetInterviewer();
        cameraRequest = undefined;
        micRequest = undefined;
        transcriptRequest?.abort();
        if (capture) {
            const pending = capture;
            capture = undefined;
            stopCapture(pending);
        }
        cameraStream?.getTracks().forEach(track => track.stop());
        cameraStream = undefined;
        recordings = [];
        showVideo();
    }

    function startVideoCapture(pending) {
        if (!cameraStream || !pending || pending.stopping || pending.video) return;
        try {
            const stream = new MediaStream([...cameraStream.getVideoTracks(), ...pending.mic.getAudioTracks()]);
            const recorder = new MediaRecorder(stream, {videoBitsPerSecond: 1500000});
            const blob = collectRecording(recorder);
            recorder.start();
            pending.video = recorder;
            pending.videoBlob = blob;
        } catch {
            mediaStatus.textContent = "Video recording is unavailable. Audio recording is still active.";
        }
    }

    cameraButton.addEventListener("click", async () => {
        if (cameraStream) {
            if (capture?.video?.state === "recording") capture.video.stop();
            cameraStream.getTracks().forEach(track => track.stop());
            cameraStream = undefined;
            showVideo(Boolean(capture));
            return;
        }
        if (!navigator.mediaDevices?.getUserMedia) {
            mediaStatus.textContent = "Camera access requires localhost or HTTPS and a supported browser.";
            return;
        }
        const request = {};
        cameraRequest = request;
        cameraButton.disabled = true;
        mediaStatus.textContent = "Waiting for camera permission…";
        try {
            const stream = await navigator.mediaDevices.getUserMedia({
                video: {width: {ideal: 960}, height: {ideal: 540}}, audio: false
            });
            if (cameraRequest !== request) {
                stream.getTracks().forEach(track => track.stop());
                return;
            }
            cameraStream = stream;
            mediaStatus.textContent = "";
            showVideo(true);
            startVideoCapture(capture);
        } catch {
            if (cameraRequest === request) {
                mediaStatus.textContent = "Camera access failed. Check your browser permissions and try again.";
            }
        } finally {
            if (cameraRequest === request) {
                cameraRequest = undefined;
                cameraButton.disabled = false;
            }
        }
    });

    function startLiveTranscript(pending) {
        const SpeechRecognition = window.SpeechRecognition || window.webkitSpeechRecognition;
        if (!SpeechRecognition) return false;

        try {
            const recognition = new SpeechRecognition();
            recognition.lang = document.documentElement.lang;
            recognition.continuous = true;
            recognition.interimResults = true;
            recognition.onresult = event => {
                if (capture !== pending || pending.stopping) return;
                const text = Array.from(event.results, result => result[0].transcript.trim()).join(" ").trim();
                if (text) answer.textContent = text.slice(0, 4000);
            };

            recognition.onend = () => {
                if (capture === pending && !pending.stopping) {
                    mediaStatus.textContent = "Recording continues. The final transcript will appear when you stop.";
                }
            };
            recognition.start(pending.mic.getAudioTracks()[0]);
            pending.recognition = recognition;
            return true;
        } catch {
            return false;
        }
    }

    function collectRecording(recorder) {
        const chunks = [];
        return new Promise(resolve => {
            recorder.addEventListener("dataavailable", event => {
                if (event.data.size) chunks.push(event.data);
            });
            recorder.addEventListener("stop", () => {
                resolve(new Blob(chunks, {type: recorder.mimeType || chunks[0]?.type}));
            }, {once: true});
            recorder.addEventListener("error", () => resolve(null), {once: true});
        });
    }

    function finishRecording() {
        if (recordingCompletion) return recordingCompletion;
        if (!capture || capture.stopping) return;
        capture.stopping = true;
        recordingCompletion = transcribeRecording(capture).finally(() => { recordingCompletion = undefined; });
        return recordingCompletion;
    }

    async function transcribeRecording(pending) {
        setInterviewerState("thinking", "Transcribing…");
        syncCallControls();
        stopCapture(pending);
        const [clip, audio] = await Promise.all([pending.videoBlob, pending.audioBlob]);
        if (capture !== pending) return;
        capture = undefined;
        showVideo();
        if (!audio?.size) {
            renderTranscript();
            mediaStatus.textContent = "No audio was recorded. Please record again.";
            setInterviewerState("ready", "Your turn");
            setBusy(false);
            return;
        }
        mediaStatus.textContent = "Transcribing your response…";
        const request = new AbortController();
        transcriptRequest = request;
        const form = new FormData();
        const extension = audio.type.includes("mp4") ? "m4a" : audio.type.includes("ogg") ? "ogg" : "webm";
        form.append("audio", audio, `response.${extension}`);
        let transcribed = false;
        try {
            const result = await apiRequest("/speech/transcript", {
                method: "POST", headers: {}, body: form, signal: request.signal
            });
            if (request.signal.aborted) return;
            if (!result.success || typeof result.data !== "string" || !result.data.trim()) {
                renderTranscript();
                mediaStatus.textContent = result.message || "No transcript available. Please record again.";
                return;
            }
            const response = result.data.trim();
            const previous = pending.followUp ? answers[questionIndex] + "\n\n" : "";
            answers[questionIndex] = (previous + response).slice(0, 4000);
            followUp = false;
            transcribed = true;
            recordings[questionIndex] = clip?.size ? clip : null;
            showVideo();
            renderTranscript();
            saveDraft();
            renderProgress();
            mediaStatus.textContent = "Transcript ready.";
        } catch {
            if (!request.signal.aborted) {
                renderTranscript();
                mediaStatus.textContent = "Transcription failed. Please record again.";
            }
        } finally {
            if (transcriptRequest === request) {
                transcriptRequest = undefined;
                setBusy(false);
                setInterviewerState("ready", "Ready");
            }
        }
        if (transcribed && interviewActive && !request.signal.aborted && !capture && !micRequest && !controlsBusy) {
            requestInterviewerReply();
        }
    }

    async function toggleMic() {
        if (!interviewActive || interviewEnding || micButton.disabled) return;
        if (capture) {
            await finishRecording();
            return;
        }
        if (transcriptRequest || micRequest || controlsBusy) return;
        if (!navigator.mediaDevices?.getUserMedia || !window.MediaRecorder) {
            mediaStatus.textContent = "Microphone recording requires localhost or HTTPS and a supported browser.";
            return;
        }
        cancelInterviewer();
        const request = {};
        micRequest = request;
        setBusy(true);
        mediaStatus.textContent = "Waiting for microphone permission…";
        let mic;
        try {
            mic = await navigator.mediaDevices.getUserMedia({audio: {echoCancellation: true}, video: false});
            if (micRequest !== request) {
                mic.getTracks().forEach(track => track.stop());
                return;
            }
            const audio = new MediaRecorder(mic);
            capture = {mic, audio, followUp, audioBlob: collectRecording(audio)};
            audio.start();
            delete interviewer.dataset.clarifying;
            clearInterviewerGesture();
            audio.addEventListener("error", finishRecording, {once: true});
            audio.addEventListener("stop", finishRecording, {once: true});
            startVideoCapture(capture);
            capture.stopWaveform = startWaveform(mic);
            capture.timer = setTimeout(finishRecording, 90000);
            const startedAt = Date.now();
            updateRecordingTime(startedAt);
            timer.hidden = false;
            capture.clock = setInterval(() => updateRecordingTime(startedAt), 250);
            showVideo(true);
            answer.textContent = "Listening…";
            setInterviewerState("listening", "Listening");
            mediaStatus.textContent = startLiveTranscript(capture) ? "Transcribing live…"
                : "Recording audio. Your transcript will appear when you stop.";
        } catch {
            if (capture) {
                const pending = capture;
                capture = undefined;
                stopCapture(pending);
            } else {
                mic?.getTracks().forEach(track => track.stop());
            }
            showVideo();
            renderTranscript();
            mediaStatus.textContent = "Could not start recording. Check microphone permissions and try again.";
            setInterviewerState("ready", "Your turn");
        } finally {
            if (micRequest === request) {
                micRequest = undefined;
                setBusy(Boolean(capture));
            }
        }
    }

    micButton.addEventListener("click", toggleMic);

    function currentInterviewElapsedMs() {
        if (interviewStartedAt === null) return interviewElapsedMs;
        return (interviewElapsedMs ?? 0) + performance.now() - interviewStartedAt;
    }

    function interviewDurationSeconds() {
        const elapsedMs = currentInterviewElapsedMs();
        return elapsedMs === null ? null : Math.floor(elapsedMs / 1000);
    }

    function updateInterviewDuration() {
        durationValue.textContent = formatInterviewDuration(interviewDurationSeconds());
    }

    function stopInterviewClock() {
        if (interviewStartedAt === null) return;
        interviewElapsedMs = currentInterviewElapsedMs();
        interviewStartedAt = null;
        clearInterval(interviewClock);
        updateInterviewDuration();
        saveDraft();
    }

    function startSession() {
        const firstRound = !interviewStarted;
        interviewActive = interviewStarted = true;
        interviewStartedAt = performance.now();
        updateInterviewDuration();
        interviewClock = setInterval(updateInterviewDuration, 1000);
        reviewStatus.textContent = "";
        setBusy(false);
        promptRound(firstRound);
    }

    async function endSession(shouldAnalyse = false) {
        stopInterviewClock();
        interviewEnding = true;
        interviewActive = false;
        resetInterviewer();
        micRequest = undefined;
        cameraRequest = undefined;
        cameraButton.disabled = true;
        setBusy(true);
        const completion = finishRecording();
        cameraStream?.getTracks().forEach(track => track.stop());
        cameraStream = undefined;
        showVideo();

        try {
            await completion;
            setInterviewerState("ready", "Interview ended");
            if (shouldAnalyse) {
                analyseButton.textContent = "Analysing…";
                await submitInterview();
            } else {
                reviewStatus.textContent = interviewComplete() ? ""
                    : "Interview ended. Your answers are saved. Resume to finish the remaining rounds.";
            }
        } finally {
            analyseButton.textContent = "Analyse interview";
            interviewEnding = false;
            cameraButton.disabled = interviewReviewed;
            setBusy(false);
        }
    }

    sessionButton.addEventListener("click", () => {
        if (interviewReviewed || interviewEnding) return;
        return interviewActive ? endSession() : startSession();
    });

    options.addEventListener("click", event => {
        const selected = event.target.closest('[role="radio"]');
        if (!selected) return;

        const group = selected.closest('[role="radiogroup"]');
        group.querySelectorAll('[role="radio"]').forEach(card => {
            card.setAttribute("aria-checked", String(card === selected));
            card.tabIndex = card === selected ? 0 : -1;
        });
        setupControl = selected;
        startInterview();
    });

    options.addEventListener("keydown", event => {
        const directions = {ArrowLeft: -1, ArrowUp: -1, ArrowRight: 1, ArrowDown: 1};
        const step = directions[event.key];
        const focused = event.target.closest('[role="radio"]');
        if (!step || !focused) return;

        event.preventDefault();
        const group = focused.closest('[role="radiogroup"]');
        const cards = Array.from(group.querySelectorAll('[role="radio"]'));
        const index = cards.indexOf(focused);
        const nextCard = cards[(index + step + cards.length) % cards.length];
        focused.tabIndex = -1;
        nextCard.tabIndex = 0;
        nextCard.focus();
    });

    back.addEventListener("click", () => {
        if (questionIndex === 0) {
            if (!interviewReviewed) showSetup();
            return;
        }
        goToRound(questionIndex - 1);
    });

    next.addEventListener("click", () => {
        if (questionIndex >= questions.length - 1) return;
        goToRound(questionIndex + 1);
    });

    analyseButton.addEventListener("click", () => {
        if (analyseButton.disabled || analyseButton.hidden) return;
        return endSession(true);
    });

    async function submitInterview() {
        reviewStatus.textContent = "Analysing your responses…";
        try {
            await draftWrite;
            const result = await apiRequest("/submit", {
                method: "POST",
                body: JSON.stringify({...interview, answers, durationSeconds: interviewDurationSeconds()})
            });
            if (result.success && result.data?.sessionId) {
                renderInterviewPerformance(performancePanel, result.data);
                interviewReviewed = true;
                clearInterviewDraft();
                callControls.hidden = true;
                placeholder.textContent = "No video saved";
                renderQuestion();
                return;
            }
            reviewStatus.textContent = result.message || "Could not analyse your responses. Your answers are saved. Try again.";
        } catch {
            reviewStatus.textContent = "Could not analyse your responses. Your answers are saved. Try again.";
        }
    }
    window.addEventListener("pagehide", leavePractice);
    restoreDraft();
    loadCategories();
});
