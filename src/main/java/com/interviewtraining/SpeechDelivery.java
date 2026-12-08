package com.interviewtraining;

record SpeechDelivery(Double speakingConsistency, Double vocalStability, Double pauseManagement, Double voiceAudibility,
                      boolean vocalStabilityFallback) {
    boolean isValid() {
        return (!vocalStabilityFallback || vocalStability != null)
                && isValidScore(speakingConsistency)
                && isValidScore(vocalStability)
                && isValidScore(pauseManagement)
                && isValidScore(voiceAudibility);
    }

    private static boolean isValidScore(Double score) {
        return score == null || (Double.isFinite(score) && score >= 0 && score <= 100);
    }

    Double confidencePercent() {
        Double[] scores = {speakingConsistency, vocalStability, pauseManagement, voiceAudibility};
        int[] weights = {30, 30, 25, 15};
        double weightedTotal = 0;
        int availableWeight = 0;
        for (int i = 0; i < scores.length; i++) {
            if (scores[i] == null) continue;
            weightedTotal += scores[i] * weights[i];
            availableWeight += weights[i];
        }
        if (availableWeight == 0) return null;
        return Math.round(weightedTotal / availableWeight * 10) / 10.0;
    }
}
