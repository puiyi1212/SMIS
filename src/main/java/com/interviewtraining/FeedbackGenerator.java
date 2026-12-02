package com.interviewtraining;

public class FeedbackGenerator {
    public String generateOverallFeedback(double score) {
        if (score >= 80) return "Excellent";
        if (score >= 60) return "Good";
        if (score >= 40) return "Average";
        return "Needs Improvement";
    }

    public String generateStrengths(double[] scores) {
        String result = "";
        String[] names = {"Relevance", "Communication structure", "Confidence-language proxy",
                "Content quality", "Language and grammar"};
        for (int i = 0; i < scores.length; i++) {
            if (scores[i] >= 70) {
                if (!result.isEmpty()) result += "; ";
                result += names[i];
            }
        }
        return result.isEmpty() ? "Keep practising to develop stronger answers." : result;
    }

    public String generateWeaknesses(double[] scores) {
        String result = "";
        String[] names = {"Relevance", "Communication structure", "Confidence-language proxy",
                "Content quality", "Language and grammar"};
        for (int i = 0; i < scores.length; i++) {
            if (scores[i] < 60) {
                if (!result.isEmpty()) result += "; ";
                result += names[i];
            }
        }
        return result.isEmpty() ? "No major low-scoring area was detected." : result;
    }

    public String generateSuggestions(double[] scores) {
        String result = "";
        if (scores[0] < 60) result += "Answer the exact question and use relevant examples. ";
        if (scores[1] < 60) result += "Organise answers with a clear beginning, middle and ending. ";
        if (scores[2] < 60) result += "Practise speaking clearly and use specific, positive wording. ";
        if (scores[3] < 60) result += "Add a real example and explain your actions and results. ";
        if (scores[4] < 60) result += "Check sentence structure, spelling and punctuation. ";
        if (result.isEmpty()) result = "Continue practising and add specific examples to make your answers memorable.";
        return result;
    }
}
