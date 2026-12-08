package com.interviewtraining;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public class InterviewSession extends PracticeRecord {
    private int sessionId;
    private String studentId;
    private String category;
    private String title;
    private String roleTopic;
    private String notes;
    private double[] scores;
    private double totalScore;
    private String feedback;
    private String strengths;
    private String weaknesses;
    private String suggestions;
    private String date;
    private String status;
    private String evidence;
    private boolean aiReviewed;
    private String difficulty;
    private JsonNode comparison;

    InterviewSession(int sessionId, String studentId, String category, LocalDateTime completedAt) {
        this(sessionId, studentId, category, completedAt.format(DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm")));
    }

    InterviewSession(int sessionId, String studentId, String category, String date) {
        super(sessionId, studentId, LocalDateTime.parse(date,
                DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm")));
        this.sessionId = sessionId;
        this.studentId = studentId;
        this.category = category;
        this.title = category;
        this.roleTopic = "";
        this.notes = "";
        this.difficulty = "medium";
        this.scores = new double[5];
        this.date = date;
        this.status = "Completed";
    }

    public int getSessionId() { return sessionId; }
    void setSessionId(int sessionId) { this.sessionId = sessionId; }
    public String getStudentId() { return studentId; }
    public String getCategory() { return category; }
    public String getTitle() { return title; }
    public String getRoleTopic() { return roleTopic; }
    public String getNotes() { return notes; }
    public String getDifficulty() { return difficulty; }
    public double[] getScores() { return scores; }
    public void setScores(double[] scores) { this.scores = scores; }
    public double getTotalScore() { return totalScore; }
    @Override
    public double getOverallScore() { return totalScore; }
    public void setTotalScore(double totalScore) { this.totalScore = totalScore; }
    public String getFeedback() { return feedback; }
    public void setFeedback(String feedback) { this.feedback = feedback; }
    public String getStrengths() { return strengths; }
    public void setStrengths(String strengths) { this.strengths = strengths; }
    public String getWeaknesses() { return weaknesses; }
    public void setWeaknesses(String weaknesses) { this.weaknesses = weaknesses; }
    public String getSuggestions() { return suggestions; }
    public void setSuggestions(String suggestions) { this.suggestions = suggestions; }
    public String getDate() { return date; }
    void setTitle(String title) { this.title = title; }
    void setRoleTopic(String roleTopic) { this.roleTopic = roleTopic; }
    void setNotes(String notes) { this.notes = notes; }
    void setStatus(String status) { this.status = status; }
    void setDifficulty(String difficulty) { this.difficulty = difficulty; }
    public String getEvidence() { return evidence; }
    JsonNode getComparison() { return comparison; }
    void setComparison(JsonNode comparison) { this.comparison = comparison; }
    public boolean isAiReviewed() { return aiReviewed; }
    void setAiReview(String evidence) { this.evidence = evidence; this.aiReviewed = true; }
    public String getStatus() { return status; }
}
