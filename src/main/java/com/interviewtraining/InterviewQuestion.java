package com.interviewtraining;

public class InterviewQuestion {
    private int questionId;
    private String category;
    private String difficulty;
    private String description;

    public InterviewQuestion(int questionId, String category, String description) {
        this(questionId, category, "medium", description);
    }

    public InterviewQuestion(int questionId, String category, String difficulty, String description) {
        this.questionId = questionId;
        this.category = category;
        this.difficulty = difficulty;
        this.description = description;
    }

    public int getQuestionId() { return questionId; }
    public String getCategory() { return category; }
    public String getDifficulty() { return difficulty; }
    public String getDescription() { return description; }
}
