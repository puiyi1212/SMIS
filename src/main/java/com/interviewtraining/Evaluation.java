package com.interviewtraining;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

public class Evaluation {
    private static final Set<String> IGNORED_WORDS = Set.of(
            "a", "an", "and", "are", "as", "at", "be", "but", "by", "for",
            "from", "how", "i", "in", "is", "it", "me", "my", "of", "on",
            "or", "our", "the", "their", "they", "this", "to", "was", "we",
            "what", "when", "where", "which", "who", "why", "with", "you",
            "your"
    );

    public record EvaluationResult(
            double relevanceScore,
            double accuracyScore,
            boolean accuracyAssessed,
            double relevanceAccuracyScore,
            double structureCompletenessScore,
            double communicationScore,
            double languageClarityScore,
            Double audioConfidenceScore,
            boolean audioAssessed,
            double communicationConfidenceScore,
            double overallScore
    ) {}

    /**
     * Preserves the existing five-score API and score order:
     * relevance, communication, confidence, content quality, and grammar.
     */
    public double[] evaluate(String[] answers, String category) {
        return evaluate(answers, category, null, null);
    }

    /**
     * Evaluates answers against optional paired questions and audio metrics.
     * Supply one SpeechDelivery value per answer; null or invalid values are ignored.
     */
    public double[] evaluate(String[] answers, String category, String[] questions,
                             SpeechDelivery[] audioMetrics) {
        EvaluationResult result = evaluateDetailed(questions, answers, null, category, audioMetrics);
        double confidence = result.audioConfidenceScore() == null
                ? calculateTextConfidence(answers)
                : result.audioConfidenceScore();

        return new double[]{
                result.relevanceAccuracyScore(),
                result.communicationScore(),
                confidence,
                result.structureCompletenessScore(),
                result.languageClarityScore()
        };
    }

    /**
     * Scores relevance, reference-answer overlap, structure/completeness, and
     * communication. Accuracy is only assessed when reference answers are given;
     * that comparison is a text-overlap proxy, not a factuality check.
     */
    public EvaluationResult evaluateDetailed(String[] questions, String[] answers,
                                             String[] referenceAnswers, String category,
                                             SpeechDelivery[] audioMetrics) {
        int answerCount = Math.max(length(answers),
                Math.max(length(questions), length(referenceAnswers)));
        if (answerCount == 0) {
            return new EvaluationResult(0, 0, false, 0, 0, 0, 0,
                    null, false, 0, 0);
        }

        String[] categoryKeywords = getKeywords(category);
        double relevanceTotal = 0;
        double relevanceAccuracyTotal = 0;
        double structureTotal = 0;
        double communicationTotal = 0;
        double languageTotal = 0;
        double communicationConfidenceTotal = 0;
        double accuracyTotal = 0;
        double audioConfidenceTotal = 0;
        int accuracyCount = 0;
        int audioCount = 0;

        for (int i = 0; i < answerCount; i++) {
            String answer = at(answers, i).trim();
            String question = at(questions, i).trim();
            String reference = at(referenceAnswers, i).trim();
            if (answer.isEmpty()) {
                if (!reference.isEmpty()) accuracyCount++;
                continue;
            }

            double relevance = scoreRelevance(answer, question, categoryKeywords);
            double structure = scoreStructureCompleteness(answer);
            double communication = scoreCommunication(answer);
            double language = scoreLanguageClarity(answer);

            relevanceTotal += relevance;
            structureTotal += structure;
            communicationTotal += communication;
            languageTotal += language;

            if (!reference.isEmpty()) {
                double accuracy = scoreReferenceOverlap(answer, reference);
                accuracyTotal += accuracy;
                relevanceAccuracyTotal += relevance * 0.7 + accuracy * 0.3;
                accuracyCount++;
            } else {
                relevanceAccuracyTotal += relevance;
            }

            Double audioConfidence = audioConfidenceAt(audioMetrics, i);
            if (audioConfidence == null) {
                communicationConfidenceTotal += communication;
            } else {
                audioConfidenceTotal += audioConfidence;
                communicationConfidenceTotal += communication * 0.6 + audioConfidence * 0.4;
                audioCount++;
            }
        }

        double relevance = relevanceTotal / answerCount;
        double relevanceAccuracy = relevanceAccuracyTotal / answerCount;
        double structure = structureTotal / answerCount;
        double communication = communicationTotal / answerCount;
        double language = languageTotal / answerCount;
        double communicationConfidence = communicationConfidenceTotal / answerCount;
        double accuracy = accuracyCount == 0 ? 0 : accuracyTotal / accuracyCount;
        Double audioConfidence = audioCount == 0 ? null : audioConfidenceTotal / audioCount;

        double overall = relevanceAccuracy * 0.40
                + structure * 0.35
                + communicationConfidence * 0.25;

        return new EvaluationResult(
                relevance, accuracy, accuracyCount > 0, relevanceAccuracy,
                structure, communication, language, audioConfidence, audioCount > 0,
                communicationConfidence, overall);
    }

