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
import org.springframework.transaction.annotation.Transactional;

@Service
public class InterviewManager {
    private static final String SESSION_SELECT = """
            SELECT session_id, student_id, category, scores, total_score, completed_at,
                   title, role_topic, notes, status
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

    @Transactional
    public InterviewSession saveSession(String studentId, String category, String difficulty,
                                        JsonNode review, LocalDateTime completedAt,
                                        String[] questions, String[] answers) {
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
                        (student_id, category, title, role_topic, notes, difficulty, status, scores, total_score, completed_at)
                    VALUES (?, ?, ?, '', '', ?, 'Completed', ?, ?, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            statement.setString(1, studentId);
            statement.setString(2, category);
            statement.setString(3, category);
            statement.setString(4, difficulty);
            statement.setString(5, review.toString());
            statement.setDouble(6, total);
            statement.setString(7, session.getDate());
            return statement;
        }, key);
        if (key.getKey() == null) {
            throw new IllegalStateException("The database did not return an interview session ID.");
        }
        session.setSessionId(key.getKey().intValue());
        session.setTitle(category);
        insertAnswers(session.getSessionId(), questions, answers);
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

    public InterviewSession createSession(String studentId, String category, String difficulty,
                                          String title, String roleTopic, String notes,
                                          LocalDateTime createdAt) {
        JsonNode draft = json.createObjectNode()
                .set("scores", json.createArrayNode());
        GeneratedKeyHolder key = new GeneratedKeyHolder();
        database.update(connection -> {
            var statement = connection.prepareStatement("""
                    INSERT INTO interview_sessions
                        (student_id, category, title, role_topic, notes, difficulty, status, scores, total_score, completed_at)
                    VALUES (?, ?, ?, ?, ?, ?, 'In Progress', ?, 0, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            statement.setString(1, studentId);
            statement.setString(2, category);
            statement.setString(3, title);
            statement.setString(4, roleTopic);
            statement.setString(5, notes);
            statement.setString(6, difficulty);
            statement.setString(7, draft.toString());
            statement.setString(8, createdAt.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")));
            return statement;
        }, key);
        if (key.getKey() == null) {
            throw new IllegalStateException("The database did not return an interview session ID.");
        }
        return findSession(key.getKey().intValue(), studentId);
    }

    public boolean updateSession(int sessionId, String studentId, String category, String difficulty,
                                String title, String roleTopic, String status, String notes) {
        int changed = database.update("""
                UPDATE interview_sessions SET category = ?, difficulty = ?, title = ?,
                    role_topic = ?, status = ?, notes = ?
                WHERE session_id = ? AND student_id = ?
                """, category, difficulty, title, roleTopic, status, notes, sessionId, studentId);
        return changed > 0 || findSession(sessionId, studentId) != null;
    }

    public boolean deleteSession(int sessionId, String studentId) {
        return database.update("DELETE FROM interview_sessions WHERE session_id = ? AND student_id = ?",
                sessionId, studentId) > 0;
    }

    public InterviewQuestion[] getQuestionsForStudent(String studentId, String category, String difficulty) {
        StringBuilder query = new StringBuilder("""
                SELECT question_id, category, difficulty, question_text FROM interview_questions
                WHERE student_id = ?
                """);
        if (category != null && !category.isBlank()) query.append(" AND category = ?");
        if (difficulty != null && !difficulty.isBlank()) query.append(" AND difficulty = ?");
        query.append(" ORDER BY question_id");
        Object[] parameters;
        if (category != null && !category.isBlank() && difficulty != null && !difficulty.isBlank()) {
            parameters = new Object[]{studentId, category, difficulty};
        } else if (category != null && !category.isBlank()) {
            parameters = new Object[]{studentId, category};
        } else if (difficulty != null && !difficulty.isBlank()) {
            parameters = new Object[]{studentId, difficulty};
        } else {
            parameters = new Object[]{studentId};
        }
        return database.query(query.toString(), rows -> {
            InterviewQuestion[] questions = new InterviewQuestion[8];
            int count = 0;
            while (rows.next()) {
                if (count == questions.length) questions = grow(questions);
                questions[count++] = new InterviewQuestion(rows.getInt("question_id"), rows.getString("category"),
                        rows.getString("difficulty"), rows.getString("question_text"));
            }
            return trim(questions, count);
        }, parameters);
    }

    public InterviewQuestion findQuestion(int questionId, String studentId) {
        return database.query("""
                SELECT question_id, category, difficulty, question_text FROM interview_questions
                WHERE question_id = ? AND student_id = ?
                """, rows -> rows.next() ? new InterviewQuestion(rows.getInt("question_id"),
                rows.getString("category"), rows.getString("difficulty"), rows.getString("question_text")) : null,
                questionId, studentId);
    }

    public int createQuestion(String studentId, String category, String difficulty, String text) {
        GeneratedKeyHolder key = new GeneratedKeyHolder();
        database.update(connection -> {
            var statement = connection.prepareStatement("""
                    INSERT INTO interview_questions (student_id, category, difficulty, question_text)
                    VALUES (?, ?, ?, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            statement.setString(1, studentId);
            statement.setString(2, category);
            statement.setString(3, difficulty);
            statement.setString(4, text);
            return statement;
        }, key);
        if (key.getKey() == null) throw new IllegalStateException("The database did not return a question ID.");
        return key.getKey().intValue();
    }

    public boolean updateQuestion(int questionId, String studentId, String category, String difficulty, String text) {
        int changed = database.update("""
                UPDATE interview_questions SET category = ?, difficulty = ?, question_text = ?
                WHERE question_id = ? AND student_id = ?
                """, category, difficulty, text, questionId, studentId);
        return changed > 0 || findQuestion(questionId, studentId) != null;
    }

    public boolean deleteQuestion(int questionId, String studentId) {
        return database.update("DELETE FROM interview_questions WHERE question_id = ? AND student_id = ?",
                questionId, studentId) > 0;
    }

    public InterviewAnswer[] getAnswers(int sessionId, String studentId, Integer questionId) {
        String query = """
                SELECT a.answer_id, a.session_id, a.question_id, a.question_index, a.question_text, a.answer_text
                FROM interview_answers a JOIN interview_sessions s ON s.session_id = a.session_id
                WHERE a.session_id = ? AND s.student_id = ?
                """ + (questionId == null ? "" : " AND a.question_id = ?")
                + " ORDER BY a.question_index, a.answer_id";
        return database.query(query, rows -> {
            InterviewAnswer[] answers = new InterviewAnswer[8];
            int count = 0;
            while (rows.next()) {
                if (count == answers.length) answers = grow(answers);
                int storedQuestionId = rows.getInt("question_id");
                Integer nullableQuestionId = rows.wasNull() ? null : storedQuestionId;
                answers[count++] = new InterviewAnswer(rows.getInt("answer_id"), rows.getInt("session_id"),
                        nullableQuestionId, rows.getInt("question_index"), rows.getString("question_text"),
                        rows.getString("answer_text"));
            }
            return trim(answers, count);
        }, questionId == null ? new Object[]{sessionId, studentId}
                : new Object[]{sessionId, studentId, questionId});
    }

    public InterviewAnswer findAnswer(int sessionId, int answerId, String studentId) {
        return database.query("""
                SELECT a.answer_id, a.session_id, a.question_id, a.question_index, a.question_text, a.answer_text
                FROM interview_answers a JOIN interview_sessions s ON s.session_id = a.session_id
                WHERE a.answer_id = ? AND a.session_id = ? AND s.student_id = ?
                """, rows -> {
            if (!rows.next()) return null;
            int storedQuestionId = rows.getInt("question_id");
            Integer questionId = rows.wasNull() ? null : storedQuestionId;
            return new InterviewAnswer(rows.getInt("answer_id"), rows.getInt("session_id"), questionId,
                    rows.getInt("question_index"), rows.getString("question_text"), rows.getString("answer_text"));
        }, answerId, sessionId, studentId);
    }

    public int createAnswer(int sessionId, String studentId, Integer questionId, int questionIndex,
                            String questionText, String answerText) {
        if (findSession(sessionId, studentId) == null) return 0;
        if (questionId != null && !ownsQuestion(questionId, studentId)) return -1;
        GeneratedKeyHolder key = new GeneratedKeyHolder();
        database.update(connection -> {
            var statement = connection.prepareStatement("""
                INSERT INTO interview_answers (session_id, question_id, question_index, question_text, answer_text)
                VALUES (?, ?, ?, ?, ?)
                """, Statement.RETURN_GENERATED_KEYS);
            statement.setInt(1, sessionId);
            if (questionId == null) statement.setNull(2, java.sql.Types.INTEGER);
            else statement.setInt(2, questionId);
            statement.setInt(3, questionIndex);
            statement.setString(4, questionText);
            statement.setString(5, answerText);
            return statement;
        }, key);
        if (key.getKey() == null) throw new IllegalStateException("The database did not return a saved answer ID.");
        return key.getKey().intValue();
    }

    public boolean updateAnswer(int answerId, int sessionId, String studentId, Integer questionId,
                                int questionIndex, String questionText, String answerText) {
        if (questionId != null && !ownsQuestion(questionId, studentId)) return false;
        int changed = database.update("""
                UPDATE interview_answers a JOIN interview_sessions s ON s.session_id = a.session_id
                SET a.question_id = ?, a.question_index = ?, a.question_text = ?, a.answer_text = ?
                WHERE a.answer_id = ? AND a.session_id = ? AND s.student_id = ?
                """, questionId, questionIndex, questionText, answerText, answerId, sessionId, studentId);
        return changed > 0 || findAnswer(sessionId, answerId, studentId) != null;
    }

    public boolean deleteAnswer(int answerId, int sessionId, String studentId) {
        return database.update("""
                DELETE a FROM interview_answers a JOIN interview_sessions s ON s.session_id = a.session_id
                WHERE a.answer_id = ? AND a.session_id = ? AND s.student_id = ?
                """, answerId, sessionId, studentId) > 0;
    }

    private boolean ownsQuestion(int questionId, String studentId) {
        Integer matches = database.queryForObject("""
                SELECT COUNT(*) FROM interview_questions WHERE question_id = ? AND student_id = ?
                """, Integer.class, questionId, studentId);
        return matches != null && matches == 1;
    }

    @Transactional
    public void replaceAnswers(int sessionId, String studentId, String[] questions, String[] answers) {
        if (findSession(sessionId, studentId) == null) {
            throw new IllegalArgumentException("Interview session was not found.");
        }
        database.update("DELETE FROM interview_answers WHERE session_id = ?", sessionId);
        insertAnswers(sessionId, questions, answers);
    }

    private void insertAnswers(int sessionId, String[] questions, String[] answers) {
        for (int i = 0; i < answers.length; i++) {
            database.update("""
                    INSERT INTO interview_answers
                        (session_id, question_index, question_text, answer_text)
                    VALUES (?, ?, ?, ?)
                    """, sessionId, i, questions[i], answers[i]);
        }
    }

    private static InterviewSession[] grow(InterviewSession[] source) {
        InterviewSession[] resized = new InterviewSession[source.length * 2];
        for (int i = 0; i < source.length; i++) resized[i] = source[i];
        return resized;
    }

    private static InterviewQuestion[] grow(InterviewQuestion[] source) {
        InterviewQuestion[] resized = new InterviewQuestion[source.length * 2];
        for (int i = 0; i < source.length; i++) resized[i] = source[i];
        return resized;
    }

    private static InterviewAnswer[] grow(InterviewAnswer[] source) {
        InterviewAnswer[] resized = new InterviewAnswer[source.length * 2];
        for (int i = 0; i < source.length; i++) resized[i] = source[i];
        return resized;
    }

    private static InterviewSession[] trim(InterviewSession[] source, int count) {
        InterviewSession[] result = new InterviewSession[count];
        for (int i = 0; i < count; i++) result[i] = source[i];
        return result;
    }

    private static InterviewQuestion[] trim(InterviewQuestion[] source, int count) {
        InterviewQuestion[] result = new InterviewQuestion[count];
        for (int i = 0; i < count; i++) result[i] = source[i];
        return result;
    }

    private static InterviewAnswer[] trim(InterviewAnswer[] source, int count) {
        InterviewAnswer[] result = new InterviewAnswer[count];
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
            throw new SQLException("Could not decode stored interview results", error);
        }

        InterviewSession session = new InterviewSession(row.getInt("session_id"), row.getString("student_id"),
                row.getString("category"), row.getString("completed_at"));
        session.setTitle(row.getString("title"));
        session.setRoleTopic(row.getString("role_topic"));
        session.setNotes(row.getString("notes"));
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
