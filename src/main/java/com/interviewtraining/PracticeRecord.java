package com.interviewtraining;

public abstract class PracticeRecord {
    private final int id;
    private final String studentId;
    private final String kind;
    private final String type;
    private final String date;
    private final String status;
    private final Double score;

    protected PracticeRecord(int id, String studentId, String kind, String type, String date, String status,
                             Double score) {
        this.id = id;
        this.studentId = studentId;
        this.kind = kind;
        this.type = type;
        this.date = date;
        this.status = status;
        this.score = score;
    }

    public abstract String getLabel();

    public abstract PracticeRecord withId(int id);

    public int getId() { return id; }
    public String getStudentId() { return studentId; }
    public String getKind() { return kind; }
    public String getType() { return type; }
    public String getDate() { return date; }
    public String getStatus() { return status; }
    public Double getScore() { return score; }

    public double[] getAssessmentScores() { return null; }
    public boolean isAiReviewed() { return false; }
}
