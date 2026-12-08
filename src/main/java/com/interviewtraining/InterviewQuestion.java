package com.interviewtraining;

public class InterviewQuestion {
    private int questionId;
    private String category;
    private String description;

    public InterviewQuestion(int questionId, String category, String description) {
        this.questionId = questionId;
        this.category = category;
        this.description = description;
    }

    public int getQuestionId() { return questionId; }
    public String getCategory() { return category; }
    public String getDescription() { return description; }
}
