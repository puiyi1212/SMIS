package com.interviewtraining;

public class Evaluation {
    // Score order: relevance, communication, confidence proxy, content quality, grammar.
    // These are transcript-based estimates, not measurements of real speaking ability.
    public double[] evaluate(String[] answers, String category) {
        double[] scores = new double[5];
        double relevanceTotal = 0;
        double communicationTotal = 0;
        double confidenceTotal = 0;
        double contentTotal = 0;
        double grammarTotal = 0;

        String[] keywords = getKeywords(category);

        for (int i = 0; i < answers.length; i++) {
            String answer = answers[i] == null ? "" : answers[i].trim();
            String lower = answer.toLowerCase();
            int words = countWords(answer);

            if (words == 0) {
                continue;
            }

            int keywordMatches = 0;
            for (int k = 0; k < keywords.length; k++) {
                if (lower.contains(keywords[k])) {
                    keywordMatches++;
                }
            }

            double relevance = 40 + keywordMatches * 12;
            if (relevance > 100) relevance = 100;

            double communication = 35;
            if (words >= 20) communication += 20;
            if (words >= 50) communication += 20;
            if (containsSentenceEnding(answer)) communication += 15;
            if (words >= 10 && words <= 180) communication += 10;
            if (communication > 100) communication = 100;

            // "Confidence" is only a text-structure proxy; actual confidence cannot
            // be reliably determined from a transcript.
            double confidence = 45;
            if (words >= 25) confidence += 20;
            if (containsAny(lower, "I believe", "I can", "I am confident", "I would")) confidence += 20;
            if (countOccurrences(answer, "!") == 0) confidence += 5;
            if (confidence > 100) confidence = 100;

            double content = 30;
            if (words >= 30) content += 20;
            if (words >= 60) content += 15;
            if (containsAny(lower, "for example", "for instance", "such as", "because")) content += 20;
            if (containsAny(lower, "result", "learned", "achieved", "improved")) content += 15;
            if (content > 100) content = 100;

            double grammar = 45;
            if (Character.isUpperCase(answer.charAt(0))) grammar += 15;
            if (containsSentenceEnding(answer)) grammar += 15;
            if (!answer.contains("  ")) grammar += 10;
            if (words >= 5) grammar += 10;
            if (countOccurrences(answer, "??") == 0 && countOccurrences(answer, "!!") == 0) grammar += 5;
            if (grammar > 100) grammar = 100;

            relevanceTotal += relevance;
            communicationTotal += communication;
            confidenceTotal += confidence;
            contentTotal += content;
            grammarTotal += grammar;
        }

        int answered = 0;
        for (int i = 0; i < answers.length; i++) {
            if (answers[i] != null && !answers[i].trim().isEmpty()) answered++;
        }
        if (answered > 0) {
            scores[0] = relevanceTotal / answered;
            scores[1] = communicationTotal / answered;
            scores[2] = confidenceTotal / answered;
            scores[3] = contentTotal / answered;
            scores[4] = grammarTotal / answered;
        }
        return scores;
    }

    public double calculateTotalScore(double[] scores) {
        return scores[0] * 0.25 + scores[1] * 0.20 + scores[2] * 0.15
                + scores[3] * 0.25 + scores[4] * 0.15;
    }

    private int countWords(String text) {
        if (text == null || text.trim().isEmpty()) return 0;
        return text.trim().split("\\s+").length;
    }

    private boolean containsSentenceEnding(String text) {
        return text.endsWith(".") || text.endsWith("!") || text.endsWith("?");
    }

    private boolean containsAny(String text, String a, String b, String c, String d) {
        return text.contains(a) || text.contains(b) || text.contains(c) || text.contains(d);
    }

    private int countOccurrences(String text, String target) {
        int count = 0;
        int index = 0;
        while ((index = text.indexOf(target, index)) != -1) {
            count++;
            index += target.length();
        }
        return count;
    }

    private String[] getKeywords(String category) {
        if ("Job Interview".equals(category)) {
            return new String[]{"team", "skill", "experience", "work", "project", "strength", "company", "goal"};
        } else if ("University Admission Interview".equals(category)) {
            return new String[]{"university", "study", "course", "education", "interest", "goal", "learn", "academic"};
        } else if ("Scholarship Interview".equals(category)) {
            return new String[]{"scholarship", "achievement", "community", "leadership", "financial", "goal", "contribute"};
        } else if ("Internship Interview".equals(category)) {
            return new String[]{"internship", "experience", "learn", "skill", "project", "team", "industry"};
        }
        return new String[]{"experience", "goal", "learn", "interest", "skill", "example", "challenge"};
    }
}
