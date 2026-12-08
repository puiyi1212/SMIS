CREATE TABLE IF NOT EXISTS students (
    student_id VARCHAR(191) NOT NULL PRIMARY KEY,
    name TEXT NOT NULL,
    email VARCHAR(254) NOT NULL UNIQUE,
    password_hash VARCHAR(128) NOT NULL,
    profile_picture MEDIUMBLOB,
    profile_picture_type VARCHAR(255),
    profile_bio VARCHAR(140),
    profile_cover MEDIUMBLOB,
    profile_cover_type VARCHAR(32),
    profile_cover_removed BOOLEAN NOT NULL DEFAULT FALSE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Add profile photo, bio, and cover storage to existing installations.
SET @smis_student_profile_alter = CONCAT_WS(', ',
    IF(EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'students' AND COLUMN_NAME = 'profile_picture'),
        NULL, 'ADD COLUMN profile_picture MEDIUMBLOB'),
    IF(EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'students' AND COLUMN_NAME = 'profile_picture_type'),
        NULL, 'ADD COLUMN profile_picture_type VARCHAR(255)'),
    IF(EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'students' AND COLUMN_NAME = 'profile_bio'),
        NULL, 'ADD COLUMN profile_bio VARCHAR(140)'),
    IF(EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'students' AND COLUMN_NAME = 'profile_cover'),
        NULL, 'ADD COLUMN profile_cover MEDIUMBLOB'),
    IF(EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'students' AND COLUMN_NAME = 'profile_cover_type'),
        NULL, 'ADD COLUMN profile_cover_type VARCHAR(32)'),
    IF(EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'students' AND COLUMN_NAME = 'profile_cover_removed'),
        NULL, 'ADD COLUMN profile_cover_removed BOOLEAN NOT NULL DEFAULT FALSE'));
SET @smis_student_profile_sql = IF(@smis_student_profile_alter = '', 'SELECT 1',
    CONCAT('ALTER TABLE students ', @smis_student_profile_alter));
PREPARE smis_student_migrate FROM @smis_student_profile_sql;
EXECUTE smis_student_migrate;
DEALLOCATE PREPARE smis_student_migrate;

