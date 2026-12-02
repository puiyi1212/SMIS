const startSpeech = document.getElementById("startSpeech");
const pauseSpeech = document.getElementById("pauseSpeech");
const stopSpeech = document.getElementById("stopSpeech");
const speechStatus = document.getElementById("speechStatus");
const playback = document.getElementById("speechPlayback");
const player = document.getElementById("speechPlayer");
const captureControls = document.getElementById("speechCaptureControls");
const playButton = document.getElementById("speechPlay");
const seek = document.getElementById("speechSeek");
const playbackTime = document.getElementById("speechPlaybackTime");
const speed = document.getElementById("speechSpeed");
const mute = document.getElementById("speechMute");
const download = document.getElementById("speechDownload");
const replaceSpeech = document.getElementById("replaceSpeech");
const elapsed = document.getElementById("elapsed");
const canvas = document.getElementById("waveform");
const brush = canvas.getContext("2d");
const wavePanel = canvas.closest(".speech-wave");
const waveformStyle = getComputedStyle(wavePanel);
const waveInk = waveformStyle.getPropertyValue("--wave-ink").trim();
const waveRest = waveformStyle.getPropertyValue("--wave-rest").trim();
const waveSegment = waveformStyle.getPropertyValue("--wave-segment").trim();
const waveformBars = 90;
const audioSizeLimit = 20_000_000;

let stream;
let recorder;
let audioContext;
let animation;
let recordingUrl;
const waveformHistory = [];
let lastWaveSample = -100;
const waveLabel = document.getElementById("waveLabel");

function resetWaveform(label) {
    waveformHistory.length = 0;
    lastWaveSample = -100;
    waveLabel.textContent = label;
}
let selectedAudio;
let captureDuration = 0;
let decodedAudio;
let decodedDuration = 0;
let recordingMeasurements;
let analysisVersion = 0;
let analysing = false;
let reviewSaved = false;
const upload = document.getElementById("speechUpload");
const practiceType = document.getElementById("speechType");
const analyseButton = document.getElementById("analyseSpeech");
const analysisStatus = document.getElementById("analysisStatus");
const analysisResult = document.getElementById("analysisResult");
const analysisFeedback = document.getElementById("analysisFeedback");
const speechReviewScore = document.getElementById("speechReviewScore");
const transcriptPanel = document.getElementById("speechTranscript");
const transcriptText = document.getElementById("speechTranscriptText");
const transcriptRows = document.getElementById("speechTranscriptSegments");
const transcriptTiming = document.getElementById("speechTranscriptTiming");
const waveCaption = document.getElementById("speechWaveCaption");
const transcriptStatus = document.getElementById("speechTranscriptStatus");
let loadingTranscript = false;
let transcriptSegments = [];
let activeTranscriptSegment = -1;

function syncAnalysisButton() {
    analyseButton.disabled = !selectedAudio || analysing || reviewSaved || startSpeech.disabled;
    analyseButton.textContent = reviewSaved ? "Recording analysed" : "Analyse recording";
}

function resetAnalysis() {
    analysisVersion++;
    analysing = false;
    analysisStatus.textContent = "";
    analysisResult.hidden = true;
    analysisFeedback.textContent = "";
    speechReviewScore.hidden = true;
    transcriptPanel.hidden = true;
    transcriptPanel.open = false;
    transcriptText.textContent = "";
    transcriptTiming.hidden = true;
    setTranscriptSegments([]);
    transcriptStatus.textContent = "";
    loadingTranscript = false;
    renderMetrics();
    renderVoice();
    renderFillers();
    syncAnalysisButton();
}

function selectAudio(file, seconds = 0) {
    clearPlayback();
    selectedAudio = file;
    captureDuration = seconds;
    reviewSaved = false;
    resetWaveform("Recording playback");
    recordingUrl = URL.createObjectURL(file);
    playback.src = recordingUrl;
    download.href = recordingUrl;
    download.download = file.name;
    captureControls.hidden = true;
    player.hidden = false;
    wavePanel.classList.add("is-replay");
    syncPlayer();
    const pending = decodeRecording(file);
    decodedAudio = pending;
    pending.then(decoded => {
        if (!decoded || decodedAudio !== pending) return;
        decodedDuration = decoded.seconds;
        const {samples} = decoded;
        const peaks = Array.from({length: waveformBars}, (_, index) => {
            const start = Math.floor(index * samples.length / waveformBars);
            const end = Math.floor((index + 1) * samples.length / waveformBars);
            const stride = Math.max(1, Math.floor((end - start) / 1500));
            let peak = 0;
            for (let i = start; i < end; i += stride) peak = Math.max(peak, Math.abs(samples[i]));
            return peak;
        });
        const scale = 100 / Math.max(0.05, ...peaks);
        waveformHistory.push(...peaks.map(peak => peak * scale));
        syncPlayer();
    });
    resetAnalysis();
}

