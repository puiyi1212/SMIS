package com.interviewtraining;

import jakarta.annotation.PostConstruct;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@DependsOnDatabaseInitialization
final class ProfileCoverMigration {
    private final JdbcTemplate database;

    ProfileCoverMigration(JdbcTemplate database) {
        this.database = database;
    }

    @PostConstruct
    void migrate() {
        database.execute((ConnectionCallback<Void>) connection -> {
            migrate(connection);
            return null;
        });
    }

    private void migrate(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            if (!hasLegacyTable(statement)) {
                return;
            }

            boolean autoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                try {
                    statement.execute("LOCK TABLES students WRITE, student_profile_covers WRITE");
                } catch (SQLException error) {
                    // Another instance may have completed the migration while this one waited.
                    if ("42S02".equals(error.getSQLState()) && !hasLegacyTable(statement)) {
                        return;
                    }
                    throw error;
                }

                try {
                    statement.executeUpdate("""
                            UPDATE students JOIN student_profile_covers USING (student_id)
                            SET students.profile_cover = student_profile_covers.cover_image,
                                students.profile_cover_type = student_profile_covers.image_type,
                                students.profile_cover_removed = (student_profile_covers.cover_image IS NULL)
                            """);
                    try (var mismatches = statement.executeQuery("""
                            SELECT 1
                            FROM student_profile_covers LEFT JOIN students USING (student_id)
                            WHERE students.student_id IS NULL
                               OR NOT (students.profile_cover <=> student_profile_covers.cover_image)
                               OR NOT (CAST(students.profile_cover_type AS BINARY)
                                       <=> CAST(student_profile_covers.image_type AS BINARY))
                               OR students.profile_cover_removed <> (student_profile_covers.cover_image IS NULL)
                            LIMIT 1
                            """)) {
                        if (mismatches.next()) {
                            throw new SQLException("Could not verify every profile cover. The original table was retained.");
                        }
                    }
                    connection.commit();
                    statement.executeUpdate("DROP TABLE student_profile_covers");
                } catch (SQLException | RuntimeException error) {
                    connection.rollback();
                    throw error;
                } finally {
                    statement.execute("UNLOCK TABLES");
                }
            } finally {
                connection.setAutoCommit(autoCommit);
            }
        }
    }

    private boolean hasLegacyTable(Statement statement) throws SQLException {
        try (var tables = statement.executeQuery("""
                SELECT 1 FROM information_schema.TABLES
                WHERE TABLE_SCHEMA = DATABASE()
                    AND TABLE_NAME = 'student_profile_covers' AND TABLE_TYPE = 'BASE TABLE'
                """)) {
            return tables.next();
        }
    }
}