CREATE TABLE IF NOT EXISTS speech_practices (
    practice_id INTEGER NOT NULL AUTO_INCREMENT PRIMARY KEY,
    student_id VARCHAR(191) NOT NULL,
    `type` VARCHAR(120) NOT NULL,
    audio_format VARCHAR(12),
    recording LONGBLOB,
    ai_feedback TEXT,
    duration_seconds DECIMAL(10, 3) NOT NULL CHECK (duration_seconds >= 0),
    confidence_percent DECIMAL(5, 2) CHECK (confidence_percent BETWEEN 0 AND 100),
    pace_wpm DECIMAL(7, 2) CHECK (pace_wpm >= 0),
    overall_score DECIMAL(5, 2) CHECK (overall_score BETWEEN 0 AND 100),
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    recording_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin,
    CONSTRAINT fk_speech_student FOREIGN KEY (student_id)
        REFERENCES students(student_id) ON DELETE CASCADE,
    INDEX speech_practices_student_idx (student_id, practice_id),
    UNIQUE KEY speech_practices_recording_unique (student_id, `type`, recording_hash)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS interview_sessions (
    session_id INTEGER NOT NULL AUTO_INCREMENT PRIMARY KEY,
    student_id VARCHAR(191) NOT NULL,
    category VARCHAR(120) NOT NULL,
    title VARCHAR(200) NOT NULL DEFAULT '',
    role_topic VARCHAR(200) NOT NULL DEFAULT '',
    notes TEXT,
    difficulty VARCHAR(10) NOT NULL DEFAULT 'medium',
    status VARCHAR(20) NOT NULL DEFAULT 'Completed',
    scores JSON NOT NULL,
    total_score DOUBLE NOT NULL,
    completed_at VARCHAR(16) NOT NULL,
    CONSTRAINT fk_interview_sessions_student FOREIGN KEY (student_id)
        REFERENCES students(student_id) ON DELETE CASCADE,
    INDEX interview_sessions_student_idx (student_id, session_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS interview_questions (
    question_id INTEGER NOT NULL AUTO_INCREMENT PRIMARY KEY,
    student_id VARCHAR(191) NOT NULL,
    category VARCHAR(120) NOT NULL,
    difficulty VARCHAR(10) NOT NULL DEFAULT 'medium',
    question_text VARCHAR(4000) NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_interview_questions_student FOREIGN KEY (student_id)
        REFERENCES students(student_id) ON DELETE CASCADE,
    INDEX interview_questions_owner_idx (student_id, category, difficulty, question_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS interview_answers (
    answer_id INTEGER NOT NULL AUTO_INCREMENT PRIMARY KEY,
    session_id INTEGER NOT NULL,
    question_id INTEGER NULL,
    question_index INTEGER NOT NULL DEFAULT 0,
    question_text VARCHAR(4000) NOT NULL,
    answer_text TEXT NOT NULL,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    CONSTRAINT fk_interview_answers_session FOREIGN KEY (session_id)
        REFERENCES interview_sessions(session_id) ON DELETE CASCADE,
    CONSTRAINT fk_interview_answers_question FOREIGN KEY (question_id)
        REFERENCES interview_questions(question_id) ON DELETE SET NULL,
    INDEX interview_answers_session_idx (session_id, question_index, answer_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Upgrade the earlier prototype schema without deleting any saved rows or feedback.
SET @smis_missing_interview_columns = CONCAT_WS(', ',
    IF(EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'interview_sessions' AND COLUMN_NAME = 'difficulty'),
        NULL, 'ADD COLUMN difficulty VARCHAR(10) NOT NULL DEFAULT ''medium'''),
    IF(EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'interview_sessions' AND COLUMN_NAME = 'status'),
        NULL, 'ADD COLUMN status VARCHAR(20) NOT NULL DEFAULT ''Completed'''),
    IF(EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'interview_sessions' AND COLUMN_NAME = 'title'),
        NULL, 'ADD COLUMN title VARCHAR(200) NOT NULL DEFAULT '''''),
    IF(EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'interview_sessions' AND COLUMN_NAME = 'role_topic'),
        NULL, 'ADD COLUMN role_topic VARCHAR(200) NOT NULL DEFAULT '''''),
    IF(EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'interview_sessions' AND COLUMN_NAME = 'notes'),
        NULL, 'ADD COLUMN notes TEXT'));
-- Remove the full questions and answers from earlier installations.
SET @smis_interview_text_columns = (
    SELECT GROUP_CONCAT(CONCAT('DROP COLUMN ', COLUMN_NAME) ORDER BY COLUMN_NAME SEPARATOR ', ')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'interview_sessions'
        AND COLUMN_NAME IN ('questions', 'answers')
);
SET @smis_legacy_feedback = (
    SELECT GROUP_CONCAT(CONCAT('MODIFY COLUMN ', COLUMN_NAME, ' TEXT NULL') ORDER BY COLUMN_NAME SEPARATOR ', ')
    FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'interview_sessions'
      AND COLUMN_NAME IN ('feedback', 'strengths', 'weaknesses', 'suggestions') AND IS_NULLABLE = 'NO'
);
SET @smis_interview_foreign_key = IF(
    EXISTS(SELECT 1 FROM information_schema.REFERENTIAL_CONSTRAINTS WHERE CONSTRAINT_SCHEMA = DATABASE()
        AND TABLE_NAME = 'interview_sessions' AND CONSTRAINT_NAME = 'fk_interview_student'),
    'DROP FOREIGN KEY fk_interview_student, ADD CONSTRAINT fk_interview_sessions_student FOREIGN KEY (student_id) REFERENCES students(student_id) ON DELETE CASCADE',
    NULL
);
SET @smis_interview_alter = CONCAT_WS(', ', NULLIF(@smis_missing_interview_columns, ''),
    @smis_interview_text_columns, @smis_legacy_feedback, @smis_interview_foreign_key);
SET @smis_sql = IF(@smis_interview_alter = '', 'SELECT 1', CONCAT('ALTER TABLE interview_sessions ', @smis_interview_alter));
PREPARE smis_migrate FROM @smis_sql;
EXECUTE smis_migrate;
DEALLOCATE PREPARE smis_migrate;

SET @smis_speech_type_sql = IF(
    EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'speech_practices' AND COLUMN_NAME = 'recording_type'),
    'ALTER TABLE speech_practices RENAME COLUMN recording_type TO `type`', 'SELECT 1');
PREPARE smis_speech_migrate FROM @smis_speech_type_sql;
EXECUTE smis_speech_migrate;
DEALLOCATE PREPARE smis_speech_migrate;

SET @smis_speech_summary_alter = CONCAT_WS(', ',
    IF(EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'speech_practices' AND COLUMN_NAME = 'ai_feedback'),
        NULL, 'ADD COLUMN ai_feedback TEXT'),
    CASE
        WHEN NOT EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
            AND TABLE_NAME = 'speech_practices' AND COLUMN_NAME = 'recording')
        THEN 'ADD COLUMN recording LONGBLOB'
        WHEN EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
            AND TABLE_NAME = 'speech_practices' AND COLUMN_NAME = 'recording'
            AND (DATA_TYPE <> 'longblob' OR IS_NULLABLE = 'NO'))
        THEN 'MODIFY COLUMN recording LONGBLOB NULL'
    END,
    IF(EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'speech_practices' AND COLUMN_NAME = 'audio_format'),
        NULL, 'ADD COLUMN audio_format VARCHAR(12) AFTER `type`'),
    IF(EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'speech_practices' AND COLUMN_NAME = 'overall_score'),
        NULL, 'ADD COLUMN overall_score DECIMAL(5, 2) CHECK (overall_score BETWEEN 0 AND 100) AFTER pace_wpm'),
    IF(EXISTS(SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'speech_practices' AND COLUMN_NAME = 'recording_hash'),
        NULL, 'ADD COLUMN recording_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin AFTER created_at'),
    IF(EXISTS(SELECT 1 FROM information_schema.COLUMNS hash_column
        JOIN information_schema.COLUMNS created_column
          ON created_column.TABLE_SCHEMA = hash_column.TABLE_SCHEMA
         AND created_column.TABLE_NAME = hash_column.TABLE_NAME
        WHERE hash_column.TABLE_SCHEMA = DATABASE() AND hash_column.TABLE_NAME = 'speech_practices'
          AND hash_column.COLUMN_NAME = 'recording_hash' AND created_column.COLUMN_NAME = 'created_at'
          AND hash_column.ORDINAL_POSITION < created_column.ORDINAL_POSITION),
        'MODIFY COLUMN recording_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin AFTER created_at', NULL),
    IF(EXISTS(SELECT 1 FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'speech_practices' AND INDEX_NAME = 'speech_practices_recording_unique'),
        NULL, 'ADD UNIQUE KEY speech_practices_recording_unique (student_id, `type`, recording_hash)'));
