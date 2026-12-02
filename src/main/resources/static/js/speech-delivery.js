const frameSeconds = 0.02;
const naturalPauseSeconds = 1.5;
const paceWindowSeconds = 2;

function percentile(sorted, fraction) {
    return sorted[Math.round(fraction * (sorted.length - 1))];
}

function sortedLevels(frames) {
    return frames.map(frame => frame.rms).sort((a, b) => a - b);
}

function decibels(amplitude) {
    return 20 * Math.log10(Math.max(0.00001, amplitude));
}

function score(value) {
    return Math.round(Math.max(0, Math.min(100, value)));
}

// Estimate fundamental frequency from the first strong dip in the normalized difference function.
function pitchAt(samples, start, sampleRate, differences) {
    const stride = Math.max(1, Math.round(sampleRate / 4000));
    const rate = sampleRate / stride;
    const shortestLag = Math.floor(rate / 520);
    const longestLag = differences.length - 1;
    const windowSize = Math.round(rate * frameSeconds);
    if (start + (windowSize + longestLag) * stride > samples.length) return 0;

    let runningTotal = 0;
    for (let lag = 1; lag <= longestLag; lag++) {
        let difference = 0;
        for (let i = 0; i < windowSize; i++) {
            const delta = samples[start + i * stride] - samples[start + (i + lag) * stride];
            difference += delta * delta;
        }
        runningTotal += difference;
        differences[lag] = runningTotal ? difference * lag / runningTotal : 1;
    }
    for (let lag = shortestLag; lag < longestLag; lag++) {
        if (differences[lag] < 0.2 && differences[lag] <= differences[lag + 1]) return rate / lag;
    }
    return 0;
}

function readFrames(samples, sampleRate) {
    const frameSize = Math.round(sampleRate * frameSeconds);
    const frames = [];
    for (let start = 0; start + frameSize <= samples.length; start += frameSize) {
        let energy = 0;
        let sum = 0;
        let clipped = 0;
        for (let i = start; i < start + frameSize; i++) {
            const sample = samples[i];
            energy += sample * sample;
            sum += sample;
            if (Math.abs(sample) >= 0.99) clipped++;
        }
        const rms = Math.sqrt(Math.max(0, energy / frameSize - (sum / frameSize) ** 2));
        frames.push({rms, clipped: clipped / frameSize, pitch: 0, speech: false});
    }

    const levels = sortedLevels(frames);
    const floor = percentile(levels, 0.2);
    const upperLevel = percentile(levels, 0.9);
    const threshold = Math.max(0.00015, upperLevel > floor * 2.5 ? Math.max(floor * 1.8, upperLevel * 0.07) : upperLevel * 0.3);
    const pitchSampleRate = sampleRate / Math.max(1, Math.round(sampleRate / 4000));
    const differences = new Float32Array(Math.ceil(pitchSampleRate / 60) + 1);
    for (let i = 0; i < frames.length; i += 2) {
        if (frames[i].rms >= threshold) frames[i].pitch = pitchAt(samples, i * frameSize, sampleRate, differences);
    }

    // Start with periodic voice frames and include nearby unvoiced consonants above the noise floor.
    for (let i = 0; i < frames.length; i++) {
        if (!frames[i].pitch) continue;
        frames[i].speech = true;
        for (const direction of [-1, 1]) {
            for (let distance = 1; distance <= 5; distance++) {
                const neighbour = frames[i + distance * direction];
                if (!neighbour || neighbour.rms < threshold) break;
                neighbour.speech = true;
            }
        }
    }
    return {frames, floor};
}

