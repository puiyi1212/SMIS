package com.interviewtraining;

public final class InterviewPracticeRecord extends PracticeRecord {
    private final double[] assessmentScores;
    private final boolean aiReviewed;

    public InterviewPracticeRecord(int id, String studentId, String type, String date, String status, Double score,
                                   double[] assessmentScores, boolean aiReviewed) {
        super(id, studentId, "interview", type, date, status, score);
        this.assessmentScores = assessmentScores;
        this.aiReviewed = aiReviewed;
    }

    @Override
    public String getLabel() {
        return "AI Interview";
    }

    @Override
    public PracticeRecord withId(int id) {
        return new InterviewPracticeRecord(id, getStudentId(), getType(), getDate(), getStatus(), getScore(),
                assessmentScores, aiReviewed);
    }

    @Override
    public double[] getAssessmentScores() {
        return assessmentScores;
    }

    @Override
    public boolean isAiReviewed() {
        return aiReviewed;
    }
}