function clearPlayback() {
    player.hidden = true;
    captureControls.hidden = false;
    wavePanel.classList.remove("is-replay");
    selectedAudio = undefined;
    captureDuration = 0;
    decodedAudio = undefined;
    decodedDuration = 0;
    recordingMeasurements = undefined;
    download.removeAttribute("href");
    if (recordingUrl) {
        playback.pause();
        playback.removeAttribute("src");
        playback.load();
        URL.revokeObjectURL(recordingUrl);
        recordingUrl = undefined;
    }
}

function playbackDuration() {
    return Number.isFinite(playback.duration) && playback.duration > 0
        ? playback.duration : decodedDuration || captureDuration;
}

function syncPlayer() {
    if (player.hidden) return;
    const total = playbackDuration();
    const current = playback.currentTime;
    const currentLabel = formatTime(current * 1000);
    const totalLabel = total ? formatTime(total * 1000) : "—";
    playbackTime.textContent = currentLabel + " / " + totalLabel;
    seek.disabled = !total || playback.readyState === 0;
    seek.max = total || 1;
    seek.value = current;
    seek.setAttribute("aria-valuetext", currentLabel + " of " + totalLabel);
    playButton.disabled = Boolean(playback.error);
    const playing = !playback.paused && !playback.ended;
    playButton.classList.toggle("is-playing", playing);
    playButton.setAttribute("aria-label", playing ? "Pause playback" : "Play recording");
    playButton.title = playing ? "Pause" : "Play";
    syncTranscript(total ? Math.min(current, Math.max(0, total - 0.001)) : current);
    draw(undefined, 0, total ? Math.min(1, current / total) : null);
}

playButton.addEventListener("click", async () => {
    if (!playback.paused && !playback.ended) {
        playback.pause();
        return;
    }
    const url = recordingUrl;
    try {
        if (playback.ended) playback.currentTime = 0;
        await playback.play();
    } catch {
        if (url === recordingUrl) speechStatus.textContent = "This recording could not be played in your browser.";
    }
});
function seekTo(seconds) {
    playback.currentTime = seconds;
    syncPlayer();
}

seek.addEventListener("input", () => seekTo(seek.valueAsNumber));
function seekOnWaveform(event) {
    if (player.hidden || seek.disabled) return;
    const bounds = canvas.getBoundingClientRect();
    const fraction = Math.max(0, Math.min(1, (event.clientX - bounds.left) / bounds.width));
    seekTo(playbackDuration() * fraction);
}

canvas.addEventListener("click", seekOnWaveform);
canvas.addEventListener("pointerdown", event => {
    if (!event.isPrimary || event.button !== 0 || player.hidden || seek.disabled) return;
    canvas.setPointerCapture(event.pointerId);
    seekOnWaveform(event);
});
canvas.addEventListener("pointermove", event => {
    if (canvas.hasPointerCapture(event.pointerId)) seekOnWaveform(event);
});
speed.addEventListener("change", () => {
    playback.defaultPlaybackRate = Number(speed.value);
    playback.playbackRate = Number(speed.value);
});
mute.addEventListener("click", () => {
    playback.muted = !playback.muted;
    mute.classList.toggle("is-muted", playback.muted);
    mute.setAttribute("aria-label", playback.muted ? "Unmute recording" : "Mute recording");
    mute.title = playback.muted ? "Unmute" : "Mute";
});
replaceSpeech.addEventListener("click", () => startSpeech.click());
for (const event of ["loadedmetadata", "durationchange", "timeupdate", "play", "pause", "ended", "error", "seeked"]) {
    playback.addEventListener(event, syncPlayer);
}
playback.addEventListener("error", () => {
    if (!player.hidden) speechStatus.textContent = "Playback unavailable for this audio format.";
});