function rhythmWindows(frames, levels, minProminence) {
    const framesPerWindow = paceWindowSeconds / frameSeconds;
    const windows = [];
    let speechFrames = 0;
    let peaks = 0;
    let lastPeak = -6;
    for (let i = 1; i < frames.length - 1; i++) {
        if (!frames[i].speech) continue;
        speechFrames++;
        if (i - lastPeak >= 6 && levels[i] >= levels[i - 1] && levels[i] > levels[i + 1]
                && frames.slice(Math.max(0, i - 1), i + 2).some(frame => frame.pitch > 0)) {
            const before = Math.min(...levels.slice(Math.max(0, i - 6), i));
            const after = Math.min(...levels.slice(i + 1, i + 7));
            if (levels[i] - Math.max(before, after) >= minProminence) {
                peaks++;
                lastPeak = i;
            }
        }
        if (speechFrames === framesPerWindow) {
            windows.push(peaks);
            speechFrames = 0;
            peaks = 0;
        }
    }
    return windows;
}

function speakingConsistency(frames) {
    // Estimate syllable rhythm from local peaks in voiced intensity across equal amounts of active speech.
    const levels = frames.map((frame, i) => decibels(
        ((frames[i - 1]?.rms ?? frame.rms) + 2 * frame.rms + (frames[i + 1]?.rms ?? frame.rms)) / 4
    ));
    // Try gentler peaks when the recording has little contrast between syllables.
    for (const prominence of [2.5, 1.5]) {
        const windows = rhythmWindows(frames, levels, prominence);
        if (windows.length < 2) return null;
        const mean = windows.reduce((sum, value) => sum + value, 0) / windows.length;
        if (mean < 2) continue;
        const variance = windows.reduce((sum, value) => sum + (value - mean) ** 2, 0) / windows.length;
        return score(100 - 120 * Math.max(0, Math.sqrt(variance) / mean - 0.15));
    }
    return null;
}

function isAbruptReversal(rise, fall, threshold) {
    return Math.sign(rise) === Math.sign(fall) && Math.min(Math.abs(rise), Math.abs(fall)) > threshold;
}

function nearbyPitchedFrame(frames, index, direction) {
    const maxGap = Math.round(0.12 / frameSeconds);
    for (let offset = 1; offset <= maxGap; offset++) {
        const frame = frames[index + direction * offset];
        if (!frame?.speech) break;
        if (frame.pitch) return frame;
    }
    return null;
}

function vocalStability(frames, intervalSeconds = 0) {
    const comparisonStep = Math.round(intervalSeconds / frameSeconds);
    const edge = Math.max(2, comparisonStep);
    let comparisons = 0;
    let pitchSwings = 0;
    let levelSwings = 0;
    // Look for rapid jumps that reverse direction during voiced speech.
    for (let i = edge; i < frames.length - edge; i++) {
        const current = frames[i];
        if (!current.pitch || !frames[i - 2].speech || !frames[i + 2].speech) continue;
        const previous = comparisonStep ? frames[i - comparisonStep] : nearbyPitchedFrame(frames, i, -1);
        const next = comparisonStep ? frames[i + comparisonStep] : nearbyPitchedFrame(frames, i, 1);
        if (!previous?.pitch || !next?.pitch) continue;
        comparisons++;
        const pitchRise = 12 * Math.log2(current.pitch / previous.pitch);
        const pitchFall = 12 * Math.log2(current.pitch / next.pitch);
        if (isAbruptReversal(pitchRise, pitchFall, 4)) pitchSwings++;

        const level = decibels(current.rms);
        if (isAbruptReversal(level - decibels(previous.rms), level - decibels(next.rms), 12)) levelSwings++;
    }
    if (comparisons < 12) return null;

    // Allow occasional jumps. A penalty requires a recurring pattern.
    const pitchPenalty = Math.min(50, 250 * Math.max(0, pitchSwings / comparisons - 0.10));
    const levelPenalty = Math.min(50, 250 * Math.max(0, levelSwings / comparisons - 0.10));
    return score(100 - pitchPenalty - levelPenalty);
}

