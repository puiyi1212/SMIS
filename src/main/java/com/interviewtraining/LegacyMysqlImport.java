package com.interviewtraining;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.LocalDateTime;
import static com.interviewtraining.TextStore.*;

final class LegacyMysqlImport {
    private LegacyMysqlImport() {}

    static Snapshot read(ObjectMapper json, String host, int port, String schema, String username, String password)
            throws IOException {
        String url = "jdbc:mysql://" + host + ":" + port + "/" + schema + "?connectTimeout=5000&socketTimeout=10000";
        try (var connection = DriverManager.getConnection(url, username, password)) {
            connection.setReadOnly(true);
            connection.setTransactionIsolation(java.sql.Connection.TRANSACTION_REPEATABLE_READ);
            connection.setAutoCommit(false);
            try (var query = connection.createStatement()) {
                Account[] accounts = new Account[0];
                Speech[] speeches = new Speech[0];
                Interview[] interviews = new Interview[0];
                try (var row = query.executeQuery("SELECT * FROM students ORDER BY student_id")) {
                    while (row.next()) {
                        accounts = append(accounts, new Account(row.getString("student_id"), row.getString("name"),
                                row.getString("email"), row.getString("password_hash"), row.getString("profile_bio"),
                                row.getBytes("profile_picture"), row.getString("profile_picture_type"),
                                row.getBytes("profile_cover"), row.getString("profile_cover_type"),
                                row.getBoolean("profile_cover_removed"), null));
                    }
                }
                try (var row = query.executeQuery("SELECT * FROM speech_practices ORDER BY practice_id")) {
                    while (row.next()) {
                        speeches = append(speeches, new Speech(row.getInt("practice_id"), row.getString("student_id"),
                                row.getString("type"), row.getString("audio_format"), row.getDouble("duration_seconds"),
                                row.getObject("confidence_percent", Double.class), row.getObject("pace_wpm", Double.class),
                                row.getObject("overall_score", Double.class), row.getString("recording_hash"),
                                row.getObject("created_at", LocalDateTime.class), row.getBytes("recording"),
                                row.getString("ai_feedback")));
                    }
                }
                try (var row = query.executeQuery("SELECT * FROM interview_sessions ORDER BY session_id")) {
                    while (row.next()) {
                        interviews = append(interviews, new Interview(row.getInt("session_id"), row.getString("student_id"),
                                row.getString("category"), row.getString("difficulty"), row.getString("status"),
                                json.readTree(row.getString("scores")), row.getDouble("total_score"),
                                LocalDateTime.parse(row.getString("completed_at").replace(' ', 'T'))));
                    }
                }
                int nextSpeech = speeches.length == 0 ? 1 : speeches[speeches.length - 1].id() + 1;
                int nextInterview = interviews.length == 0 ? 1 : interviews[interviews.length - 1].id() + 1;
                return new Snapshot(accounts, speeches, interviews, nextSpeech, nextInterview);
            }
        } catch (SQLException error) {
            throw new IOException("Could not import the existing MySQL data.", error);
        }
    }
}