    /**
     * Retains the existing weights and safely handles null, short, or invalid arrays.
     */
    public double calculateTotalScore(double[] scores) {
        if (scores == null || scores.length < 5) return 0;

        double total = 0;
        double[] weights = {0.25, 0.20, 0.15, 0.25, 0.15};
        for (int i = 0; i < weights.length; i++) {
            if (Double.isFinite(scores[i])) {
                total += clamp(scores[i]) * weights[i];
            }
        }
        return total;
    }

    private double scoreRelevance(String answer, String question, String[] categoryKeywords) {
        Set<String> answerWords = words(answer);
        Set<String> targetWords = words(question);
        if (targetWords.isEmpty()) targetWords = words(String.join(" ", categoryKeywords));
        targetWords.removeAll(IGNORED_WORDS);
        if (answerWords.isEmpty() || targetWords.isEmpty()) return 0;

        int matches = 0;
        for (String word : targetWords) {
            if (answerWords.contains(word)) matches++;
        }
        return clamp(25 + 75.0 * matches / targetWords.size());
    }

    private double scoreReferenceOverlap(String answer, String reference) {
        Set<String> referenceWords = words(reference);
        referenceWords.removeAll(IGNORED_WORDS);
        if (referenceWords.isEmpty()) return 0;

        Set<String> answerWords = words(answer);
        int matches = 0;
        for (String word : referenceWords) {
            if (answerWords.contains(word)) matches++;
        }
        return clamp(100.0 * matches / referenceWords.size());
    }

    private double scoreStructureCompleteness(String answer) {
        int wordCount = countWords(answer);
        if (wordCount == 0) return 0;

        double score = 20;
        if (wordCount >= 15) score += 15;
        if (wordCount >= 35) score += 15;
        if (wordCount <= 150) score += 10;
        if (hasSentenceEnding(answer)) score += 10;
        if (countSentences(answer) >= 2) score += 10;
        if (containsAny(answer, "for example", "for instance", "such as")) score += 10;
        if (containsAny(answer, "because", "therefore", "as a result")) score += 10;
        if (containsAny(answer, "result", "learned", "achieved", "improved")) score += 10;
        return clamp(score);
    }

    private double scoreCommunication(String answer) {
        int wordCount = countWords(answer);
        if (wordCount == 0) return 0;

        double score = 30;
        if (wordCount >= 5) score += 15;
        if (wordCount <= 180) score += 10;
        if (hasSentenceEnding(answer)) score += 15;
        if ((double) wordCount / countSentences(answer) <= 30) score += 15;
        if (countSentences(answer) >= 2) score += 10;
        return clamp(score);
    }

