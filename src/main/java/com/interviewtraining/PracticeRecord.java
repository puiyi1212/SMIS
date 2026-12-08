package com.interviewtraining;

import java.time.LocalDateTime;

public abstract class PracticeRecord {
    private final int recordId;
    private final String studentId;
    private final LocalDateTime createdAt;

    protected PracticeRecord(int recordId, String studentId, LocalDateTime createdAt) {
        this.recordId = recordId;
        this.studentId = studentId;
        this.createdAt = createdAt;
    }

    public abstract double getOverallScore();

    public int getRecordId() {
        return recordId;
    }

    public String getStudentId() {
        return studentId;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}
