package com.interviewtraining;

import org.springframework.core.io.ByteArrayResource;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

record SpeechTranscriptAudio(byte[] pcm, int[] cuts) {
    private static final int SAMPLE_RATE = 16_000;
    private static final int SAMPLE_BYTES = 2;
    private static final int WAV_HEADER_SIZE = 44;

    static SpeechTranscriptAudio read(MultipartFile audio, int[] cuts) throws IOException {
        if (audio == null || audio.isEmpty() || audio.getSize() % SAMPLE_BYTES != 0
                || cuts == null || cuts.length > 11) return null;
        int samples = (int) (audio.getSize() / SAMPLE_BYTES);
        int previous = 0;
        for (int cut : cuts) {
            if (cut - (long) previous < SAMPLE_RATE || cut > samples - SAMPLE_RATE) return null;
            previous = cut;
        }
        int[] copiedCuts = new int[cuts.length];
        for (int i = 0; i < cuts.length; i++) copiedCuts[i] = cuts[i];
        return new SpeechTranscriptAudio(audio.getBytes(), copiedCuts);
    }

    int sampleCount() {
        return pcm.length / SAMPLE_BYTES;
    }

    static double seconds(int samples) {
        return samples / (double) SAMPLE_RATE;
    }

    ByteArrayResource wav(int start, int end) {
        int dataSize = (end - start) * SAMPLE_BYTES;
        ByteBuffer wav = ByteBuffer.allocate(WAV_HEADER_SIZE + dataSize).order(ByteOrder.LITTLE_ENDIAN);
        wav.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(dataSize + 36);
        wav.put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16);
        wav.putShort((short) 1).putShort((short) 1);
        wav.putInt(SAMPLE_RATE).putInt(SAMPLE_RATE * SAMPLE_BYTES);
        wav.putShort((short) SAMPLE_BYTES).putShort((short) 16);
        wav.put("data".getBytes(StandardCharsets.US_ASCII)).putInt(dataSize);
        wav.put(pcm, start * SAMPLE_BYTES, dataSize);
        return new ByteArrayResource(wav.array()) {
            @Override
            public String getFilename() {
                return "speech-segment.wav";
            }
        };
    }
}
