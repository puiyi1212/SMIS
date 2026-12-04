
package com.interviewtraining;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.TemporalAdjusters;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

@RestController
@RequestMapping("/api")
public class MainServlet {

    private final StudentManager studentManager;
    private final InterviewManager interviewManager;
    private final SpeechAnalysis speechAnalysis;
    private final JdbcTemplate database;
    private final PracticeRepository practiceRepository;
    private final ZoneId reportingZone;

    private static final String STUDENT_ID = "studentId";
    private static final DateTimeFormatter PRACTICE_DATE_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    public MainServlet(
            StudentManager studentManager,
            InterviewManager interviewManager,
            SpeechAnalysis speechAnalysis,
            JdbcTemplate database,
            PracticeRepository practiceRepository,
            @Value("${smis.reporting-zone:Asia/Kuala_Lumpur}") String reportingZone) {

        this.studentManager = studentManager;
        this.interviewManager = interviewManager;
        this.speechAnalysis = speechAnalysis;
        this.database = database;
        this.practiceRepository = practiceRepository;
        this.reportingZone = ZoneId.of(reportingZone);
    }

    // =========================
    // REGISTRATION
    // =========================

    @PostMapping("/register")
    public ApiResponse register(@RequestBody RegisterRequest request) {

        String result = studentManager.registerStudent(
                request.studentId,
                request.name,
                request.email,
                request.password
        );

        if (!"SUCCESS".equals(result)) {
            return new ApiResponse(false, result, null);
        }

        return new ApiResponse(
                true,
                "Registration successful. You can now log in.",
                null
        );
    }

    // =========================
    // LOGIN
    // =========================

    @PostMapping("/login")
    public ApiResponse login(
            @RequestBody LoginRequest request,
            HttpServletRequest httpRequest) {

        Student student = studentManager.login(
                request.studentId,
                request.password
        );

        if (student == null) {
            return new ApiResponse(
                    false,
                    "Incorrect Student ID or password.",
                    null
            );
        }

        HttpSession existingSession = httpRequest.getSession(false);

        if (existingSession != null) {
            existingSession.invalidate();
        }

        httpRequest.getSession().setAttribute(
                STUDENT_ID,
                student.getStudentId()
        );

        StudentView view = new StudentView(
                student.getStudentId(),
                student.getName(),
                student.getEmail()
        );

        return new ApiResponse(true, "Login successful.", view);
    }

    // =========================
    // LOGOUT
    // =========================

    @PostMapping(value = "/logout", consumes = "application/json")
    public ApiResponse logout(HttpServletRequest request) {

        HttpSession session = request.getSession(false);

        if (session != null) {
            session.invalidate();
        }

        return new ApiResponse(true, "Logged out.", null);
    }

    // =========================
    // AUTHENTICATION CHECK
    // =========================

