package com.interviewtraining;

public record InterviewAnswer(int answerId, int sessionId, Integer questionId, int questionIndex,
                              String questionText, String answerText) {}