function updatePrompt() {
    const prompts = {
        Speech: "Open with your main idea and close with a takeaway.",
        Presentation: "Introduce the topic, guide listeners through your points, and end with next steps.",
        "Interview answer": "Try a specific example with a situation, action, and result."
    };
    document.getElementById("speechPrompt").textContent = prompts[practiceType.value];
}

practiceType.addEventListener("change", () => {
    updatePrompt();
    reviewSaved = false;
    resetAnalysis();
});

upload.addEventListener("change", () => {
    const file = upload.files[0];
    upload.value = "";
    if (!file) return;
    if (!file.size || file.size > audioSizeLimit) {
        analysisStatus.textContent = "Choose a non-empty audio file under 20 MB.";
        return;
    }
    selectAudio(file);
    recordedTime = 0;
    signals.replaceChildren();
    feedback.textContent = "Use AI review to get feedback on this upload.";
    speechStatus.textContent = file.name + " ready for review.";
});

function strongestChannel(buffer) {
    let strongestChannel = 0;
    let greatestEnergy = -1;
    for (let i = 0; i < buffer.numberOfChannels; i++) {
        const channel = buffer.getChannelData(i);
        let energy = 0;
        for (let offset = 0; offset < channel.length; offset += 31) energy += channel[offset] ** 2;
        if (energy > greatestEnergy) {
            strongestChannel = i;
            greatestEnergy = energy;
        }
    }
    return buffer.getChannelData(strongestChannel);
}

async function measureSpeech(decoded) {
    const samples = decoded.samples.slice();
    const worker = new Worker("js/speech-delivery.js?v=vocal-stability");
    try {
        return await new Promise((resolve, reject) => {
            worker.onmessage = event => resolve(event.data);
            worker.onerror = reject;
            worker.onmessageerror = reject;
            worker.postMessage({samples, sampleRate: decoded.sampleRate}, [samples.buffer]);
        });
    } finally {
        worker.terminate();
    }
}

async function decodeRecording(file) {
    const AudioDecoder = window.OfflineAudioContext || window.webkitOfflineAudioContext;
    if (!AudioDecoder) return null;
    try {
        const decoder = new AudioDecoder(1, 1, 16000);
        const buffer = await decoder.decodeAudioData(await file.arrayBuffer());
        return {seconds: buffer.duration, sampleRate: buffer.sampleRate, samples: strongestChannel(buffer)};
    } catch {
        return null;
    }
}

function appendTranscriptAudio(form, file, decoded, cuts) {
    if (!decoded || !cuts || file.size + decoded.samples.length * 2 > audioSizeLimit) return;
    const pcm = new DataView(new ArrayBuffer(decoded.samples.length * 2));
    for (let i = 0; i < decoded.samples.length; i++) {
        const sample = Math.max(-1, Math.min(1, decoded.samples[i]));
        pcm.setInt16(i * 2, Math.round(sample * 32767), true);
    }
    form.append("transcriptAudio", new Blob([pcm]), "transcript.pcm");
    form.append("transcriptCuts", new Blob([JSON.stringify(cuts)], {type: "application/json"}));
}