    private String requireStudentId(HttpServletRequest request) {

        HttpSession session = request.getSession(false);

        String studentId = session == null
                ? null
                : (String) session.getAttribute(STUDENT_ID);

        if (studentId == null) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Please log in."
            );
        }

        return studentId;
    }

    // =========================
    // READ USER PROFILE
    // =========================

    @GetMapping("/profile")
    public ApiResponse getProfile(HttpServletRequest request) {

        String studentId = requireStudentId(request);

        Student student = studentManager.findById(studentId);

        if (student == null) {
            return new ApiResponse(false, "Student not found.", null);
        }

        return new ApiResponse(
                true,
                "Profile loaded.",
                new StudentView(
                        student.getStudentId(),
                        student.getName(),
                        student.getEmail()
                )
        );
    }

    // =========================
    // UPDATE USER PROFILE
    // =========================

    @PutMapping("/profile")
    public ApiResponse updateProfile(
            @RequestBody UpdateProfileRequest request,
            HttpServletRequest httpRequest) {

        String studentId = requireStudentId(httpRequest);

        if (request.name == null || request.email == null
                || request.name.trim().isEmpty()
                || request.email.trim().isEmpty()) {

            return new ApiResponse(
                    false,
                    "Name and email cannot be empty.",
                    null
            );
        }

        String name = request.name.trim();
        String email = request.email.trim();

        if (name.length() > 200 || email.length() > 254
                || !email.contains("@")) {

            return new ApiResponse(
                    false,
                    "Please enter a valid name and email.",
                    null
            );
        }

        try {

            database.update(
                    "UPDATE students SET name = ?, email = ? WHERE student_id = ?",
                    name,
                    email,
                    studentId
            );

            Student updatedStudent = studentManager.findById(studentId);

            return new ApiResponse(
                    true,
                    "Profile updated successfully.",
                    new StudentView(
                            updatedStudent.getStudentId(),
                            updatedStudent.getName(),
                            updatedStudent.getEmail()
                    )
            );

        } catch (DuplicateKeyException e) {

            return new ApiResponse(
                    false,
                    "This email address is already registered.",
                    null
            );
        }
    }

    // =========================
    // UPLOAD PROFILE PICTURE
    // =========================

    @PostMapping("/profile/picture")
    public ApiResponse uploadProfilePicture(
            @RequestParam("picture") MultipartFile picture,
            HttpServletRequest request) {

        String studentId = requireStudentId(request);

        if (picture == null || picture.isEmpty()) {
            return new ApiResponse(
                    false,
                    "Please select a picture.",
                    null
            );
        }

        if (picture.getContentType() == null
                || !picture.getContentType().startsWith("image/")) {

            return new ApiResponse(
                    false,
                    "Please select a valid image.",
                    null
            );
        }

        if (picture.getSize() > 5 * 1024 * 1024) {
            return new ApiResponse(
                    false,
                    "Image must be smaller than 5MB.",
                    null
            );
        }

        try {

            database.update(
                    "UPDATE students SET profile_picture = ?, profile_picture_type = ? WHERE student_id = ?",
                    picture.getBytes(),
                    picture.getContentType(),
                    studentId
            );

            return new ApiResponse(
                    true,
                    "Profile picture uploaded successfully.",
                    null
            );

        } catch (IOException e) {

            return new ApiResponse(
                    false,
                    "Failed to upload picture.",
                    null
            );
        }
    }

    // =========================
    // DISPLAY PROFILE PICTURE
    // =========================

    @GetMapping("/profile/picture")
    public ResponseEntity<byte[]> getProfilePicture(
            HttpServletRequest request) {

        String studentId = requireStudentId(request);

        ProfilePicture picture = database.query(
                "SELECT profile_picture, profile_picture_type FROM students WHERE student_id = ?",
                rows -> {

                    if (!rows.next()) {
                        return null;
                    }

                    return new ProfilePicture(
                            rows.getBytes("profile_picture"),
                            rows.getString("profile_picture_type")
                    );
                },
                studentId
        );

        if (picture == null || picture.image == null) {
            return ResponseEntity.notFound().build();
        }

        MediaType mediaType = MediaType.parseMediaType(
                picture.type == null ? "image/jpeg" : picture.type
        );

        return ResponseEntity.ok()
                .contentType(mediaType)
                .body(picture.image);
    }

    // =========================
    // DELETE PROFILE PICTURE
    // =========================

    @DeleteMapping("/profile/picture")
    public ApiResponse deleteProfilePicture(
            HttpServletRequest request) {

        String studentId = requireStudentId(request);

        database.update(
                "UPDATE students SET profile_picture = NULL, profile_picture_type = NULL WHERE student_id = ?",
                studentId
        );

        return new ApiResponse(
                true,
                "Profile picture removed.",
                null
        );
    }

    // =========================
    // DELETE USER ACCOUNT
    // =========================

    @DeleteMapping("/profile")
    public ApiResponse deleteAccount(HttpServletRequest request) {

        String studentId = requireStudentId(request);

        int deleted = database.update(
                "DELETE FROM students WHERE student_id = ?",
                studentId
        );

        if (deleted == 0) {
            return new ApiResponse(
                    false,
                    "Account not found.",
                    null
            );
        }

        HttpSession session = request.getSession(false);

        if (session != null) {
            session.invalidate();
        }

        return new ApiResponse(
                true,
                "Account deleted successfully.",
                null
        );
    }

    // =========================
    // SPEECH ANALYSIS
    // =========================

    @PostMapping(value = "/speech/analyse", consumes = "multipart/form-data")
    public ApiResponse analyseSpeech(
            @RequestParam MultipartFile audio,
            @RequestParam String type,
            @RequestParam(defaultValue = "0") double durationSeconds,
            @RequestPart(required = false) SpeechDelivery delivery,
            @RequestPart(required = false) MultipartFile transcriptAudio,
            @RequestPart(required = false) List<Integer> transcriptCuts,
            HttpServletRequest request) throws IOException {

        String studentId = requireStudentId(request);

        if (!Double.isFinite(durationSeconds)
                || durationSeconds < 0
                || durationSeconds > 86400) {

            return new ApiResponse(
                    false,
                    "Invalid recording duration.",
                    null
            );
        }

        if (delivery != null && !delivery.isValid()) {
            return new ApiResponse(
                    false,
                    "Invalid voice delivery measurements.",
                    null
            );
        }

        String validationError = SpeechAnalysis.validatePractice(audio, type);

        if (validationError != null) {
            return new ApiResponse(false, validationError, null);
        }

        String recordingHash = recordingHash(audio.getBytes());

        ApiResponse saved = savedSpeechPractice(
                studentId,
                type,
                recordingHash,
                delivery
        );

        if (saved != null) {
            return saved;
        }

        ApiResponse result = speechAnalysis.analyse(
                audio,
                type,
                durationSeconds,
                delivery,
                SpeechTranscriptAudio.read(transcriptAudio, transcriptCuts)
        );

        if (!result.success) {
            return result;
        }

        JsonNode review = (JsonNode) result.data;

        try {

            database.update("""
                    INSERT INTO speech_practices (student_id, `type`, audio_format, duration_seconds,
                        confidence_percent, pace_wpm, overall_score, recording_hash, created_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    studentId,
                    type,
                    SpeechAnalysis.audioFormat(audio),
                    durationSeconds,
                    review.path("confidencePercent").numberValue(),
                    review.path("paceWpm").numberValue(),
                    review.path("score").asInt(),
                    recordingHash,
                    LocalDateTime.now(reportingZone)
            );

        } catch (DuplicateKeyException duplicate) {

            saved = savedSpeechPractice(
                    studentId,
                    type,
                    recordingHash,
                    delivery
            );

            if (saved == null) {
                throw duplicate;
            }

            return saved;
        }

        return new ApiResponse(true, "Practice saved.", result.data);
    }

    private ApiResponse savedSpeechPractice(
            String studentId,
            String type,
            String recordingHash,
            SpeechDelivery delivery) {

        Map<String, Object> metrics = database.query("""
                SELECT overall_score, confidence_percent, pace_wpm FROM speech_practices
                WHERE student_id = ? AND `type` = ? AND recording_hash = ?
                """,
                rows -> {

                    if (!rows.next()) {
                        return null;
                    }

                    Map<String, Object> saved = new LinkedHashMap<>();

                    saved.put("score", rows.getBigDecimal("overall_score"));
                    saved.put("confidencePercent", rows.getBigDecimal("confidence_percent"));
                    saved.put("paceWpm", rows.getBigDecimal("pace_wpm"));

                    return saved;
                },
                studentId,
                type,
                recordingHash
        );

        if (metrics == null) {
            return null;
        }

        Number savedConfidence = (Number) metrics.get("confidencePercent");

        Double confidence = delivery == null
                ? null
                : delivery.confidencePercent();

        if (confidence != null
                && (savedConfidence == null || delivery.vocalStabilityFallback())) {

            if (savedConfidence == null
                    || savedConfidence.doubleValue() != confidence) {

                int updated = database.update("""
                        UPDATE speech_practices SET confidence_percent = ?
                        WHERE student_id = ? AND `type` = ? AND recording_hash = ?
                          AND (confidence_percent = ? OR (confidence_percent IS NULL AND ? IS NULL))
                        """,
                        confidence,
                        studentId,
                        type,
                        recordingHash,
                        savedConfidence,
                        savedConfidence
                );

                if (updated == 0) {
                    return savedSpeechPractice(
                            studentId,
                            type,
                            recordingHash,
                            null
                    );
                }
            }

            metrics.put("confidencePercent", confidence);
            metrics.put("delivery", delivery);
        }

        database.update("""
                UPDATE speech_practices SET created_at = GREATEST(created_at, ?)
                WHERE student_id = ? AND `type` = ? AND recording_hash = ?
                """,
                LocalDateTime.now(reportingZone),
                studentId,
                type,
                recordingHash
        );

        return new ApiResponse(
                true,
                "Practice already saved.",
                metrics
        );
    }

    // =========================
    // SPEECH TRANSCRIPT
    // =========================

    @PostMapping(value = "/speech/transcript", consumes = "multipart/form-data")
    public ApiResponse speechTranscript(
            @RequestParam MultipartFile audio,
            @RequestPart(required = false) MultipartFile transcriptAudio,
            @RequestPart(required = false) List<Integer> transcriptCuts,
            HttpServletRequest request) throws IOException {

        requireStudentId(request);

        return speechAnalysis.transcript(
                audio,
                SpeechTranscriptAudio.read(transcriptAudio, transcriptCuts)
        );
    }

    private static String recordingHash(byte[] recording) {

        try {

            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(recording)
            );

        } catch (NoSuchAlgorithmException error) {

            throw new IllegalStateException(
                    "SHA-256 is unavailable.",
                    error
            );
        }
    }

    // =========================
    // INTERVIEW CATEGORIES
    // =========================

    @GetMapping("/categories")
    public Object categories(HttpServletRequest request) {

        requireStudentId(request);

        return interviewManager.getCategories();
    }

    // =========================
    // QUESTION BANK
    // =========================

    @PostMapping("/question-bank")
    public ApiResponse questionBank(
            @RequestParam String category,
            @RequestParam String difficulty,
            HttpServletRequest request) {

        requireStudentId(request);

        if (!interviewManager.isValidCategory(category)
                || !isValidDifficulty(difficulty)) {

            return new ApiResponse(
                    false,
                    "Choose a valid category and difficulty.",
                    null
            );
        }

        return speechAnalysis.generateQuestions(category, difficulty);
    }

    // =========================
    // GET QUESTIONS
    // =========================

    @GetMapping("/questions")
    public ApiResponse questions(
            @RequestParam String category,
            HttpServletRequest request) {

        requireStudentId(request);

        String[] questions = interviewManager.getQuestions(category);

        if (questions == null) {
            return new ApiResponse(
                    false,
                    "Invalid interview category.",
                    null
            );
        }

        return new ApiResponse(true, "Questions loaded.", questions);
    }

    // =========================
    // DASHBOARD
    // =========================

    @GetMapping("/dashboard")
    public ApiResponse dashboard(HttpServletRequest request) {

        String studentId = requireStudentId(request);

        Student student = studentManager.findById(studentId);

        if (student == null) {
            return new ApiResponse(
                    false,
                    "Student not found. Please log in again.",
                    null
            );
        }

        LocalDate today = LocalDate.now(reportingZone);

        InterviewManager.SessionStats stats =
                interviewManager.getSessionStats(studentId, today);

        SpeechPracticeStats speech = database.queryForObject("""
                SELECT COUNT(*) AS practice_count,
                    COUNT(CASE WHEN created_at >= current_start AND created_at < next_day THEN 1 END) AS current_count,
                    COUNT(CASE WHEN created_at >= previous_start AND created_at < current_start THEN 1 END) AS previous_count,
                    AVG(CASE WHEN score BETWEEN 0 AND 100 THEN score END) AS average_score,
                    AVG(CASE WHEN created_at >= current_start AND created_at < next_day
                        AND score BETWEEN 0 AND 100 THEN score END) AS current_average,
                    AVG(CASE WHEN created_at >= previous_start AND created_at < current_start
                        AND score BETWEEN 0 AND 100 THEN score END) AS previous_average
                FROM (
                    SELECT created_at, overall_score AS score FROM speech_practices WHERE student_id = ?
                ) AS reviewed_practices
                CROSS JOIN (
                    SELECT CAST(? AS DATETIME) AS previous_start, CAST(? AS DATETIME) AS current_start,
                           CAST(? AS DATETIME) AS next_day
                ) AS reporting_window
                """,
                (row, index) -> new SpeechPracticeStats(
                        row.getInt("practice_count"),
                        row.getInt("current_count"),
                        row.getInt("previous_count"),
                        row.getObject("average_score", Double.class),
                        row.getObject("current_average", Double.class),
                        row.getObject("previous_average", Double.class)
                ),
                studentId,
                today.minusDays(13).toString(),
                today.minusDays(6).toString(),
                today.plusDays(1).toString()
        );

        DashboardView view = new DashboardView(
                student.getName(),
                stats.count(),
                stats.averageScore()
        );

        view.speechPractices = speech.count();
        view.speechAverage = speech.average();

        view.speechPracticeChange = percentChange(
                (double) speech.currentCount(),
                (double) speech.previousCount()
        );

        view.speechAverageChange = percentChange(
                speech.currentAverage(),
                speech.previousAverage()
        );

        view.interviewCountChange = percentChange(
                (double) stats.currentCount(),
                (double) stats.previousCount()
        );

        view.interviewAverageChange = percentChange(
                stats.currentAverage(),
                stats.previousAverage()
        );

        return new ApiResponse(true, "Dashboard loaded.", view);
    }

    // =========================
    // DASHBOARD PERFORMANCE
    // =========================

    @GetMapping("/dashboard/performance")
    public ApiResponse performance(HttpServletRequest request) {

        String studentId = requireStudentId(request);

        LocalDate today = LocalDate.now(reportingZone);

        LocalDate weekStart = today.with(
                TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)
        );

        LocalDate from = weekStart.minusWeeks(1);
        LocalDate until = today.plusDays(1);

        PracticeRecord[] records = practiceRepository.all(studentId);

        DailyPractice[] activity = new DailyPractice[records.length];

        int activityCount = 0;

        for (PracticeRecord record : records) {

            LocalDate practiceDate;

            try {

                practiceDate = LocalDateTime.parse(
                        record.getDate(),
                        PRACTICE_DATE_FORMAT
                ).toLocalDate();

            } catch (DateTimeParseException invalidDate) {
                continue;
            }

            if (practiceDate.isBefore(from)
                    || !practiceDate.isBefore(until)) {
                continue;
            }

            String date = practiceDate.toString();

            int dayIndex = 0;

            while (dayIndex < activityCount
                    && !activity[dayIndex].date.equals(date)) {
                dayIndex++;
            }

            if (dayIndex == activityCount) {
                activity[activityCount] = new DailyPractice(date);
                activityCount++;
            }

            DailyPractice day = activity[dayIndex];

            Double score = record.getScore();

            boolean validScore = score != null
                    && Double.isFinite(score)
                    && score >= 0
                    && score <= 100;

            if ("speech".equals(record.getKind())) {

                day.speechCount++;

                if (validScore) {
                    day.speechScoreTotal += score;
                    day.speechScoreCount++;
                }

            } else if ("interview".equals(record.getKind())) {

                day.interviewCount++;

                if (validScore) {
                    day.interviewScoreTotal += score;
                    day.interviewScoreCount++;
                }
            }
        }

        for (int i = 1; i < activityCount; i++) {

            DailyPractice current = activity[i];

            int j = i - 1;

            while (j >= 0
                    && activity[j].date.compareTo(current.date) > 0) {

                activity[j + 1] = activity[j];
                j--;
            }

            activity[j + 1] = current;
        }

        PracticeCountDay[] practiceCounts =
                new PracticeCountDay[activityCount];

        PerformanceDay[] scoredDays =
                new PerformanceDay[activityCount];

        int scoredDayCount = 0;

        for (int i = 0; i < activityCount; i++) {

            DailyPractice day = activity[i];

            practiceCounts[i] = new PracticeCountDay(
                    day.date,
                    day.speechCount,
                    day.interviewCount
            );

            Double speechScore = day.speechScoreCount == 0
                    ? null
                    : Math.round(
                            day.speechScoreTotal / day.speechScoreCount * 10.0
                    ) / 10.0;

            Double interviewScore = day.interviewScoreCount == 0
                    ? null
                    : Math.round(
                            day.interviewScoreTotal / day.interviewScoreCount * 10.0
                    ) / 10.0;

            if (speechScore != null || interviewScore != null) {

                scoredDays[scoredDayCount] = new PerformanceDay(
                        day.date,
                        speechScore,
                        interviewScore
                );

                scoredDayCount++;
            }
        }

        PerformanceDay[] compactScoredDays =
                new PerformanceDay[scoredDayCount];

        for (int i = 0; i < scoredDayCount; i++) {
            compactScoredDays[i] = scoredDays[i];
        }

        return new ApiResponse(
                true,
                "Performance loaded.",
                new PerformanceView(
                        weekStart.toString(),
                        compactScoredDays,
                        today.toString(),
                        practiceCounts
                )
        );
    }

    public record PerformanceView(
            String weekStart,
            PerformanceDay[] scoredDays,
            String throughDate,
            PracticeCountDay[] practiceCounts) {}

    public record PerformanceDay(
            String date,
            Double speechScore,
            Double interviewScore) {}

    public record PracticeCountDay(
            String date,
            int speechCount,
            int interviewCount) {}

    private static final class DailyPractice {

        private final String date;

        private int speechCount;
        private int interviewCount;

        private double speechScoreTotal;
        private int speechScoreCount;

        private double interviewScoreTotal;
        private int interviewScoreCount;

        private DailyPractice(String date) {
            this.date = date;
        }
    }

    private record SpeechPracticeStats(
            int count,
            int currentCount,
            int previousCount,
            Double average,
            Double currentAverage,
            Double previousAverage) {}

    private static Double percentChange(
            Double current,
            Double previous) {

        if (current == null || previous == null || previous <= 0) {
            return null;
        }

        return (current - previous) / previous * 100;
    }

    // =========================
    // SUBMIT INTERVIEW
    // =========================

    @PostMapping("/submit")
    public ApiResponse submit(
            @RequestBody SubmitRequest request,
            HttpServletRequest httpRequest) {

        String studentId = requireStudentId(httpRequest);

        if (!interviewManager.isValidCategory(request.category)) {
            return new ApiResponse(
                    false,
                    "Invalid interview category.",
                    null
            );
        }

        if (request.answers == null || request.answers.length != 5) {
            return new ApiResponse(
                    false,
                    "Five answers are required.",
                    null
            );
        }

        String difficulty = request.difficulty == null
                ? "medium"
                : request.difficulty;

        if (!isValidDifficulty(difficulty)) {
            return new ApiResponse(
                    false,
                    "Invalid interview difficulty.",
                    null
            );
        }

        for (String answer : request.answers) {

            if (answer == null
                    || answer.isBlank()
                    || answer.length() > 4000) {

                return new ApiResponse(
                        false,
                        "Answer all five questions. Each answer must be 4,000 characters or fewer.",
                        null
                );
            }
        }

        String[] questions = request.questions;

        if (questions == null) {
            questions = interviewManager.getQuestions(request.category);
        }

        if (questions == null
                || questions.length != request.answers.length) {

            return new ApiResponse(
                    false,
                    "The questions for this interview are no longer available. Start a new interview.",
                    null
            );
        }

        for (String question : questions) {

            if (question == null || question.isBlank()) {

                return new ApiResponse(
                        false,
                        "The questions for this interview are incomplete. Start a new interview.",
                        null
                );
            }
        }

        ApiResponse review = speechAnalysis.reviewInterview(
                request.category,
                questions,
                request.answers
        );

        if (!review.success) {
            return review;
        }

        InterviewSession session = interviewManager.saveSession(
                studentId,
                request.category,
                difficulty,
                (JsonNode) review.data,
                LocalDateTime.now(reportingZone)
        );

        return new ApiResponse(
                true,
                "Interview submitted successfully.",
                new ResultView(session)
        );
    }

    private static boolean isValidDifficulty(String difficulty) {

        return "easy".equals(difficulty)
                || "medium".equals(difficulty)
                || "hard".equals(difficulty);
    }

    // =========================
    // INTERVIEW HISTORY
    // =========================

    @GetMapping("/history")
    public ApiResponse history(HttpServletRequest request) {

        String studentId = requireStudentId(request);

        InterviewSession[] sessions =
                interviewManager.getSessionsForStudent(studentId);

        HistoryView[] result = new HistoryView[sessions.length];

        for (int i = 0; i < sessions.length; i++) {
            result[i] = new HistoryView(sessions[i]);
        }

        return new ApiResponse(true, "History loaded.", result);
    }

    // =========================
    // ACTIVITY
    // =========================

    @GetMapping("/activity")
    public ApiResponse activity(
            @RequestParam(defaultValue = "false") boolean recent,
            HttpServletRequest request) {

        String studentId = requireStudentId(request);

        String query = """
                SELECT id, kind, practice_type, activity_date, status,
                    CASE WHEN raw_score BETWEEN 0 AND 100 THEN raw_score END AS score
                FROM (
                    SELECT practice_id AS id, 'speech' AS kind, `type` AS practice_type,
                        CAST(created_at AS CHAR(19) CHARACTER SET utf8mb4) COLLATE utf8mb4_unicode_ci AS activity_date,
                        'Completed' AS status, overall_score AS raw_score
                    FROM speech_practices WHERE student_id = ?
                    UNION ALL
                    SELECT session_id, 'interview', category, completed_at, status, total_score
                    FROM interview_sessions WHERE student_id = ?
                ) AS practice_activity
                """;

        if (recent) {
            query += "WHERE status = 'Completed' ";
        }

        query += "ORDER BY activity_date DESC, kind, id DESC";

        if (recent) {
            query += " LIMIT 3";
        }

        List<PracticeActivity> entries = database.query(
                query,
                (row, index) -> new PracticeActivity(
                        row.getInt("id"),
                        row.getString("kind"),
                        row.getString("practice_type"),
                        row.getString("activity_date"),
                        row.getString("status"),
                        row.getObject("score", Double.class)
                ),
                studentId,
                studentId
        );

        return new ApiResponse(true, "Activity loaded.", entries);
    }

    // =========================
    // DELETE ACTIVITY
    // =========================

    @DeleteMapping("/activity/{kind}/{id}")
    public ApiResponse deleteActivity(
            @PathVariable String kind,
            @PathVariable int id,
            HttpServletRequest request) {

        String studentId = requireStudentId(request);

        int deleted = switch (kind) {

            case "speech" -> database.update(
                    "DELETE FROM speech_practices WHERE practice_id = ? AND student_id = ?",
                    id,
                    studentId
            );

            case "interview" -> database.update(
                    "DELETE FROM interview_sessions WHERE session_id = ? AND student_id = ?",
                    id,
                    studentId
            );

            default -> 0;
        };

        return deleted > 0
                ? new ApiResponse(true, "Practice deleted.", null)
                : new ApiResponse(false, "Practice not found.", null);
    }

    public record PracticeActivity(
            int id,
            String kind,
            String type,
            String date,
            String status,
            Double score) {}

    // =========================
    // INTERVIEW RESULT
    // =========================

    @GetMapping("/result")
    public ApiResponse result(
            @RequestParam int sessionId,
            HttpServletRequest request) {

        String studentId = requireStudentId(request);

        InterviewSession session =
                interviewManager.findSession(sessionId, studentId);

        if (session == null) {
            return new ApiResponse(
                    false,
                    "Interview result not found.",
                    null
            );
        }

        return new ApiResponse(
                true,
                "Result loaded.",
                new ResultView(session)
        );
    }

    // =========================
    // REQUEST / RESPONSE CLASSES
    // =========================

    public static class RegisterRequest {
        public String studentId, name, email, password;
    }

    public static class LoginRequest {
        public String studentId, password;
    }

    public static class UpdateProfileRequest {
        public String name;
        public String email;
    }

    public static class SubmitRequest {
        public String category, difficulty;
        public String[] questions;
        public String[] answers;
    }

    public static class ApiResponse {

        public boolean success;
        public String message;
        public Object data;

        public ApiResponse(
                boolean success,
                String message,
                Object data) {

            this.success = success;
            this.message = message;
            this.data = data;
        }
    }

    public static class StudentView {

        public String studentId, name, email;

        public StudentView(
                String id,
                String name,
                String email) {

            this.studentId = id;
            this.name = name;
            this.email = email;
        }
    }

    public static class DashboardView {

        public String name;
        public int totalInterviews;
        public int speechPractices;

        public Double speechAverage;
        public Double speechPracticeChange;
        public Double speechAverageChange;
        public Double interviewCountChange;
        public Double interviewAverageChange;
        public Double averageScore;

        public DashboardView(
                String name,
                int total,
                Double average) {

            this.name = name;
            this.totalInterviews = total;
            this.averageScore = average;
        }
    }

    public static class HistoryView {

        public int sessionId;
        public String category, date, status;
        public double totalScore;

        public HistoryView(InterviewSession s) {

            sessionId = s.getSessionId();
            category = s.getCategory();
            date = s.getDate();
            status = s.getStatus();
            totalScore = s.getTotalScore();
        }
    }

    public static class ResultView {

        public int sessionId;

        public String category, date, feedback;
        public String strengths, weaknesses, suggestions;
        public String evidence;

        public boolean aiReviewed;

        public double totalScore;
        public double[] scores;

        public ResultView(InterviewSession s) {

            sessionId = s.getSessionId();
            category = s.getCategory();
            date = s.getDate();

            feedback = s.getFeedback();
            strengths = s.getStrengths();
            weaknesses = s.getWeaknesses();
            suggestions = s.getSuggestions();

            totalScore = s.getTotalScore();
            scores = s.getScores();

            evidence = s.getEvidence();
            aiReviewed = s.isAiReviewed();
        }
    }

    // Profile picture data class
    public static class ProfilePicture {

        public byte[] image;
        public String type;

        public ProfilePicture(byte[] image, String type) {
            this.image = image;
            this.type = type;
        }
    }
}
