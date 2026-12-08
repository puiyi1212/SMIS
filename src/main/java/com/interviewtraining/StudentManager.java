package com.interviewtraining;

import java.sql.ResultSet;
import java.sql.SQLException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class StudentManager {
    private final JdbcTemplate database;
    private final Pbkdf2PasswordEncoder passwords = new Pbkdf2PasswordEncoder(
            "", 16, 600_000, Pbkdf2PasswordEncoder.SecretKeyFactoryAlgorithm.PBKDF2WithHmacSHA256);

    public StudentManager(JdbcTemplate database) {
        this.database = database;
    }

    public void registerStudent(String studentId, String name, String email, String password) {
        if (studentId == null || name == null || email == null || password == null
                || studentId.trim().isEmpty() || name.trim().isEmpty()
                || email.trim().isEmpty() || password.length() < 6) {
            throw new ValidationException("Please complete every field. Password must contain at least 6 characters.");
        }

        if (studentId.trim().length() > 191 || email.trim().length() > 254) {
            throw new ValidationException("Student ID or email is too long.");
        }

        try {
            database.update("INSERT INTO students (student_id, name, email, password_hash) VALUES (?, ?, ?, ?)",
                    studentId.trim(), name.trim(), email.trim(), passwords.encode(password));
        } catch (DuplicateKeyException duplicate) {
            throw new ValidationException("Student ID or email is already registered.");
        }
    }

    public Student login(String studentId, String password) {
        if (studentId == null || password == null) return null;

        StudentLogin login = database.query(
                "SELECT student_id, name, email, password_hash FROM students WHERE student_id = ?",
                rows -> rows.next() ? new StudentLogin(readStudent(rows), rows.getString("password_hash")) : null,
                studentId);
        return login != null && passwords.matches(password, login.passwordHash()) ? login.student() : null;
    }

    public Student findById(String studentId) {
        return database.query("SELECT student_id, name, email FROM students WHERE student_id = ?",
                rows -> rows.next() ? readStudent(rows) : null, studentId);
    }

    public void changePassword(String studentId, String currentPassword, String newPassword,
                                 String confirmPassword) {
        if (currentPassword == null || currentPassword.isEmpty() || confirmPassword == null) {
            throw new ValidationException("Complete all password fields.");
        }
        String validationError = Student.validateNewPassword(newPassword, confirmPassword);
        if (validationError != null) {
            throw new ValidationException(validationError);
        }

        String currentHash = database.query(
                "SELECT password_hash FROM students WHERE student_id = ?",
                rows -> rows.next() ? rows.getString("password_hash") : null,
                studentId);
        if (currentHash == null) {
            throw new NotFoundException("Student not found.");
        }
        if (!passwords.matches(currentPassword, currentHash)) {
            throw new ValidationException("Current password is incorrect.");
        }

        int changed = database.update("UPDATE students SET password_hash = ? WHERE student_id = ? AND password_hash = ?",
                passwords.encode(newPassword), studentId, currentHash);
        if (changed != 1) {
            throw new ValidationException("Password was changed by another request. Try again.");
        }
    }

    public int getStudentCount() {
        return database.queryForObject("SELECT COUNT(*) FROM students", Integer.class);
    }

    private static Student readStudent(ResultSet row) throws SQLException {
        return new Student(row.getString("student_id"), row.getString("name"), row.getString("email"));
    }

    private record StudentLogin(Student student, String passwordHash) {}
}
