package com.interviewtraining;

import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.stereotype.Service;
import static com.interviewtraining.TextStore.*;

@Service
public class StudentManager {
    private final TextStore store;
    private final Pbkdf2PasswordEncoder passwords = new Pbkdf2PasswordEncoder(
            "", 16, 600_000, Pbkdf2PasswordEncoder.SecretKeyFactoryAlgorithm.PBKDF2WithHmacSHA256);

    public StudentManager(TextStore store) {
        this.store = store;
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
        Account account = new Account(studentId.trim(), name.trim(), email.trim(), passwords.encode(password),
                null, null, null, null, null, false, null);
        store.update(state -> {
            if (accountIndex(state.accounts(), account.id()) >= 0) {
                throw new ValidationException("Student ID or email is already registered.");
            }
            for (Account existing : state.accounts()) {
                if (existing.email().equalsIgnoreCase(account.email())) {
                    throw new ValidationException("Student ID or email is already registered.");
                }
            }
            return new Snapshot(append(state.accounts(), account), state.speeches(), state.interviews(),
                    state.nextSpeech(), state.nextInterview());
        });
    }

    public Student login(String studentId, String password) {
        Account account = store.account(studentId);
        return account != null && password != null && passwords.matches(password, account.hash()) ? student(account) : null;
    }

    public Student findById(String studentId) {
        Account account = store.account(studentId);
        return account == null ? null : student(account);
    }

    public void changePassword(String studentId, String currentPassword, String newPassword, String confirmPassword) {
        if (currentPassword == null || currentPassword.isEmpty() || confirmPassword == null) {
            throw new ValidationException("Complete all password fields.");
        }
        String error = Student.validateNewPassword(newPassword, confirmPassword);
        if (error != null) throw new ValidationException(error);
        Account original = store.account(studentId);
        if (original == null) throw new NotFoundException("Student not found.");
        if (!passwords.matches(currentPassword, original.hash())) {
            throw new ValidationException("Current password is incorrect.");
        }
        String hash = passwords.encode(newPassword);
        store.updateAccount(studentId, account -> {
            if (!account.hash().equals(original.hash())) {
                throw new ValidationException("Password was changed by another request. Try again.");
            }
            return new Account(account.id(), account.name(), account.email(), hash, account.bio(), account.picture(),
                    account.pictureType(), account.cover(), account.coverType(), account.coverRemoved(), account.draft());
        });
    }

    public int getStudentCount() {
        return store.snapshot().accounts().length;
    }

    private static Student student(Account account) {
        return new Student(account.id(), account.name(), account.email());
    }
}
