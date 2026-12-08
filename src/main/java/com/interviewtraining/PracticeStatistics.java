package com.interviewtraining;

import java.time.LocalDate;

final class PracticeStatistics {
    private int count;
    private int scored;
    private double total;

    void add(Double score) {
        count++;
        if (valid(score)) {
            scored++;
            total += score;
        }
    }

    int count() {
        return count;
    }

    Double average() {
        return scored == 0 ? null : total / scored;
    }

    static boolean valid(Double score) {
        return score != null && score >= 0 && score <= 100;
    }

    static final class Periods {
        private final LocalDate previousStart;
        private final LocalDate currentStart;
        private final LocalDate until;
        final PracticeStatistics all = new PracticeStatistics();
        final PracticeStatistics current = new PracticeStatistics();
        final PracticeStatistics previous = new PracticeStatistics();

        Periods(LocalDate today) {
            previousStart = today.minusDays(13);
            currentStart = today.minusDays(6);
            until = today.plusDays(1);
        }

        void add(LocalDate date, Double score) {
            all.add(score);
            if (!date.isBefore(currentStart) && date.isBefore(until)) {
                current.add(score);
            } else if (!date.isBefore(previousStart) && date.isBefore(currentStart)) {
                previous.add(score);
            }
        }
    }
}