function pauseManagement(frames) {
    let gap = 0;
    let excess = 0;
    let longPauses = 0;
    for (const frame of frames) {
        if (!frame.speech) {
            gap++;
            continue;
        }
        const seconds = gap * frameSeconds;
        if (seconds > naturalPauseSeconds) {
            excess += seconds - naturalPauseSeconds;
            longPauses++;
        }
        gap = 0;
    }
    const duration = frames.length * frameSeconds;
    return score(100 - 220 * (excess / duration) - 4 * Math.max(0, longPauses - duration / 15));
}

function voiceAudibility(frames, floor, voiced, levels) {
    if (!voiced.length) return null;
    const quietVoice = decibels(percentile(levels, 0.2));
    const quiet = frames.filter(frame => !frame.speech);
    const noise = quiet.length >= 15 ? decibels(percentile(sortedLevels(quiet), 0.3)) : decibels(floor) - 18;
    const lowVolumePenalty = 3 * Math.max(0, -36 - quietVoice);
    const noisePenalty = 4 * Math.max(0, 15 - (quietVoice - noise));
    const clippingPenalty = voiced.reduce((sum, frame) => sum + frame.clipped, 0) / voiced.length * 200;
    return score(100 - Math.max(lowVolumePenalty, noisePenalty) - clippingPenalty);
}

function analyseDelivery(frames, floor, voiced, levels) {
    const first = frames.findIndex(frame => frame.speech);
    const last = frames.findLastIndex(frame => frame.speech);
    if (first < 0) return null;
    const spokenSection = frames.slice(first, last + 1);
    const regularStability = vocalStability(spokenSection, 0.08) ?? vocalStability(spokenSection, 0.04);
    // Irregular pitch readings can still support the same comparison over nearby voice frames.
    const stability = regularStability ?? vocalStability(spokenSection);
    return {
        speakingConsistency: speakingConsistency(spokenSection),
        vocalStability: stability,
        vocalStabilityFallback: regularStability === null && stability !== null,
        pauseManagement: pauseManagement(spokenSection),
        voiceAudibility: voiceAudibility(frames, floor, voiced, levels)
    };
}

function summariseVoice(voiced, levels) {
    // Require several voiced frames and use central percentiles to reduce the effect of outliers.
    if (voiced.length < 15) return null;
    const pitches = voiced.map(frame => frame.pitch).sort((a, b) => a - b);
    return {
        medianPitchHz: Math.round(percentile(pitches, 0.5)),
        lowPitchHz: Math.round(percentile(pitches, 0.1)),
        highPitchHz: Math.round(percentile(pitches, 0.9)),
        volumeRangeDb: Math.round(decibels(percentile(levels, 0.9)) - decibels(percentile(levels, 0.1)))
    };
}

function transcriptCuts(frames, sampleRate) {
    const count = Math.min(12, Math.ceil(frames.length * frameSeconds / 8));
    const framesPerClip = frames.length / count;
    const search = Math.min(Math.floor(framesPerClip / 4), Math.round(2 / frameSeconds));
    const frameSize = Math.round(sampleRate * frameSeconds);
    const cuts = [];
    for (let clip = 1; clip < count; clip++) {
        const centre = Math.round(clip * framesPerClip);
        let best = centre;
        let lowest = Infinity;
        // Prefer a quiet boundary across several frames to avoid splitting a word.
        for (let i = centre - search; i <= centre + search; i++) {
            let level = 0;
            for (let j = i - 4; j < i + 4; j++) level += frames[j].rms;
            level += Math.abs(i - centre) * 0.00004;
            if (level < lowest) {
                best = i;
                lowest = level;
            }
        }
        cuts.push(best * frameSize);
    }
    return cuts;
}

self.onmessage = ({data: {samples, sampleRate}}) => {
    const {frames, floor} = readFrames(samples, sampleRate);
    const voiced = frames.filter(frame => frame.pitch > 0);
    const levels = sortedLevels(voiced);
    self.postMessage({
        voice: summariseVoice(voiced, levels),
        delivery: samples.length >= sampleRate * 4 ? analyseDelivery(frames, floor, voiced, levels) : null,
        transcriptCuts: transcriptCuts(frames, sampleRate)
    });
};
