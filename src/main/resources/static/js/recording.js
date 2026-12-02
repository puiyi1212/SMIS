let speechRecognition = null;
function startRecording() {
    const SpeechRecognition = window.SpeechRecognition || window.webkitSpeechRecognition;
    const status = document.getElementById("recordStatus");
    if (!SpeechRecognition) {
        status.textContent = "Speech recognition is unavailable. Please type your answer.";
        alert("Your browser does not support the Web Speech API. You can type your answer manually.");
        return;
    }
    speechRecognition = new SpeechRecognition();
    speechRecognition.lang = "en-US";
    speechRecognition.continuous = true;
    speechRecognition.interimResults = true;
    speechRecognition.onresult = function(event) {
        let transcript = "";
        for (let i = 0; i < event.results.length; i++) {
            transcript += event.results[i][0].transcript + " ";
        }
        document.getElementById("answerText").value = transcript.trim();
    };
    speechRecognition.onerror = function(event) {
        status.textContent = "Recording error: " + event.error + ". You may type your answer.";
    };
    speechRecognition.onend = function() {
        document.getElementById("startRecord").disabled = false;
        document.getElementById("stopRecord").disabled = true;
        if (status.textContent === "Recording...") status.textContent = "Recording stopped.";
    };
    speechRecognition.start();
    document.getElementById("startRecord").disabled = true;
    document.getElementById("stopRecord").disabled = false;
    status.textContent = "Recording...";
}
function stopRecording() {
    if (speechRecognition) speechRecognition.stop();
}
