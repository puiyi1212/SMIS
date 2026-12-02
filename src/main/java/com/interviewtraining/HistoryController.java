package com.interviewtraining;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/**
 * Create/Read/Update/Delete API for the My History page. All data is stored in
 * plain arrays inside PracticeRepository (persisted to a text file), and
 * invalid input is reported through a custom checked exception.
 */
@RestController
@RequestMapping("/api/practices")
public class HistoryController {
    private final PracticeRepository repository;
    private static final DateTimeFormatter INPUT_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm");
    private static final DateTimeFormatter STORED_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    public HistoryController(PracticeRepository repository) {
        this.repository = repository;
    }

    @GetMapping
    public MainServlet.ApiResponse list(HttpServletRequest request) {
        String studentId = requireStudentId(request);
        PracticeRecord[] records = repository.all(studentId);
        PracticeView[] views = new PracticeView[records.length];
        for (int i = 0; i < records.length; i++) views[i] = new PracticeView(records[i]);
        return new MainServlet.ApiResponse(true, "History loaded.", views);
    }

    @PostMapping
    public MainServlet.ApiResponse create(@RequestBody PracticeRequest input, HttpServletRequest request) {
        try {
            String studentId = requireStudentId(request);
            PracticeRecord record = buildRecord(0, studentId, input);
            PracticeRecord stored = repository.add(record);
            return new MainServlet.ApiResponse(true, "Practice created.", new PracticeView(stored));
        } catch (InvalidPracticeUpdateException invalid) {
            return new MainServlet.ApiResponse(false, invalid.getMessage(), null);
        }
    }

    @PutMapping("/{id}")
    public MainServlet.ApiResponse update(@PathVariable int id, @RequestBody PracticeRequest input,
                                          HttpServletRequest request) {
        try {
            String studentId = requireStudentId(request);
            PracticeRecord existing = repository.find(id, studentId);
            if (existing == null) return new MainServlet.ApiResponse(false, "Practice not found.", null);
            PracticeRecord updated = buildRecord(id, studentId, input);
            boolean replaced = repository.replace(id, studentId, updated);
            if (!replaced) return new MainServlet.ApiResponse(false, "Practice not found.", null);
            return new MainServlet.ApiResponse(true, "Practice updated.", new PracticeView(updated));
        } catch (InvalidPracticeUpdateException invalid) {
            return new MainServlet.ApiResponse(false, invalid.getMessage(), null);
        }
    }

    @DeleteMapping("/{id}")
    public MainServlet.ApiResponse delete(@PathVariable int id, HttpServletRequest request) {
        String studentId = requireStudentId(request);
        if (repository.remove(id, studentId)) return new MainServlet.ApiResponse(true, "Practice deleted.", null);
        return new MainServlet.ApiResponse(false, "Practice not found.", null);
    }

    private PracticeRecord buildRecord(int id, String studentId, PracticeRequest input)
            throws InvalidPracticeUpdateException {
        if (input == null || input.kind == null) {
            throw new InvalidPracticeUpdateException("Choose a practice kind.");
        }
        String storedDate = validDate(input.date);
        Double score = validScore(input.score, "Overall score");

        if ("speech".equals(input.kind)) {
            Double confidence = validOptionalScore(input.confidencePercent, "Confidence");
            Double pace = validOptionalScore(input.paceWpm, "Speaking pace");
            Double duration = validDuration(input.durationSeconds);
            return new SpeechPracticeRecord(id, studentId, nonBlank(input.type, "Practice type"), storedDate,
                    "Completed", score, confidence, pace, duration);
        }
        if ("interview".equals(input.kind)) {
            double[] scores = validScores(input.assessmentScores);
            return new InterviewPracticeRecord(id, studentId, nonBlank(input.type, "Practice type"), storedDate,
                    "Completed", score, scores, input.aiReviewed);
        }
        throw new InvalidPracticeUpdateException("Choose a valid practice kind.");
    }

    private String validDate(String value) throws InvalidPracticeUpdateException {
        if (value == null || value.isBlank()) {
            throw new InvalidPracticeUpdateException("Enter a practice date and time.");
        }
        try {
            LocalDateTime date = LocalDateTime.parse(value, INPUT_DATE_FORMAT);
            return date.format(STORED_DATE_FORMAT);
        } catch (DateTimeParseException error) {
            throw new InvalidPracticeUpdateException("Enter a valid practice date and time.");
        }
    }

    private Double validScore(Double score, String field) throws InvalidPracticeUpdateException {
        if (score == null || !Double.isFinite(score) || score < 0 || score > 100) {
            throw new InvalidPracticeUpdateException(field + " must be a number from 0 to 100.");
        }
        return score;
    }

    private Double validOptionalScore(Double value, String field) throws InvalidPracticeUpdateException {
        if (value == null) return null;
        if (!Double.isFinite(value) || value < 0 || value > 100) {
            throw new InvalidPracticeUpdateException(field + " must be a number from 0 to 100.");
        }
        return value;
    }

    private Double validDuration(Double seconds) throws InvalidPracticeUpdateException {
        if (seconds == null || !Double.isFinite(seconds) || seconds < 0 || seconds > 86400) {
            throw new InvalidPracticeUpdateException("Practice duration must be between 0 and 86400 seconds.");
        }
        return seconds;
    }

    private double[] validScores(double[] scores) throws InvalidPracticeUpdateException {
        if (scores == null || scores.length != 5) {
            throw new InvalidPracticeUpdateException("Enter five interview assessment scores.");
        }
        for (double score : scores) {
            if (!Double.isFinite(score) || score < 0 || score > 100) {
                throw new InvalidPracticeUpdateException("Interview assessment scores must be from 0 to 100.");
            }
        }
        return scores;
    }

    private String nonBlank(String value, String field) throws InvalidPracticeUpdateException {
        if (value == null || value.isBlank()) {
            throw new InvalidPracticeUpdateException(field + " is required.");
        }
        return value.trim();
    }

    private static String requireStudentId(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        Object studentId = session == null ? null : session.getAttribute("studentId");
        if (!(studentId instanceof String id) || id.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Please log in.");
        }
        return id;
    }

    public static class PracticeRequest {
        public String kind, type, date;
        public Double score, confidencePercent, paceWpm, durationSeconds;
        public boolean aiReviewed;
        public double[] assessmentScores;
    }

    public static class PracticeView {
        public final int id;
        public final String kind, label, type, date, status;
        public final Double score;
        public final Double confidencePercent, paceWpm, durationSeconds;
        public final double[] assessmentScores;
        public final boolean aiReviewed;

        public PracticeView(PracticeRecord record) {
            this.id = record.getId();
            this.kind = record.getKind();
            this.label = record.getLabel();
            this.type = record.getType();
            this.date = record.getDate();
            this.status = record.getStatus();
            this.score = record.getScore();
            if (record instanceof SpeechPracticeRecord speech) {
                this.confidencePercent = speech.getConfidencePercent();
                this.paceWpm = speech.getPaceWpm();
                this.durationSeconds = speech.getDurationSeconds();
                this.assessmentScores = null;
            } else {
                this.confidencePercent = null;
                this.paceWpm = null;
                this.durationSeconds = null;
                this.assessmentScores = record.getAssessmentScores();
            }
            this.aiReviewed = record.isAiReviewed();
        }
    }
}
