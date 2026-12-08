package com.interviewtraining;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import static com.interviewtraining.TextStore.*;
import org.springframework.stereotype.Service;

@Service
public class InterviewManager {
    private final TextStore store;
    private final ObjectMapper json;
    private final Evaluation evaluation = new Evaluation();
    private final FeedbackGenerator feedbackGenerator = new FeedbackGenerator();

    public InterviewManager(TextStore store, ObjectMapper json) {
        this.store = store;
        this.json = json;
    }

    public record InterviewCategory(String name, String description) {}

    private static final InterviewCategory[] CATEGORIES = {
            new InterviewCategory("Job Interview",
                    "Common hiring questions for part-time and full-time roles."),
            new InterviewCategory("Scholarship Interview",
                    "Make your case for funding with confident, concrete answers."),
            new InterviewCategory("University Admission",
                    "Admissions and programme selection interviews."),
            new InterviewCategory("Internship Interview",
                    "Showcase your potential while experience is still growing."),
            new InterviewCategory("Behavioral Interview",
                    "STAR-style stories about how you work, lead, and grow."),
            new InterviewCategory("Stress Interview",
                    "Rapid curveballs that test composure under pressure.")
    };

    private final String[][] questions = {
            {
                "Tell me about yourself.",
                "What are your greatest strengths?",
                "What is one weakness you are working to improve?",
                "Why are you interested in this position?",
                "Describe a project or task you completed successfully."
            },
            {
                "Why do you deserve this scholarship?",
                "Describe an achievement you are proud of.",
                "How have you contributed to your community?",
                "What are your academic and career goals?",
                "How would this scholarship help you achieve your goals?"
            }
    };

    public InterviewCategory[] getCategories() {
        return CATEGORIES.clone();
    }

    public boolean isValidCategory(String category) {
        if (category == null) return false;
        for (InterviewCategory entry : CATEGORIES) {
            if (entry.name().equals(category)) return true;
        }
        return false;
    }

    public String[] getQuestions(String category) {
        for (int i = 0; i < questions.length; i++) {
            if (CATEGORIES[i].name().equals(category)) {
                String[] copy = new String[questions[i].length];
                for (int j = 0; j < questions[i].length; j++) copy[j] = questions[i][j];
                return copy;
            }
        }
        return null;
    }

    public InterviewSession saveSession(String studentId, String category, String difficulty,
                                        JsonNode review, LocalDateTime completedAt) {
        double[] scores = json.convertValue(review.path("scores"), double[].class);
        double total = evaluation.calculateTotalScore(scores);
        TextStore.Snapshot saved = store.update(state -> {
            int owner = accountIndex(state.accounts(), studentId);
            if (owner < 0) throw new NotFoundException("Student not found.");
            Account[] accounts = state.accounts().clone();
            accounts[owner] = accounts[owner].withDraft(null);
            Interview interview = new Interview(state.nextInterview(), studentId, category, difficulty,
                    "Completed", review.deepCopy(), total, completedAt.withSecond(0).withNano(0));
            return new Snapshot(accounts, state.speeches(), append(state.interviews(), interview),
                    state.nextSpeech(), Math.incrementExact(state.nextInterview()));
        });
        return readSession(saved.interviews()[saved.interviews().length - 1]);
    }

    public InterviewSession[] getSessionsForStudent(String studentId) {
        Interview[] records = store.snapshot().interviews();
        InterviewSession[] sessions = new InterviewSession[records.length];
        int count = 0;
        for (Interview record : records) {
            if (record.studentId().equals(studentId)) sessions[count++] = readSession(record);
        }
        return Arrays.copyOf(sessions, count);
    }

    public SessionStats getSessionStats(String studentId, LocalDate today) {
        var stats = new PracticeStatistics.Periods(today);
        for (Interview record : store.snapshot().interviews()) {
            if (record.studentId().equals(studentId) && "Completed".equals(record.status())) {
                stats.add(record.date().toLocalDate(), record.score());
            }
        }
        return new SessionStats(stats.all.count(), stats.all.average(), stats.current.count(), stats.previous.count(),
                stats.current.average(), stats.previous.average());
    }

    public InterviewSession findSession(int id, String studentId) {
        for (Interview record : store.snapshot().interviews()) {
            if (record.id() == id && record.studentId().equals(studentId)) return readSession(record);
        }
        return null;
    }

    private InterviewSession readSession(Interview record) {
        JsonNode stored = record.review();
        double[] scores;
        try {
            scores = json.treeToValue(stored.isArray() ? stored : stored.path("scores"), double[].class);
            if (scores == null) throw new StorageException("Stored interview results have no scores.");
        } catch (JsonProcessingException error) {
            throw new StorageException("Could not decode stored interview results.", error);
        }
        InterviewSession session = new InterviewSession(record.id(), record.studentId(), record.category(), record.date());
        session.setStatus(record.status());
        session.setDifficulty(record.difficulty());
        session.setScores(scores);
        session.setTotalScore(record.score());
        if (stored.isArray()) populateFeedback(session);
        else applyAiFeedback(session, stored);
        return session;
    }

    private void applyAiFeedback(InterviewSession session, JsonNode review) {
        session.setAiReview(review.path("evidence").asText(""));
        session.setComparison(review.get("comparison"));
        session.setFeedback("Interview feedback");
        session.setStrengths(review.path("strengths").asText());
        session.setWeaknesses(review.path("weaknesses").asText());
        session.setSuggestions(review.path("suggestions").asText());
    }

    private void populateFeedback(InterviewSession session) {
        double[] scores = session.getScores();
        session.setFeedback(feedbackGenerator.generateOverallFeedback(session.getTotalScore()));
        session.setStrengths(feedbackGenerator.generateStrengths(scores));
        session.setWeaknesses(feedbackGenerator.generateWeaknesses(scores));
        session.setSuggestions(feedbackGenerator.generateSuggestions(scores));
    }

    public record SessionStats(int count, Double averageScore, int currentCount, int previousCount,
                               Double currentAverage, Double previousAverage) {}
}
