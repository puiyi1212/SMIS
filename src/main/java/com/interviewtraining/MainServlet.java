
package com.interviewtraining;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.nio.ByteBuffer;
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

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;

@RestController
@RequestMapping("/api")
public class MainServlet {

    private final StudentManager studentManager;
    private final InterviewManager interviewManager;
    private final SpeechAnalysis speechAnalysis;
    private final JdbcTemplate database;
    private final ObjectMapper json;
    private final ZoneId reportingZone;

    private static final String STUDENT_ID = "studentId";
    private static final int MAX_COVER_BYTES = 5 * 1024 * 1024;

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ApiResponse> handleAuthentication(AuthenticationException error) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(new ApiResponse(false, error.getMessage(), null));
    }

    @ExceptionHandler(NotFoundException.class)
    public ResponseEntity<ApiResponse> handleNotFound(NotFoundException error) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ApiResponse(false, error.getMessage(), null));
    }

    @ExceptionHandler(ValidationException.class)
    public ResponseEntity<ApiResponse> handleValidation(ValidationException error) {
        return ResponseEntity.badRequest().body(new ApiResponse(false, error.getMessage(), null));
    }

    @ExceptionHandler(StorageException.class)
    public ResponseEntity<ApiResponse> handleStorage(StorageException error) {
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ApiResponse(false, error.getMessage(), null));
    }

    public MainServlet(
            StudentManager studentManager,
            InterviewManager interviewManager,
            SpeechAnalysis speechAnalysis,
            JdbcTemplate database,
            ObjectMapper json,
            @Value("${smis.reporting-zone:Asia/Kuala_Lumpur}") String reportingZone) {

        this.studentManager = studentManager;
        this.interviewManager = interviewManager;
        this.speechAnalysis = speechAnalysis;
        this.database = database;
        this.json = json;
        this.reportingZone = ZoneId.of(reportingZone);
    }

    // =========================
    // REGISTRATION
    // =========================

    @PostMapping("/register")
    public ApiResponse register(@RequestBody RegisterRequest request) {

        studentManager.registerStudent(
                request.studentId,
                request.name,
                request.email,
                request.password
        );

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
            throw new AuthenticationException("Incorrect Student ID or password.");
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
            throw new AuthenticationException("Please log in.");
        }

        return studentId;
    }

    // =========================
    // READ USER PROFILE
    // =========================

    @GetMapping("/profile")
    public ApiResponse getProfile(HttpServletRequest request) {
        ProfileView profile = readProfile(requireStudentId(request));
        if (profile == null) {
            throw new NotFoundException("Student not found.");
        }
        return new ApiResponse(true, "Profile loaded.", profile);
    }

    private ProfileView readProfile(String studentId) {
        return database.query("""
                SELECT student_id, name, email, profile_bio FROM students WHERE student_id = ?
                """, rows -> rows.next()
                ? new ProfileView(rows.getString("student_id"), rows.getString("name"),
                        rows.getString("email"), rows.getString("profile_bio"))
                : null, studentId);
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

            throw new ValidationException("Name and email cannot be empty.");
        }

        String name = request.name.trim();
        String email = request.email.trim();

        if (name.length() > 200 || email.length() > 254
                || !email.contains("@")) {

            throw new ValidationException("Please enter a valid name and email.");
        }

        String bio = request.bio == null ? null : request.bio.strip();
        if (bio != null && bio.length() > 140) {
            throw new ValidationException("Keep your bio to 140 characters or fewer.");
        }

        try {
            database.update("""
                    UPDATE students SET name = ?, email = ?, profile_bio = COALESCE(?, profile_bio)
                    WHERE student_id = ?
                    """, name, email, bio, studentId);

            ProfileView profile = readProfile(studentId);
            if (profile == null) {
                throw new NotFoundException("Student not found.");
            }

            return new ApiResponse(true, "Profile updated successfully.", profile);
        } catch (DuplicateKeyException e) {

            throw new ValidationException("This email address is already registered.");
        }
    }

    @PutMapping("/profile/password")
    public ApiResponse changePassword(@RequestBody ChangePasswordRequest request, HttpServletRequest httpRequest) {
        studentManager.changePassword(requireStudentId(httpRequest), request.currentPassword,
                request.newPassword, request.confirmPassword);
        return new ApiResponse(true, "Password updated successfully.", null);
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
            throw new ValidationException("Please select a picture.");
        }

        if (picture.getContentType() == null
                || !picture.getContentType().startsWith("image/")) {

            throw new ValidationException("Please select a valid image.");
        }

        if (picture.getSize() > 5 * 1024 * 1024) {
            throw new ValidationException("Image must be smaller than 5MB.");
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

            throw new StorageException("Failed to upload picture.", e);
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

    @GetMapping("/profile/cover")
    public ResponseEntity<byte[]> getProfileCover(HttpServletRequest request) {
        String studentId = requireStudentId(request);
        ProfilePicture cover = database.query("""
                SELECT profile_cover, profile_cover_type
                FROM students
                WHERE student_id = ? AND (profile_cover IS NOT NULL OR profile_cover_removed)
                """, rows -> rows.next()
                ? new ProfilePicture(rows.getBytes("profile_cover"), rows.getString("profile_cover_type"))
                : null, studentId);

        if (cover == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).cacheControl(CacheControl.noStore()).build();
        }
        if (cover.image == null) {
            return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
        }

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore().cachePrivate())
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.parseMediaType(cover.type))
                .body(cover.image);
    }

    @PostMapping(value = "/profile/cover", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse uploadProfileCover(@RequestParam("cover") MultipartFile cover, HttpServletRequest request) {
        String studentId = requireStudentId(request);
        if (cover.isEmpty() || cover.getSize() > MAX_COVER_BYTES) {
            throw new ValidationException("Choose an image up to 5 MB.");
        }

        try {
            byte[] image = cover.getBytes();
            String type = cover.getContentType();
            if (!isSupportedCover(image, type)) {
                throw new ValidationException("Choose a JPEG, PNG, or WebP image.");
            }

            database.update("""
                    UPDATE students
                    SET profile_cover = ?, profile_cover_type = ?, profile_cover_removed = FALSE
                    WHERE student_id = ?
                    """, image, type, studentId);
            return new ApiResponse(true, "Cover updated.", null);
        } catch (IOException error) {
            throw new StorageException("Could not read the cover image.", error);
        }
    }

    private static boolean isSupportedCover(byte[] image, String type) {
        if (type == null || image.length < 12) {
            return false;
        }
        ByteBuffer signature = ByteBuffer.wrap(image);
        return switch (type) {
            case "image/jpeg" -> (signature.getInt(0) >>> 8) == 0xffd8ff;
            case "image/png" -> signature.getLong(0) == 0x89504e470d0a1a0aL;
            case "image/webp" -> signature.getInt(0) == 0x52494646 && signature.getInt(8) == 0x57454250;
            default -> false;
        };
    }

    @DeleteMapping("/profile/cover")
    public ApiResponse removeProfileCover(HttpServletRequest request) {
        String studentId = requireStudentId(request);
        database.update("""
                UPDATE students
                SET profile_cover = NULL, profile_cover_type = NULL, profile_cover_removed = TRUE
                WHERE student_id = ?
                """, studentId);
        return new ApiResponse(true, "Cover removed.", null);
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
            throw new NotFoundException("Account not found.");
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
            @RequestPart(required = false) int[] transcriptCuts,
            HttpServletRequest request) throws IOException {

        String studentId = requireStudentId(request);

        if (!Double.isFinite(durationSeconds)
                || durationSeconds < 0
                || durationSeconds > 86400) {

            throw new ValidationException("Invalid recording duration.");
        }

        if (delivery != null && !delivery.isValid()) {
            throw new ValidationException("Invalid voice delivery measurements.");
        }

        String validationError = SpeechAnalysis.validatePractice(audio, type);

        if (validationError != null) {
            throw new ValidationException(validationError);
        }

        byte[] recording = audio.getBytes();
        String recordingHash = recordingHash(recording);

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
                        confidence_percent, pace_wpm, overall_score, recording_hash, created_at, recording, ai_feedback)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    studentId,
                    type,
                    SpeechAnalysis.audioFormat(audio),
                    durationSeconds,
                    review.path("confidencePercent").numberValue(),
                    review.path("paceWpm").numberValue(),
                    review.path("score").asInt(),
                    recordingHash,
                    LocalDateTime.now(reportingZone),
                    recording,
                    review.path("feedback").textValue()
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

        SavedSpeechPractice metrics = database.query("""
                SELECT overall_score, confidence_percent, pace_wpm, ai_feedback FROM speech_practices
                WHERE student_id = ? AND `type` = ? AND recording_hash = ?
                """,
                rows -> {

                    if (!rows.next()) {
                        return null;
                    }

                    return new SavedSpeechPractice(rows.getBigDecimal("overall_score"),
                            rows.getBigDecimal("confidence_percent"), rows.getBigDecimal("pace_wpm"),
                            SpeechAnalysis.speechFeedbackParagraph(rows.getString("ai_feedback")));
                },
                studentId,
                type,
                recordingHash
        );

        if (metrics == null) {
            return null;
        }

        Number savedConfidence = metrics.confidencePercent;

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

            metrics.confidencePercent = confidence;
            metrics.delivery = delivery;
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

    @GetMapping("/speech/feedback")
    public ResponseEntity<ApiResponse> speechFeedback(@RequestParam int practiceId, HttpServletRequest request) {
        String studentId = requireStudentId(request);
        SpeechFeedback feedback = database.query("""
                SELECT ai_feedback FROM speech_practices WHERE practice_id = ? AND student_id = ?
                """, row -> row.next() ? new SpeechFeedback(row.getString("ai_feedback")) : null,
                practiceId, studentId);
        if (feedback == null) return ResponseEntity.notFound().build();

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore().cachePrivate())
                .body(new ApiResponse(true, "Speech feedback loaded.", feedback));
    }

    public record SpeechFeedback(String feedback) {}

    @GetMapping("/speech/recording")
    public ResponseEntity<Resource> speechRecording(@RequestParam int practiceId, HttpServletRequest request) {
        String studentId = requireStudentId(request);
        return database.query("""
                SELECT audio_format, recording FROM speech_practices
                WHERE practice_id = ? AND student_id = ? AND recording IS NOT NULL
                """, row -> {
            if (!row.next()) return ResponseEntity.notFound().build();

            String format = row.getString("audio_format");
            String contentType = switch (format == null ? "" : format) {
                case "wav" -> "audio/wav";
                case "mp3", "mpeg", "mpga" -> "audio/mpeg";
                case "mp4", "m4a" -> "audio/mp4";
                case "ogg" -> "audio/ogg";
                case "flac" -> "audio/flac";
                case "webm" -> "audio/webm";
                default -> null;
            };
            if (contentType == null) return ResponseEntity.notFound().build();

            byte[] recording = row.getBytes("recording");
            if (recording.length == 0) return ResponseEntity.notFound().build();
            return ResponseEntity.ok()
                    .cacheControl(CacheControl.noStore().cachePrivate())
                    .contentType(MediaType.parseMediaType(contentType))
                    .header("X-Content-Type-Options", "nosniff")
                    .body(new ByteArrayResource(recording));
        }, practiceId, studentId);
    }

    // =========================
    // SPEECH TRANSCRIPT
    // =========================

    @PostMapping(value = "/speech/transcript", consumes = "multipart/form-data")
    public ApiResponse speechTranscript(
            @RequestParam MultipartFile audio,
            @RequestPart(required = false) MultipartFile transcriptAudio,
            @RequestPart(required = false) int[] transcriptCuts,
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

    private static DailyPractice[] grow(DailyPractice[] source) {
        DailyPractice[] resized = new DailyPractice[source.length * 2];
        for (int i = 0; i < source.length; i++) resized[i] = source[i];
        return resized;
    }

    private static DailyPractice[] trim(DailyPractice[] source, int count) {
        DailyPractice[] result = new DailyPractice[count];
        for (int i = 0; i < count; i++) result[i] = source[i];
        return result;
    }

    private static PracticeActivity[] grow(PracticeActivity[] source) {
        PracticeActivity[] resized = new PracticeActivity[source.length * 2];
        for (int i = 0; i < source.length; i++) resized[i] = source[i];
        return resized;
    }

    private static PracticeActivity[] trim(PracticeActivity[] source, int count) {
        PracticeActivity[] result = new PracticeActivity[count];
        for (int i = 0; i < count; i++) result[i] = source[i];
        return result;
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
    // GET QUESTIONS
    // =========================

    @GetMapping("/questions")
    public ApiResponse questions(
            @RequestParam String category,
            HttpServletRequest request) {

        requireStudentId(request);

        String[] questions = interviewManager.getQuestions(category);

        if (questions == null) {
            throw new ValidationException("Invalid interview category.");
        }

        return new ApiResponse(true, "Questions loaded.", questions);
    }

    @PostMapping("/question-bank")
    public ApiResponse questionBank(
            @RequestParam String category,
            @RequestParam String difficulty,
            HttpServletRequest request) {
        requireStudentId(request);
        if (!interviewManager.isValidCategory(category)) {
            throw new ValidationException("Choose a valid interview category.");
        }
        if (!isValidDifficulty(difficulty)) {
            throw new ValidationException("Choose a valid interview difficulty.");
        }
        return speechAnalysis.generateInterviewQuestions(category, difficulty);
    }

    @PostMapping("/interview/reply")
    public ApiResponse interviewReply(@RequestBody InterviewReplyRequest body, HttpServletRequest request) {
        requireStudentId(request);
        if (!interviewManager.isValidCategory(body.category) || !isValidDifficulty(body.difficulty)
                || body.question == null || body.question.isBlank() || body.question.length() > 4000
                || body.answer == null || body.answer.isBlank() || body.answer.length() > 4000
                || body.previousReply == null || body.previousReply.length() > 600) {
            throw new ValidationException("The interview turn is incomplete.");
        }
        return speechAnalysis.replyToInterview(body);
    }

    // =========================
    // DASHBOARD
    // =========================

    @GetMapping("/dashboard")
    public ApiResponse dashboard(HttpServletRequest request) {

        String studentId = requireStudentId(request);

        Student student = studentManager.findById(studentId);

        if (student == null) {
            throw new NotFoundException("Student not found. Please log in again.");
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

        DailyPractice[] activity = database.query("""
                SELECT practice_date,
                    COUNT(CASE WHEN kind = 'speech' THEN 1 END) AS speech_count,
                    COUNT(CASE WHEN kind = 'interview' THEN 1 END) AS interview_count,
                    ROUND(AVG(CASE WHEN kind = 'speech' AND score BETWEEN 0 AND 100
                        THEN score END), 1) AS speech_score,
                    ROUND(AVG(CASE WHEN kind = 'interview' AND score BETWEEN 0 AND 100
                        THEN score END), 1) AS interview_score
                FROM (
                    SELECT DATE(created_at) AS practice_date, 'speech' AS kind, overall_score AS score
                    FROM speech_practices
                    WHERE student_id = ? AND created_at >= ? AND created_at < ?
                    UNION ALL
                    SELECT DATE(completed_at), 'interview', total_score
                    FROM interview_sessions
                    WHERE student_id = ? AND status = 'Completed'
                      AND completed_at >= ? AND completed_at < ?
                ) AS practice_activity
                WHERE practice_date IS NOT NULL
                GROUP BY practice_date
                ORDER BY practice_date
                """,
                rows -> {
                    DailyPractice[] values = new DailyPractice[16];
                    int count = 0;
                    while (rows.next()) {
                        if (count == values.length) values = grow(values);
                        values[count++] = new DailyPractice(rows.getString("practice_date"),
                                rows.getInt("speech_count"), rows.getInt("interview_count"),
                                rows.getObject("speech_score", Double.class),
                                rows.getObject("interview_score", Double.class));
                    }
                    return trim(values, count);
                },
                studentId, from.toString(), until.toString(),
                studentId, from.toString(), until.toString()
        );

        PracticeCountDay[] practiceCounts = new PracticeCountDay[activity.length];
        PerformanceDay[] scoredDays = new PerformanceDay[activity.length];
        int scoredCount = 0;
        for (int i = 0; i < activity.length; i++) {
            DailyPractice day = activity[i];
            practiceCounts[i] = new PracticeCountDay(day.date(), day.speechCount(), day.interviewCount());
            if (day.speechScore() != null || day.interviewScore() != null) {
                scoredDays[scoredCount++] = new PerformanceDay(day.date(), day.speechScore(), day.interviewScore());
            }
        }
        PerformanceDay[] compactScoredDays = new PerformanceDay[scoredCount];
        for (int i = 0; i < scoredCount; i++) compactScoredDays[i] = scoredDays[i];
        scoredDays = compactScoredDays;

        return new ApiResponse(
                true,
                "Performance loaded.",
                new PerformanceView(
                        weekStart.toString(),
                        scoredDays,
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

    private record DailyPractice(
            String date,
            int speechCount,
            int interviewCount,
            Double speechScore,
            Double interviewScore) {}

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
            throw new ValidationException("Invalid interview category.");
        }

        if (request.answers == null || request.answers.length != 5) {
            throw new ValidationException("Five answers are required.");
        }

        if (request.durationSeconds != null && request.durationSeconds < 0) {
            throw new ValidationException("Invalid interview duration.");
        }

        String difficulty = request.difficulty == null
                ? "medium"
                : request.difficulty;

        if (!isValidDifficulty(difficulty)) {
            throw new ValidationException("Invalid interview difficulty.");
        }

        for (String answer : request.answers) {

            if (answer == null
                    || answer.isBlank()
                    || answer.length() > 4000) {

                throw new ValidationException("Answer all five questions. Each answer must be 4,000 characters or fewer.");
            }
        }

        String[] questions = request.questions;

        if (questions == null) {
            questions = interviewManager.getQuestions(request.category);
        }

        if (questions == null
                || questions.length != request.answers.length) {

            throw new ValidationException("The questions for this interview are no longer available. Start a new interview.");
        }

        for (String question : questions) {

            if (question == null || question.isBlank()) {

                throw new ValidationException("The questions for this interview are incomplete. Start a new interview.");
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

        var reviewData = (com.fasterxml.jackson.databind.node.ObjectNode) review.data;
        var comparison = reviewData.putObject("comparison");
        comparison.set("questions", json.valueToTree(questions));
        comparison.set("answers", json.valueToTree(request.answers));
        comparison.put("difficulty", difficulty);
        comparison.put("rubric", "interview-skills");
        comparison.set("questionScores", reviewData.remove("questionScores"));
        if (request.durationSeconds != null) {
            comparison.put("durationSeconds", request.durationSeconds);
        }

        InterviewSession session = interviewManager.saveSession(
                studentId,
                request.category,
                difficulty,
                reviewData,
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
                    CASE WHEN status = 'Completed' AND raw_score BETWEEN 0 AND 100 THEN raw_score END AS score,
                    confidence_percent, pace_wpm, duration_seconds, audio_format, has_recording, difficulty, review_scores
                FROM (
                    SELECT practice_id AS id, 'speech' AS kind, `type` AS practice_type,
                        CAST(created_at AS CHAR(19) CHARACTER SET utf8mb4) COLLATE utf8mb4_unicode_ci AS activity_date,
                        'Completed' AS status, overall_score AS raw_score,
                        confidence_percent, pace_wpm, duration_seconds, audio_format,
                        recording IS NOT NULL AND audio_format IS NOT NULL AS has_recording,
                        NULL AS difficulty, NULL AS review_scores
                    FROM speech_practices WHERE student_id = ?
                    UNION ALL
                    SELECT session_id, 'interview', category, completed_at, status, total_score,
                        NULL, NULL, NULL, NULL, FALSE, difficulty, scores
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

        PracticeActivity[] entries = database.query(
                query,
                rows -> {
                    PracticeActivity[] values = new PracticeActivity[16];
                    int count = 0;
                    while (rows.next()) {
                        if (count == values.length) values = grow(values);
                        JsonNode review = readActivityReview(rows.getString("review_scores"));
                        values[count++] = new PracticeActivity(
                                rows.getInt("id"),
                                rows.getString("kind"),
                                rows.getString("practice_type"),
                                rows.getString("activity_date"),
                                rows.getString("status"),
                                rows.getObject("score", Double.class),
                                rows.getObject("confidence_percent", Double.class),
                                rows.getObject("pace_wpm", Double.class),
                                rows.getObject("duration_seconds", Double.class),
                                rows.getString("audio_format"),
                                rows.getBoolean("has_recording"),
                                rows.getString("difficulty"),
                                review == null ? null : review.isArray() ? review : review.path("scores"),
                                review != null && review.isObject(),
                                review != null && ("interview-skills".equals(review.path("comparison").path("rubric").asText())
                                        || review.path("comparison").path("benchmarkScores").isArray())
                        );
                    }
                    return trim(values, count);
                },
                studentId,
                studentId
        );

        return new ApiResponse(true, "Activity loaded.", entries);
    }

    private JsonNode readActivityReview(String storedReview) {
        if (storedReview == null) return null;
        try {
            return json.readTree(storedReview);
        } catch (JsonProcessingException invalidReview) {
            return null;
        }
    }

    @PutMapping("/activity/{kind}/{id}")
    public ApiResponse updateActivity(
            @PathVariable String kind,
            @PathVariable int id,
            @RequestBody ActivityUpdate update,
            HttpServletRequest request) {

        String studentId = requireStudentId(request);
        LocalDateTime date;
        try {
            date = LocalDateTime.parse(update.date() == null ? "" : update.date());
        } catch (DateTimeParseException error) {
            throw new ValidationException("Enter a valid practice date and time.");
        }
        if (date.getYear() < 1000 || date.getYear() > 9999) {
            throw new ValidationException("Enter a valid practice date and time.");
        }

        int changed = switch (kind) {
            case "speech" -> database.update(
                    "UPDATE speech_practices SET created_at = ? "
                            + "WHERE practice_id = ? AND student_id = ?",
                    date, id, studentId
            );
            case "interview" -> database.update(
                    "UPDATE interview_sessions SET completed_at = ? "
                            + "WHERE session_id = ? AND student_id = ?",
                    date.format(DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm")),
                    id, studentId
            );
            default -> 0;
        };

        if (changed == 0) {
            throw new NotFoundException("Practice not found.");
        }
        return new ApiResponse(true, "Practice updated.", null);
    }

    public record ActivityUpdate(String date) {}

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

        if (deleted == 0) {
            throw new NotFoundException("Practice not found.");
        }
        return new ApiResponse(true, "Practice deleted.", null);
    }

    public record PracticeActivity(
            int id,
            String kind,
            String type,
            String date,
            String status,
            Double score,
            Double confidencePercent,
            Double paceWpm,
            Double durationSeconds,
            String audioFormat,
            boolean hasRecording,
            String difficulty,
            JsonNode assessmentScores,
            boolean aiReviewed,
            boolean battleRubric) {}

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
            throw new NotFoundException("Interview result not found.");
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
        public String bio;
    }

    public static class ChangePasswordRequest {
        public String currentPassword;
        public String newPassword;
        public String confirmPassword;
    }

    private record ProfileView(String studentId, String name, String email, String bio) {}

    public static class InterviewReplyRequest {
        public String category, difficulty, question, answer, previousReply;
        public boolean allowFollowUp = true;
    }

    public static class SubmitRequest {
        public String category, difficulty;
        public String[] questions;
        public String[] answers;
        public Long durationSeconds;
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

    public static class SavedSpeechPractice {
        public Number score;
        public Number confidencePercent;
        public Number paceWpm;
        public String feedback;
        @JsonInclude(JsonInclude.Include.NON_NULL)
        public SpeechDelivery delivery;

        SavedSpeechPractice(Number score, Number confidencePercent, Number paceWpm, String feedback) {
            this.score = score;
            this.confidencePercent = confidencePercent;
            this.paceWpm = paceWpm;
            this.feedback = feedback;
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
        public String category, date, status, difficulty;
        public double totalScore;

        public HistoryView(InterviewSession s) {

            sessionId = s.getSessionId();
            category = s.getCategory();
            date = s.getDate();
            status = s.getStatus();
            difficulty = s.getDifficulty();
            totalScore = s.getTotalScore();
        }
    }

    public static class ResultView {

        public int sessionId;

        public String category, date, feedback;
        public String strengths, weaknesses, suggestions;
        public String evidence;
        public JsonNode comparison;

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
            comparison = s.getComparison();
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
