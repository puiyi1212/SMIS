package com.interviewtraining;

public final class SpeechPracticeRecord extends PracticeRecord {
    private final Double confidencePercent;
    private final Double paceWpm;
    private final Double durationSeconds;

    public SpeechPracticeRecord(int id, String studentId, String type, String date, String status, Double score,
                                Double confidencePercent, Double paceWpm, Double durationSeconds) {
        super(id, studentId, "speech", type, date, status, score);
        this.confidencePercent = confidencePercent;
        this.paceWpm = paceWpm;
        this.durationSeconds = durationSeconds;
    }

    @Override
    public String getLabel() {
        return "Speech Practice";
    }

    @Override
    public PracticeRecord withId(int id) {
        return new SpeechPracticeRecord(id, getStudentId(), getType(), getDate(), getStatus(), getScore(),
                confidencePercent, paceWpm, durationSeconds);
    }

    public Double getConfidencePercent() { return confidencePercent; }
    public Double getPaceWpm() { return paceWpm; }
    public Double getDurationSeconds() { return durationSeconds; }
}
