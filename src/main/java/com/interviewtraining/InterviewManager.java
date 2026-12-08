package com.interviewtraining;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;

@Service
public class InterviewManager {
    private static final String SESSION_SELECT = """
            SELECT session_id, student_id, category, scores, total_score, completed_at,
                   difficulty, status
            FROM interview_sessions
            """;
    private final JdbcTemplate database;
    private final ObjectMapper json;
    private final Evaluation evaluation = new Evaluation();
    private final FeedbackGenerator feedbackGenerator = new FeedbackGenerator();

    public InterviewManager(JdbcTemplate database, ObjectMapper json) {
        this.database = database;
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
        InterviewSession session = new InterviewSession(0, studentId, category, completedAt);
        double[] scores = json.convertValue(review.path("scores"), double[].class);
        double total = evaluation.calculateTotalScore(scores);
        session.setScores(scores);
        session.setTotalScore(total);
        session.setDifficulty(difficulty);
        applyAiFeedback(session, review);

        GeneratedKeyHolder key = new GeneratedKeyHolder();
        database.update(connection -> {
            var statement = connection.prepareStatement("""
                    INSERT INTO interview_sessions
                        (student_id, category, difficulty, status, scores, total_score, completed_at)
                    VALUES (?, ?, ?, 'Completed', ?, ?, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            statement.setString(1, studentId);
            statement.setString(2, category);
            statement.setString(3, difficulty);
            statement.setString(4, review.toString());
            statement.setDouble(5, total);
            statement.setString(6, session.getDate());
            return statement;
        }, key);
        if (key.getKey() == null) {
            throw new StorageException("The database did not return an interview session ID.");
        }
        session.setSessionId(key.getKey().intValue());
        return session;
    }

    public InterviewSession[] getSessionsForStudent(String studentId) {
        return database.query(SESSION_SELECT + "WHERE student_id = ? ORDER BY session_id",
                rows -> {
                    InterviewSession[] sessions = new InterviewSession[8];
                    int count = 0;
                    while (rows.next()) {
                        if (count == sessions.length) sessions = grow(sessions);
                        sessions[count++] = readSession(rows);
                    }
                    return trim(sessions, count);
                }, studentId);
    }

    private static InterviewSession[] grow(InterviewSession[] source) {
        InterviewSession[] resized = new InterviewSession[source.length * 2];
        for (int i = 0; i < source.length; i++) resized[i] = source[i];
        return resized;
    }

    private static InterviewSession[] trim(InterviewSession[] source, int count) {
        InterviewSession[] result = new InterviewSession[count];
        for (int i = 0; i < count; i++) result[i] = source[i];
        return result;
    }

    public SessionStats getSessionStats(String studentId, LocalDate today) {
        String previousStart = today.minusDays(13).toString();
        String currentStart = today.minusDays(6).toString();
        String nextDay = today.plusDays(1).toString();
        return database.queryForObject("""
                SELECT COUNT(*) AS session_count,
                    AVG(CASE WHEN total_score BETWEEN 0 AND 100 THEN total_score END) AS average_score,
                    COUNT(CASE WHEN completed_at >= ? AND completed_at < ? THEN 1 END) AS current_count,
                    COUNT(CASE WHEN completed_at >= ? AND completed_at < ? THEN 1 END) AS previous_count,
                    AVG(CASE WHEN completed_at >= ? AND completed_at < ?
                        AND total_score BETWEEN 0 AND 100 THEN total_score END) AS current_average,
                    AVG(CASE WHEN completed_at >= ? AND completed_at < ?
                        AND total_score BETWEEN 0 AND 100 THEN total_score END) AS previous_average
                FROM interview_sessions WHERE student_id = ? AND status = 'Completed'
                """, (row, index) -> new SessionStats(row.getInt("session_count"), row.getObject("average_score", Double.class),
                row.getInt("current_count"), row.getInt("previous_count"),
                row.getObject("current_average", Double.class), row.getObject("previous_average", Double.class)),
                currentStart, nextDay, previousStart, currentStart, currentStart, nextDay, previousStart, currentStart,
                studentId);
    }

    public InterviewSession findSession(int id, String studentId) {
        return database.query(SESSION_SELECT + "WHERE session_id = ? AND student_id = ?",
                rows -> rows.next() ? readSession(rows) : null, id, studentId);
    }

    private InterviewSession readSession(ResultSet row) throws SQLException {
        double[] scores;
        JsonNode stored;
        try {
            stored = json.readTree(row.getString("scores"));
            scores = json.treeToValue(stored.isArray() ? stored : stored.path("scores"), double[].class);
        } catch (JsonProcessingException error) {
            throw new StorageException("Could not decode stored interview results.", error);
        }

        InterviewSession session = new InterviewSession(row.getInt("session_id"), row.getString("student_id"),
                row.getString("category"), row.getString("completed_at"));
        session.setStatus(row.getString("status"));
        session.setDifficulty(row.getString("difficulty"));
        session.setScores(scores);
        session.setTotalScore(row.getDouble("total_score"));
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