analyseButton.addEventListener("click", async () => {
    if (!selectedAudio || analysing || reviewSaved) return;
    if (selectedAudio.size > audioSizeLimit) {
        analysisStatus.textContent = "This recording exceeds 20 MB. Record a shorter clip.";
        return;
    }
    const version = ++analysisVersion;
    const file = selectedAudio;
    const type = practiceType.value;
    analysing = true;
    syncAnalysisButton();
    analysisResult.hidden = true;
    analysisStatus.textContent = "Analysing your recording…";
    try {
        const decoded = await decodedAudio;
        if (version !== analysisVersion) return;
        if (decoded) recordingMeasurements ??= measureSpeech(decoded).catch(() => null);
        const measurements = await recordingMeasurements;
        if (version !== analysisVersion) return;
        renderVoice(measurements?.voice ?? null);
        const delivery = measurements?.delivery;
        const seconds = decoded?.seconds ?? playbackDuration();
        const form = new FormData();
        form.append("audio", file);
        form.append("type", type);
        form.append("durationSeconds", String(seconds));
        if (delivery) {
            form.append("delivery", new Blob([JSON.stringify(delivery)], {type: "application/json"}));
        }
        appendTranscriptAudio(form, file, decoded, measurements?.transcriptCuts);
        const result = await apiRequest("/speech/analyse", {method: "POST", headers: {}, body: form});
        if (version !== analysisVersion) return;
        analysisStatus.textContent = result.message;
        if (result.success) {
            reviewSaved = true;
            analysisFeedback.textContent = typeof result.data === "string" ? result.data : result.data?.feedback ?? "";
            const score = result.data?.score;
            const rubric = result.data?.rubric;
            speechReviewScore.hidden = !Number.isFinite(score);
            if (!speechReviewScore.hidden) {
                document.getElementById("speechScore").textContent = score + " / 100";
                const breakdown = document.getElementById("speechScoreBreakdown");
                breakdown.textContent = rubric
                    ? `Structure ${rubric.structure} · Clarity ${rubric.clarity} · Content ${rubric.content}` : "";
                analysisStatus.textContent = result.message + " Speech score " + score + " out of 100.";
            }
            renderMetrics(result.data);
            renderFillers(result.data?.fillers);
            analysisResult.hidden = false;
            showTranscript(result.data);
        }
    } catch (error) {
        if (version === analysisVersion) {
            const messages = {
                400: "The server could not read this upload. Choose a WAV or MP3 file and try again.",
                404: "The running server does not have the analysis endpoint. Restart Spring Boot with the latest code.",
                413: "The server rejected this upload as too large. Try a smaller audio file.",
                415: "The server did not recognise this upload. Try selecting the audio file again."
            };
            analysisStatus.textContent = messages[error.status] || (error.status
                ? "The analysis server returned an error (HTTP " + error.status + "). Check the Spring Boot terminal."
                : "Could not reach the analysis server or read its response. Check that Spring Boot is running.");
        }
    } finally {
        if (version === analysisVersion) {
            analysing = false;
            syncAnalysisButton();
        }
    }
});

function setTranscriptSegments(segments) {
    transcriptSegments = segments;
    activeTranscriptSegment = -1;
    waveCaption.hidden = true;
    waveCaption.textContent = "";
    transcriptRows.hidden = segments.length === 0;
    transcriptRows.replaceChildren(...segments.map(segment => {
        const row = document.createElement("li");
        const button = document.createElement("button");
        const time = document.createElement("time");
        const text = document.createElement("span");
        button.type = "button";
        time.dateTime = "PT" + segment.start + "S";
        time.textContent = formatTime(segment.start * 1000);
        text.textContent = segment.text;
        button.append(time, text);
        button.addEventListener("click", () => {
            if (!seek.disabled) seekTo(Math.min(segment.start, playbackDuration()));
        });
        row.append(button);
        return row;
    }));
}

function syncTranscript(seconds) {
    const index = transcriptSegments.findIndex(segment => seconds >= segment.start && seconds < segment.end);
    if (index === activeTranscriptSegment) return;
    transcriptRows.children[activeTranscriptSegment]?.firstElementChild.removeAttribute("aria-current");
    activeTranscriptSegment = index;
    waveCaption.hidden = index < 0;
    waveCaption.textContent = transcriptSegments[index]?.text ?? "";
    if (index >= 0) {
        transcriptRows.children[index].firstElementChild.setAttribute("aria-current", "true");
        if (transcriptPanel.open) scrollToActiveTranscriptRow();
    }
}

function scrollToActiveTranscriptRow() {
    const row = transcriptRows.children[activeTranscriptSegment];
    if (!row) return;
    const {top, bottom} = row.getBoundingClientRect();
    const list = transcriptRows.getBoundingClientRect();
    if (top < list.top) transcriptRows.scrollTop -= list.top - top;
    else if (bottom > list.bottom) transcriptRows.scrollTop += Math.min(bottom - list.bottom, top - list.top);
}

function showTranscript(data) {
    const text = typeof data === "string" ? data : data?.transcript;
    const available = typeof text === "string" && text.trim() !== "";
    const segments = Array.isArray(data?.transcriptSegments) ? data.transcriptSegments : [];
    transcriptPanel.hidden = false;
    transcriptText.textContent = available && !segments.length ? text : "";
    transcriptTiming.hidden = !available || segments.length > 0;
    setTranscriptSegments(segments);
    syncPlayer();
}