SET @smis_speech_summary_sql = IF(@smis_speech_summary_alter = '', 'SELECT 1',
    CONCAT('ALTER TABLE speech_practices ', @smis_speech_summary_alter));
PREPARE smis_speech_migrate FROM @smis_speech_summary_sql;
EXECUTE smis_speech_migrate;
DEALLOCATE PREPARE smis_speech_migrate;

SET @smis_legacy_speech_review = EXISTS(
    SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
        AND TABLE_NAME = 'speech_practices' AND COLUMN_NAME = 'review');

SET @smis_speech_score_sql = IF(@smis_legacy_speech_review,
    'UPDATE speech_practices SET overall_score = CAST(JSON_UNQUOTE(JSON_EXTRACT(review, ''$.score'')) AS DECIMAL(5, 2))
    WHERE overall_score IS NULL AND
        CASE WHEN JSON_TYPE(JSON_EXTRACT(review, ''$.score'')) IN (''INTEGER'', ''DOUBLE'', ''DECIMAL'')
            THEN CAST(JSON_UNQUOTE(JSON_EXTRACT(review, ''$.score'')) AS DOUBLE) BETWEEN 0 AND 100
            ELSE FALSE END',
    'SELECT 1');
PREPARE smis_speech_migrate FROM @smis_speech_score_sql;
EXECUTE smis_speech_migrate;
DEALLOCATE PREPARE smis_speech_migrate;

-- Keep legacy reviews that still contain data.
SET @smis_check_speech_review = IF(@smis_legacy_speech_review,
    'SELECT EXISTS(SELECT 1 FROM speech_practices WHERE review IS NOT NULL) INTO @smis_saved_speech_review',
    'SET @smis_saved_speech_review = FALSE');
PREPARE smis_speech_migrate FROM @smis_check_speech_review;
EXECUTE smis_speech_migrate;
DEALLOCATE PREPARE smis_speech_migrate;

SET @smis_speech_legacy_sql = IF(@smis_legacy_speech_review AND NOT @smis_saved_speech_review,
    'ALTER TABLE speech_practices DROP COLUMN review', 'SELECT 1');
PREPARE smis_speech_migrate FROM @smis_speech_legacy_sql;
EXECUTE smis_speech_migrate;
DEALLOCATE PREPARE smis_speech_migrate;