    private double scoreLanguageClarity(String answer) {
        if (answer == null || answer.isBlank()) return 0;

        double score = 45;
        if (startsWithUppercaseLetter(answer)) score += 15;
        if (hasSentenceEnding(answer)) score += 15;
        if (!answer.contains("  ")) score += 10;
        if (countWords(answer) >= 5) score += 10;
        if (!answer.contains("??") && !answer.contains("!!")) score += 5;
        return clamp(score);
    }

    private double calculateTextConfidence(String[] answers) {
        if (answers == null) return 0;
        double total = 0;
        int answered = 0;
        for (String answer : answers) {
            if (answer == null || answer.trim().isEmpty()) continue;
            String lower = answer.toLowerCase(Locale.ROOT);
            int words = countWords(answer);
            double score = 45;
            if (words >= 25) score += 20;
            if (containsAny(lower, "i believe", "i can", "i am confident", "i would")) score += 20;
            if (!answer.contains("!")) score += 5;
            total += clamp(score);
            answered++;
        }
        return answered == 0 ? 0 : total / answered;
    }

    private Double audioConfidenceAt(SpeechDelivery[] metrics, int index) {
        if (metrics == null || index >= metrics.length || metrics[index] == null) return null;

        SpeechDelivery delivery = metrics[index];
        if (!delivery.isValid()) return null;
        Double score = delivery.confidencePercent();
        return score != null && Double.isFinite(score) ? clamp(score) : null;
    }

    private Set<String> words(String text) {
        Set<String> result = new HashSet<>();
        if (text == null || text.isBlank()) return result;
        for (String word : text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
            if (!word.isBlank()) result.add(word);
        }
        return result;
    }

    private int countWords(String text) {
        if (text == null || text.isBlank()) return 0;
        int count = 0;
        for (String word : text.trim().split("[^\\p{L}\\p{N}]+")) {
            if (!word.isBlank()) count++;
        }
        return count;
    }

    private int countSentences(String text) {
        String trimmed = text == null ? "" : text.trim();
        return trimmed.isEmpty() ? 0 : Math.max(1, trimmed.split("[.!?]+").length);
    }

    private boolean hasSentenceEnding(String text) {
        if (text == null || text.isBlank()) return false;
        String trimmed = text.trim();
        char last = trimmed.charAt(trimmed.length() - 1);
        return last == '.' || last == '!' || last == '?';
    }

    private boolean startsWithUppercaseLetter(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (Character.isLetter(text.charAt(i))) {
                return Character.isUpperCase(text.charAt(i));
            }
        }
        return false;
    }

    private boolean containsAny(String text, String... phrases) {
        String lower = text.toLowerCase(Locale.ROOT);
        for (String phrase : phrases) {
            if (lower.contains(phrase)) return true;
        }
        return false;
    }

    private String at(String[] values, int index) {
        return values == null || index >= values.length || values[index] == null
                ? ""
                : values[index];
    }

    private int length(String[] values) {
        return values == null ? 0 : values.length;
    }

    private double clamp(double score) {
        return Math.max(0, Math.min(100, score));
    }

    private String[] getKeywords(String category) {
        if ("Job Interview".equals(category)) {
            return new String[]{"team", "skill", "experience", "work", "project", "strength", "company", "goal"};
        }
        if ("University Admission".equals(category)
                || "University Admission Interview".equals(category)) {
            return new String[]{"university", "study", "course", "education", "interest", "goal", "learn", "academic"};
        }
        if ("Scholarship Interview".equals(category)) {
            return new String[]{"scholarship", "achievement", "community", "leadership", "financial", "goal", "contribute"};
        }
        if ("Internship Interview".equals(category)) {
            return new String[]{"internship", "experience", "learn", "skill", "project", "team", "industry"};
        }
        if ("Behavioral Interview".equals(category)) {
            return new String[]{"situation", "action", "result", "team", "challenge", "learn", "achieve"};
        }
        return new String[]{"experience", "goal", "learn", "interest", "skill", "example", "challenge"};
    }
}