transcriptPanel.addEventListener("toggle", async () => {
    if (!transcriptPanel.open || transcriptPanel.hidden) return;
    if (transcriptText.textContent || transcriptSegments.length) {
        scrollToActiveTranscriptRow();
        return;
    }
    if (!selectedAudio || loadingTranscript) return;
    const version = analysisVersion;
    const file = selectedAudio;
    const form = new FormData();
    form.append("audio", file);
    loadingTranscript = true;
    transcriptStatus.textContent = "Transcribing your recording…";
    try {
        const decoded = await decodedAudio;
        if (version !== analysisVersion) return;
        if (decoded) recordingMeasurements ??= measureSpeech(decoded).catch(() => null);
        const measurements = await recordingMeasurements;
        if (version !== analysisVersion) return;
        appendTranscriptAudio(form, file, decoded, measurements?.transcriptCuts);
        const result = await apiRequest("/speech/transcript", {method: "POST", headers: {}, body: form});
        if (version !== analysisVersion) return;
        if (result.success) showTranscript(result.data);
        transcriptStatus.textContent = result.success ? "" : result.message;
    } catch {
        if (version === analysisVersion) {
            transcriptStatus.textContent = "Could not load the transcript. Close and reopen it to try again.";
        }
    } finally {
        if (version === analysisVersion) loadingTranscript = false;
    }
});

let startedAt;
let recordedTime = 0;
let captureVersion = 0;
let longestPause = 0;
let lastSignalAt = 0;
const pace = document.getElementById("speechPace");
const paceStatus = document.getElementById("speechPaceStatus");
const paceMarker = document.getElementById("speechPaceMarker");
const confidence = document.getElementById("speechConfidence");
const confidenceMeter = document.getElementById("speechConfidenceMeter");
const deliveryHint = document.getElementById("speechDeliveryHint");
const deliveryDetails = document.getElementById("speechDeliveryDetails");
const voiceMetrics = document.getElementById("speechVoiceMetrics");
const voiceStatus = document.getElementById("speechVoiceStatus");
const typicalPitch = document.getElementById("speechTypicalPitch");
const pitchRange = document.getElementById("speechPitchRange");
const volumeRange = document.getElementById("speechVolumeRange");
const fillers = document.getElementById("speechFillers");
const signals = document.getElementById("speechSignals");
const feedback = document.getElementById("speechFeedback");

function formatTime(duration) {
    const seconds = Math.floor(duration / 1000);
    return [Math.floor(seconds / 60), seconds % 60]
        .map(part => String(part).padStart(2, "0")).join(":");
}

function duration() {
    return recordedTime + (recorder?.state === "recording" ? performance.now() - startedAt : 0);
}

function renderFillers(detected) {
    const counts = (detected || []).filter(item => item && typeof item.label === "string" &&
        item.label.trim() && Number.isInteger(item.count) && item.count > 0);
    document.getElementById("fillerStatus").textContent = !detected
        ? "Analyse a recording to detect fillers."
        : counts.length ? "" : "No fillers detected.";
    const maxCount = Math.max(1, ...counts.map(item => item.count));
    fillers.replaceChildren(...counts.map(({label, count}) => {
        const row = document.createElement("div");
        const name = document.createElement("dt");
        const value = document.createElement("dd");
        const bar = document.createElement("span");
        const total = document.createElement("span");
        name.textContent = label;
        bar.className = "speech-filler-bar";
        bar.setAttribute("aria-hidden", "true");
        bar.style.setProperty("--filler-share", 100 * count / maxCount + "%");
        total.textContent = count;
        value.append(bar, total);
        row.append(name, value);
        return row;
    }));
}

function renderMetrics(result) {
    const wpm = result?.paceWpm;
    const hasPace = Number.isFinite(wpm);
    pace.textContent = hasPace ? wpm : "—";
    paceMarker.hidden = !hasPace;
    paceStatus.hidden = !hasPace;
    if (hasPace) {
        paceStatus.textContent = wpm < 120 ? "Below target" : wpm > 160 ? "Above target" : "In range";
        paceMarker.style.setProperty("--pace-position", 100 * Math.max(0, Math.min(1, (wpm - 80) / (200 - 80))) + "%");
    }

    const hasScore = Number.isFinite(result?.confidencePercent);
    const factors = result?.delivery;
    confidence.textContent = hasScore ? result.confidencePercent + "%" : "—";
    confidenceMeter.style.setProperty("--confidence-level", hasScore ? result.confidencePercent + "%" : "0%");
    for (const item of deliveryDetails.querySelectorAll("[data-delivery]")) {
        const factor = factors?.[item.dataset.delivery];
        item.hidden = !Number.isFinite(factor);
        item.textContent = item.hidden ? "" : factor + " / 100";
    }
    deliveryHint.textContent = hasScore && !factors ? "Previously saved estimate." : "";
}

