
package com.interviewtraining;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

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
import java.util.Arrays;
import java.util.Comparator;
import static com.interviewtraining.TextStore.*;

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
    private final TextStore store;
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
            TextStore store,
            ObjectMapper json,
            @Value("${smis.reporting-zone:Asia/Kuala_Lumpur}") String reportingZone) {

        this.studentManager = studentManager;
        this.interviewManager = interviewManager;
        this.speechAnalysis = speechAnalysis;
        this.store = store;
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
        Account account = store.account(studentId);
        return account == null ? null : profileView(account);
    }

    private static ProfileView profileView(Account account) {
        return new ProfileView(account.id(), account.name(), account.email(), account.bio());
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

        Account updated = store.updateAccount(studentId, account -> {
            requireEmailAvailable(store.snapshot().accounts(), email, account.id());
            return new Account(account.id(), name, email, account.hash(), bio == null ? account.bio() : bio,
                    account.picture(), account.pictureType(), account.cover(), account.coverType(), account.coverRemoved(), account.draft());
        });
        return new ApiResponse(true, "Profile updated successfully.", profileView(updated));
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

            byte[] bytes = picture.getBytes();
            store.updateAccount(studentId, account -> new Account(account.id(), account.name(), account.email(),
                    account.hash(), account.bio(), bytes, picture.getContentType(), account.cover(), account.coverType(),
                    account.coverRemoved(), account.draft()));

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

        Account account = store.account(studentId);
        if (account == null || account.picture() == null) {
            return ResponseEntity.notFound().build();
        }

        MediaType mediaType = MediaType.parseMediaType(
                account.pictureType() == null ? "image/jpeg" : account.pictureType()
        );

        return ResponseEntity.ok()
                .contentType(mediaType)
                .body(account.picture());
    }

    // =========================
    // DELETE PROFILE PICTURE
    // =========================

    @DeleteMapping("/profile/picture")
    public ApiResponse deleteProfilePicture(
            HttpServletRequest request) {

        String studentId = requireStudentId(request);

        store.updateAccount(studentId, account -> new Account(account.id(), account.name(), account.email(),
                account.hash(), account.bio(), null, null, account.cover(), account.coverType(), account.coverRemoved(), account.draft()));

        return new ApiResponse(
                true,
                "Profile picture removed.",
                null
        );
    }

    @GetMapping("/profile/cover")
    public ResponseEntity<byte[]> getProfileCover(HttpServletRequest request) {
        String studentId = requireStudentId(request);
        Account account = store.account(studentId);
        if (account == null || (account.cover() == null && !account.coverRemoved())) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).cacheControl(CacheControl.noStore()).build();
        }
        if (account.cover() == null) {
            return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
        }

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore().cachePrivate())
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.parseMediaType(account.coverType()))
                .body(account.cover());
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

            store.updateAccount(studentId, account -> new Account(account.id(), account.name(), account.email(),
                    account.hash(), account.bio(), account.picture(), account.pictureType(), image, type, false, account.draft()));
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
        store.updateAccount(studentId, account -> new Account(account.id(), account.name(), account.email(),
                account.hash(), account.bio(), account.picture(), account.pictureType(), null, null, true, account.draft()));
        return new ApiResponse(true, "Cover removed.", null);
    }

    // =========================
    // DELETE USER ACCOUNT
    // =========================

    @DeleteMapping("/profile")
    public ApiResponse deleteAccount(HttpServletRequest request) {

        String studentId = requireStudentId(request);

        store.update(state -> {
            int index = accountIndex(state.accounts(), studentId);
            if (index < 0) throw new NotFoundException("Account not found.");
            Speech[] speeches = new Speech[state.speeches().length];
            int speechCount = 0;
            for (Speech speech : state.speeches()) {
                if (!speech.studentId().equals(studentId)) speeches[speechCount++] = speech;
            }
            Interview[] interviews = new Interview[state.interviews().length];
            int interviewCount = 0;
            for (Interview interview : state.interviews()) {
                if (!interview.studentId().equals(studentId)) interviews[interviewCount++] = interview;
            }
            return new Snapshot(remove(state.accounts(), index), Arrays.copyOf(speeches, speechCount),
                    Arrays.copyOf(interviews, interviewCount), state.nextSpeech(), state.nextInterview());
        });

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

        Snapshot updated = store.update(state -> {
            if (accountIndex(state.accounts(), studentId) < 0) throw new NotFoundException("Student not found.");
            if (findSpeech(state.speeches(), studentId, type, recordingHash) >= 0) return state;
            Speech practice = new Speech(state.nextSpeech(), studentId, type, SpeechAnalysis.audioFormat(audio),
                    durationSeconds, number(review.path("confidencePercent")), number(review.path("paceWpm")),
                    (double) review.path("score").asInt(), recordingHash, LocalDateTime.now(reportingZone).withNano(0),
                    recording, review.path("feedback").textValue());
            return new Snapshot(state.accounts(), append(state.speeches(), practice), state.interviews(),
                    Math.incrementExact(state.nextSpeech()), state.nextInterview());
        });

        int index = findSpeech(updated.speeches(), studentId, type, recordingHash);
        if (updated.speeches()[index].recording() != recording) {
            saved = savedSpeechPractice(studentId, type, recordingHash, delivery);
            if (saved != null) return saved;
            throw new NotFoundException("Practice not found.");
        }
        return new ApiResponse(true, "Practice saved.", result.data);
    }

    private static Double number(JsonNode value) {
        return value.isNumber() ? value.doubleValue() : null;
    }

    private static int findSpeech(Speech[] speeches, String studentId, String type, String hash) {
        for (int i = 0; i < speeches.length; i++) {
            Speech speech = speeches[i];
            if (speech.studentId().equals(studentId) && speech.type().equals(type) && hash.equals(speech.hash())) {
                return i;
            }
        }
        return -1;
    }

    private ApiResponse savedSpeechPractice(String studentId, String type, String hash, SpeechDelivery delivery) {
        Snapshot updated = store.update(state -> {
            int index = findSpeech(state.speeches(), studentId, type, hash);
            if (index < 0) return state;
            Speech previous = state.speeches()[index];
            Double confidence = delivery == null ? null : delivery.confidencePercent();
            if (confidence == null || (previous.confidence() != null && !delivery.vocalStabilityFallback())) {
                confidence = previous.confidence();
            }
            LocalDateTime now = LocalDateTime.now(reportingZone).withNano(0);
            LocalDateTime date = now.isAfter(previous.date()) ? now : previous.date();
            Speech[] records = state.speeches().clone();
            records[index] = previous.withActivity(date, confidence);
            return new Snapshot(state.accounts(), records, state.interviews(), state.nextSpeech(), state.nextInterview());
        });
        int index = findSpeech(updated.speeches(), studentId, type, hash);
        if (index < 0) return null;
        Speech speech = updated.speeches()[index];
        SavedSpeechPractice metrics = new SavedSpeechPractice(speech.score(), speech.confidence(), speech.pace(),
                SpeechAnalysis.speechFeedbackParagraph(speech.feedback()));
        if (delivery != null && delivery.confidencePercent() != null
                && delivery.confidencePercent().equals(speech.confidence())) {
            metrics.delivery = delivery;
        }
        return new ApiResponse(true, "Practice already saved.", metrics);
    }

    private Speech speechPractice(String studentId, int practiceId) {
        for (Speech speech : store.snapshot().speeches()) {
            if (speech.id() == practiceId && speech.studentId().equals(studentId)) return speech;
        }
        return null;
    }

    @GetMapping("/speech/feedback")
    public ResponseEntity<ApiResponse> speechFeedback(@RequestParam int practiceId, HttpServletRequest request) {
        Speech speech = speechPractice(requireStudentId(request), practiceId);
        if (speech == null) return ResponseEntity.notFound().build();
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore().cachePrivate())
                .body(new ApiResponse(true, "Speech feedback loaded.", new SpeechFeedback(speech.feedback())));
    }

    public record SpeechFeedback(String feedback) {}

    @GetMapping("/speech/recording")
    public ResponseEntity<Resource> speechRecording(@RequestParam int practiceId, HttpServletRequest request) {
        Speech speech = speechPractice(requireStudentId(request), practiceId);
        if (speech == null || speech.recording() == null || speech.recording().length == 0 || speech.format() == null) {
            return ResponseEntity.notFound().build();
        }
        String contentType = switch (speech.format()) {
            case "wav" -> "audio/wav";
            case "mp3", "mpeg", "mpga" -> "audio/mpeg";
            case "mp4", "m4a" -> "audio/mp4";
            case "ogg" -> "audio/ogg";
            case "flac" -> "audio/flac";
            case "webm" -> "audio/webm";
            default -> null;
        };
        if (contentType == null) return ResponseEntity.notFound().build();
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore().cachePrivate())
                .contentType(MediaType.parseMediaType(contentType))
                .header("X-Content-Type-Options", "nosniff")
                .body(new ByteArrayResource(speech.recording()));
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

    // =========================
    // INTERVIEW QUESTIONS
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

        var speech = new PracticeStatistics.Periods(today);
        for (Speech practice : store.snapshot().speeches()) {
            if (practice.studentId().equals(studentId)) speech.add(practice.date().toLocalDate(), practice.score());
        }

        DashboardView view = new DashboardView(
                student.getName(),
                stats.count(),
                stats.averageScore()
        );

        view.speechPractices = speech.all.count();
        view.speechAverage = speech.all.average();

        view.speechPracticeChange = percentChange(
                (double) speech.current.count(),
                (double) speech.previous.count()
        );

        view.speechAverageChange = percentChange(
                speech.current.average(),
                speech.previous.average()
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

        Snapshot snapshot = store.snapshot();
        int days = (int) java.time.temporal.ChronoUnit.DAYS.between(from, until);
        PracticeCountDay[] practiceCounts = new PracticeCountDay[days];
        PerformanceDay[] scoredDays = new PerformanceDay[days];
        int dayCount = 0;
        int scoredCount = 0;
        for (LocalDate date = from; date.isBefore(until); date = date.plusDays(1)) {
            var speeches = new PracticeStatistics();
            var interviews = new PracticeStatistics();
            for (Speech practice : snapshot.speeches()) {
                if (practice.studentId().equals(studentId) && practice.date().toLocalDate().equals(date)) {
                    speeches.add(practice.score());
                }
            }
            for (Interview practice : snapshot.interviews()) {
                if (practice.studentId().equals(studentId) && "Completed".equals(practice.status())
                        && practice.date().toLocalDate().equals(date)) interviews.add(practice.score());
            }
            if (speeches.count() + interviews.count() > 0) {
                practiceCounts[dayCount++] = new PracticeCountDay(date.toString(), speeches.count(), interviews.count());
            }
            if (speeches.average() != null || interviews.average() != null) {
                scoredDays[scoredCount++] = new PerformanceDay(date.toString(),
                        roundScore(speeches.average()), roundScore(interviews.average()));
            }
        }

        return new ApiResponse(
                true,
                "Performance loaded.",
                new PerformanceView(
                        weekStart.toString(),
                        Arrays.copyOf(scoredDays, scoredCount),
                        today.toString(),
                        Arrays.copyOf(practiceCounts, dayCount)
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

    private static Double roundScore(Double value) {
        return value == null ? null : Math.round(value * 10) / 10.0;
    }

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

    @GetMapping("/interview/draft")
    public ApiResponse interviewDraft(HttpServletRequest request) {
        Account account = store.account(requireStudentId(request));
        if (account == null) throw new NotFoundException("Student not found.");
        return new ApiResponse(true, "Draft loaded.", account.draft());
    }

    @PutMapping("/interview/draft")
    public ApiResponse saveInterviewDraft(@RequestBody Draft draft, HttpServletRequest request) {
        String student = requireStudentId(request);
        DraftInterview interview = draft.interview();
        if (interview == null || !interviewManager.isValidCategory(interview.category())
                || !isValidDifficulty(interview.difficulty()) || interview.questions() == null
                || interview.questions().length != 5 || draft.answers() == null || draft.answers().length != 5
                || draft.questionIndex() < 0 || draft.questionIndex() >= 5
                || (draft.followUpsAsked() != null && draft.followUpsAsked().length != 5)
                || (draft.elapsedMs() != null && (!Double.isFinite(draft.elapsedMs()) || draft.elapsedMs() < 0))) {
            throw new ValidationException("Invalid interview draft.");
        }
        for (int i = 0; i < interview.questions().length; i++) {
            String question = interview.questions()[i];
            String answer = draft.answers()[i];
            if (question == null || question.isBlank() || question.length() > 4000
                    || answer == null || answer.length() > 4000) {
                throw new ValidationException("Invalid interview draft.");
            }
        }
        store.updateAccount(student, account -> account.withDraft(draft));
        return new ApiResponse(true, "Draft saved.", null);
    }

    @DeleteMapping("/interview/draft")
    public ApiResponse deleteInterviewDraft(HttpServletRequest request) {
        store.updateAccount(requireStudentId(request), account -> account.withDraft(null));
        return new ApiResponse(true, "Draft removed.", null);
    }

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

        Snapshot state = store.snapshot();
        PracticeActivity[] entries = new PracticeActivity[state.speeches().length + state.interviews().length];
        int count = 0;
        for (Speech speech : state.speeches()) {
            if (!speech.studentId().equals(studentId)) continue;
            entries[count++] = new PracticeActivity(speech.id(), "speech", speech.type(),
                    speech.date().format(DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss")), "Completed",
                    PracticeStatistics.valid(speech.score()) ? speech.score() : null, speech.confidence(), speech.pace(),
                    speech.duration(), speech.format(), speech.recording() != null && speech.format() != null,
                    null, null, false, false);
        }
        for (Interview interview : state.interviews()) {
            boolean completed = "Completed".equals(interview.status());
            if (!interview.studentId().equals(studentId) || (recent && !completed)) continue;
            JsonNode review = interview.review();
            entries[count++] = new PracticeActivity(interview.id(), "interview", interview.category(),
                    interview.date().format(DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm")), interview.status(),
                    completed && PracticeStatistics.valid(interview.score()) ? interview.score() : null,
                    null, null, null, null, false, interview.difficulty(),
                    review.isArray() ? review : review.path("scores"), review.isObject(),
                    "interview-skills".equals(review.path("comparison").path("rubric").asText())
                            || review.path("comparison").path("benchmarkScores").isArray());
        }
        Arrays.sort(entries, 0, count, Comparator.comparing(PracticeActivity::date).reversed()
                .thenComparing(PracticeActivity::kind)
                .thenComparing(Comparator.comparingInt(PracticeActivity::id).reversed()));
        return new ApiResponse(true, "Activity loaded.", Arrays.copyOf(entries, recent ? Math.min(count, 3) : count));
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

        store.update(state -> changeActivity(state, studentId, kind, id, date));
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

        store.update(state -> changeActivity(state, studentId, kind, id, null));
        return new ApiResponse(true, "Practice deleted.", null);
    }

    private static Snapshot changeActivity(Snapshot state, String student, String kind, int id, LocalDateTime date) {
        if ("speech".equals(kind)) {
            Speech[] records = state.speeches();
            for (int i = 0; i < records.length; i++) {
                Speech practice = records[i];
                if (practice.id() != id || !practice.studentId().equals(student)) continue;
                Speech[] changed = date == null ? remove(records, i) : records.clone();
                if (date != null) changed[i] = practice.withActivity(date.withNano(0), practice.confidence());
                return new Snapshot(state.accounts(), changed, state.interviews(), state.nextSpeech(), state.nextInterview());
            }
        }
        if ("interview".equals(kind)) {
            Interview[] records = state.interviews();
            for (int i = 0; i < records.length; i++) {
                Interview practice = records[i];
                if (practice.id() != id || !practice.studentId().equals(student)) continue;
                Interview[] changed = date == null ? remove(records, i) : records.clone();
                if (date != null) changed[i] = practice.withDate(date.withSecond(0).withNano(0));
                return new Snapshot(state.accounts(), state.speeches(), changed, state.nextSpeech(), state.nextInterview());
            }
        }
        throw new NotFoundException("Practice not found.");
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

}
