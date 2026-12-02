package com.interviewtraining;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

/**
 * Stores the practice journal in a plain array with a counter, and keeps it
 * persisted to a text file so records survive restarts. Data is stored only in
 * plain Java arrays - no Java Collections classes are used.
 */
@Service
public class PracticeRepository {
    private static final int INITIAL_CAPACITY = 16;

    private PracticeRecord[] records = new PracticeRecord[INITIAL_CAPACITY];
    private int count = 0;
    private final Path file;

    public PracticeRepository(@Value("${smis.history-file:data/history_records.txt}") String fileName) {
        this.file = Path.of(fileName);
    }

    @PostConstruct
    void load() {
        try {
            if (!Files.exists(file)) return;
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                PracticeRecord record = parseLine(line);
                if (record != null) append(record);
            }
        } catch (IOException error) {
            throw new IllegalStateException("Could not read the practice history file.", error);
        }
    }

    public synchronized PracticeRecord[] all(String studentId) {
        int ownedCount = 0;
        for (int i = 0; i < count; i++) {
            if (studentId.equals(records[i].getStudentId())) ownedCount++;
        }
        PracticeRecord[] copy = new PracticeRecord[ownedCount];
        int index = 0;
        for (int i = 0; i < count; i++) {
            if (studentId.equals(records[i].getStudentId())) copy[index++] = records[i];
        }
        return copy;
    }

    public synchronized PracticeRecord find(int id, String studentId) {
        for (int i = 0; i < count; i++) {
            if (records[i].getId() == id && studentId.equals(records[i].getStudentId())) return records[i];
        }
        return null;
    }

    public synchronized PracticeRecord add(PracticeRecord record) {
        if (record.getStudentId() == null || record.getStudentId().isBlank()) {
            throw new IllegalArgumentException("A practice record must belong to a student.");
        }
        PracticeRecord stored = record.withId(nextId());
        append(stored);
        save();
        return stored;
    }

    public synchronized boolean replace(int id, String studentId, PracticeRecord updated) {
        for (int i = 0; i < count; i++) {
            if (records[i].getId() == id && studentId.equals(records[i].getStudentId())) {
                records[i] = updated.withId(id);
                save();
                return true;
            }
        }
        return false;
    }

    public synchronized boolean remove(int id, String studentId) {
        for (int i = 0; i < count; i++) {
            if (records[i].getId() == id && studentId.equals(records[i].getStudentId())) {
                for (int j = i; j < count - 1; j++) records[j] = records[j + 1];
                count--;
                records[count] = null;
                save();
                return true;
            }
        }
        return false;
    }

    private void append(PracticeRecord record) {
        if (count == records.length) {
            PracticeRecord[] grown = new PracticeRecord[records.length * 2];
            for (int i = 0; i < count; i++) grown[i] = records[i];
            records = grown;
        }
        records[count] = record;
        count++;
    }

    private int nextId() {
        int max = 0;
        for (int i = 0; i < count; i++) {
            if (records[i].getId() > max) max = records[i].getId();
        }
        return max + 1;
    }

    private void save() {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < count; i++) {
            text.append(toLine(records[i])).append('\n');
        }
        try {
            if (text.length() == 0) {
                Files.deleteIfExists(file);
            } else {
                Files.createDirectories(file.getParent());
                Files.writeString(file, text.toString(), StandardCharsets.UTF_8);
            }
        } catch (IOException error) {
            throw new IllegalStateException("Could not save the practice history file.", error);
        }
    }

    // Line format: id|kind|type|date|status|score|kind-specific fields.
    private String toLine(PracticeRecord record) {
        StringBuilder line = new StringBuilder();
        if (record.getStudentId() == null) {
            line.append(record.getId()).append('|').append(record.getKind()).append('|');
        } else {
            String owner = Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(record.getStudentId().getBytes(StandardCharsets.UTF_8));
            line.append("v2|").append(record.getId()).append('|').append(owner).append('|')
                    .append(record.getKind()).append('|');
        }
        line
                .append(sanitize(record.getType())).append('|')
                .append(sanitize(record.getDate())).append('|')
                .append(sanitize(record.getStatus())).append('|')
                .append(record.getScore() == null ? "" : record.getScore());
        if (record instanceof SpeechPracticeRecord speech) {
            line.append('|').append(number(speech.getConfidencePercent()))
                .append('|').append(number(speech.getPaceWpm()))
                .append('|').append(number(speech.getDurationSeconds()));
        } else if (record instanceof InterviewPracticeRecord interview) {
            line.append('|').append(interview.isAiReviewed());
            double[] scores = interview.getAssessmentScores();
            for (int i = 0; i < 5; i++) {
                line.append('|').append(scores == null ? "" : scores[i]);
            }
        }
        return line.toString();
    }

    private PracticeRecord parseLine(String line) {
        String[] fields = line.split("\\|", -1);
        boolean version2 = fields.length > 1 && "v2".equals(fields[0]);
        int dataOffset = version2 ? 3 : 1;
        if (fields.length < dataOffset + 5) return null;
        try {
            int id = Integer.parseInt(fields[version2 ? 1 : 0]);
            String studentId = version2
                    ? new String(Base64.getUrlDecoder().decode(fields[2]), StandardCharsets.UTF_8)
                    : null;
            String kind = fields[dataOffset];
            String type = fields[dataOffset + 1];
            String date = fields[dataOffset + 2];
            String status = fields[dataOffset + 3];
            Double score = parseDouble(fields[dataOffset + 4]);
            if ("speech".equals(kind) && fields.length >= dataOffset + 8) {
                return new SpeechPracticeRecord(id, studentId, type, date, status, score,
                        parseDouble(fields[dataOffset + 5]), parseDouble(fields[dataOffset + 6]),
                        parseDouble(fields[dataOffset + 7]));
            }
            if ("interview".equals(kind) && fields.length >= dataOffset + 11) {
                double[] scores = new double[5];
                for (int i = 0; i < 5; i++) {
                    Double value = parseDouble(fields[dataOffset + 6 + i]);
                    scores[i] = value == null ? 0 : value;
                }
                return new InterviewPracticeRecord(id, studentId, type, date, status, score, scores,
                        Boolean.parseBoolean(fields[dataOffset + 5]));
            }
        } catch (IllegalArgumentException error) {
            return null;
        }
        return null;
    }

    private static Double parseDouble(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return Double.valueOf(Double.parseDouble(value));
        } catch (NumberFormatException error) {
            return null;
        }
    }

    private static String sanitize(String value) {
        return value == null ? "" : value.replaceAll("[|\\r\\n]", " ");
    }

    private static String number(Double value) {
        return value == null ? "" : value.toString();
    }
}