function renderVoice(voice) {
    voiceMetrics.hidden = !voice;
    if (!voice) {
        voiceStatus.textContent = voice === null
            ? "Voice measurements are unavailable for this recording."
            : "Analyse a recording to see voice measurements.";
        return;
    }
    typicalPitch.textContent = voice.medianPitchHz + " Hz";
    pitchRange.textContent = voice.lowPitchHz === voice.highPitchHz
        ? voice.lowPitchHz + " Hz"
        : voice.lowPitchHz + "–" + voice.highPitchHz + " Hz";
    volumeRange.textContent = voice.volumeRangeDb + " dB";
    voiceStatus.textContent = "Ranges use the middle 80% of voiced readings.";
}

function logSignal(message, at = duration()) {
    const row = document.createElement("li");
    const timestamp = document.createElement("time");
    timestamp.dateTime = "PT" + Math.floor(at / 1000) + "S";
    timestamp.textContent = formatTime(at);
    row.append(timestamp, message);
    signals.prepend(row);
    if (signals.children.length > 5) signals.lastElementChild.remove();
}

function draw(samples, duration = 0, progress = null) {
    brush.clearRect(0, 0, canvas.width, canvas.height);
    const segment = transcriptSegments[activeTranscriptSegment];
    if (progress !== null && segment) {
        const scale = canvas.width / playbackDuration();
        brush.fillStyle = waveSegment;
        brush.fillRect(segment.start * scale, 8, (segment.end - segment.start) * scale, canvas.height - 16);
    }
    brush.fillStyle = waveInk;
    const step = canvas.width / waveformBars;
    if (samples && duration - lastWaveSample >= 80) {
        lastWaveSample = duration;
        let peak = 0;
        for (const sample of samples) peak = Math.max(peak, Math.abs(sample - 128));
        waveformHistory.push(peak);
        if (waveformHistory.length > waveformBars) waveformHistory.shift();
    }
    brush.globalAlpha = .24;
    brush.fillRect(0, canvas.height / 2, canvas.width, 2);
    brush.globalAlpha = 1;
    waveformHistory.forEach((peak, index) => {
        if (progress !== null) brush.fillStyle = index / waveformBars < progress ? waveInk : waveRest;
        const height = Math.max(4, Math.min(canvas.height - 16, peak * 3));
        brush.fillRect(index * step + 2, (canvas.height - height) / 2, step - 4, height);
    });
    if (progress !== null) {
        brush.fillStyle = waveInk;
        brush.fillRect(Math.min(canvas.width - 2, progress * canvas.width), 9, 2, canvas.height - 18);
    }
    elapsed.textContent = formatTime(duration);
}

function releaseMicrophone() {
    cancelAnimationFrame(animation);
    stream?.getTracks().forEach(track => track.stop());
    stream = undefined;
    if (audioContext && audioContext.state !== "closed") audioContext.close().catch(() => {});
    audioContext = undefined;
}

function showRecordingPaused(paused) {
    const label = paused ? "Resume recording" : "Pause recording";
    pauseSpeech.classList.toggle("is-paused", paused);
    pauseSpeech.setAttribute("aria-label", label);
    pauseSpeech.title = label;
}

function resetControls(message) {
    startSpeech.disabled = false;
    replaceSpeech.disabled = false;
    upload.disabled = false;
    syncAnalysisButton();
    pauseSpeech.disabled = true;
    showRecordingPaused(false);
    stopSpeech.disabled = true;
    speechStatus.textContent = message;
}

startSpeech.addEventListener("click", async () => {
    if (!navigator.mediaDevices?.getUserMedia || !window.MediaRecorder || !window.AudioContext) {
        speechStatus.textContent = "Microphone recording requires a supported browser on localhost or HTTPS.";
        return;
    }
    const version = ++captureVersion;
    startSpeech.disabled = true;
    replaceSpeech.disabled = true;
    upload.disabled = true;
    resetAnalysis();
    speechStatus.textContent = "Allow microphone access to start.";
    try {
        const microphone = await navigator.mediaDevices.getUserMedia({audio: true});
        if (version !== captureVersion) {
            microphone.getTracks().forEach(track => track.stop());
            return;
        }
        stream = microphone;
        audioContext = new AudioContext();
        const analyser = audioContext.createAnalyser();
        audioContext.createMediaStreamSource(stream).connect(analyser);
        const samples = new Uint8Array(analyser.fftSize);
        recorder = new MediaRecorder(stream);
        const chunks = [];
        recorder.ondataavailable = event => {
            if (event.data.size) chunks.push(event.data);
        };
        recorder.onerror = () => {
            if (version !== captureVersion) return;
            captureVersion++;
            releaseMicrophone();
            resetControls("Recording failed. Try again.");
        };
        recorder.onstop = () => {
            if (version !== captureVersion) return;
            releaseMicrophone();
            if (!chunks.length) {
                resetControls("No audio was captured. Try again.");
                return;
            }
            const mimeType = recorder.mimeType;
            const extension = mimeType.includes("mp4") ? "m4a" : mimeType.includes("ogg") ? "ogg" : "webm";
            selectAudio(new File(chunks, "recording." + extension, {type: mimeType}), recordedTime / 1000);
            resetControls("Recording ready to play back.");
        };
        recorder.start();
        clearPlayback();
        resetWaveform("Recording");
        recordedTime = 0;
        startedAt = performance.now();
        pauseSpeech.disabled = false;
        stopSpeech.disabled = false;
        speechStatus.textContent = "Recording";
        longestPause = 0;
        lastSignalAt = 0;
        let silenceStart;
        signals.replaceChildren();
        feedback.textContent = "Finish a recording for a practice tip.";
        logSignal("Recording started");
        function update() {
            if (recorder.state === "recording") {
                analyser.getByteTimeDomainData(samples);
                const time = duration();
                draw(samples, time);
                const audible = samples.some(sample => Math.abs(sample - 128) > 5);
                if (!audible) {
                    silenceStart ??= time;
                } else if (silenceStart !== undefined) {
                    const gap = (time - silenceStart) / 1000;
                    if (gap >= 2 && silenceStart > 250) {
                        longestPause = Math.max(longestPause, gap);
                        if (time - lastSignalAt >= 2500) {
                            logSignal(gap.toFixed(1) + " s quiet gap", silenceStart);
                            lastSignalAt = time;
                        }
                    }
                    silenceStart = undefined;
                }
            }
            animation = requestAnimationFrame(update);
        }
        update();
    } catch (error) {
        if (version !== captureVersion) return;
        releaseMicrophone();
        resetControls(error.name === "NotAllowedError"
            ? "Microphone access was denied. Allow it in your browser and try again."
            : "Could not start the microphone. Check your input device and try again.");
    }
});

pauseSpeech.addEventListener("click", () => {
    if (recorder.state === "recording") {
        recorder.pause();
        recordedTime += performance.now() - startedAt;
        draw(undefined, recordedTime);
        waveLabel.textContent = "Paused";
        showRecordingPaused(true);
        speechStatus.textContent = "Paused";
    } else if (recorder.state === "paused") {
        recorder.resume();
        waveLabel.textContent = "Recording";
        startedAt = performance.now();
        showRecordingPaused(false);
        speechStatus.textContent = "Recording";
    }
});

stopSpeech.addEventListener("click", () => {
    stopSpeech.disabled = true;
    pauseSpeech.disabled = true;
    recordedTime = duration();
    recorder.stop();
    logSignal("Recording stopped", recordedTime);
    draw(undefined, recordedTime);
    feedback.textContent = longestPause >= 3
        ? "Listen to the longer gaps and check whether they help separate your ideas."
        : "Listen back and check whether your key points are easy to follow.";
});

document.getElementById("speechLogout").addEventListener("click", logout);
window.addEventListener("pagehide", () => {
    captureVersion++;
    clearPlayback();
    resetAnalysis();
    if (recorder && recorder.state !== "inactive") recorder.stop();
    releaseMicrophone();
    resetWaveform("Microphone input");
    draw();
    resetControls("Ready when you are.");
});
updatePrompt();
draw();
apiRequest("/dashboard").catch(() => {});
