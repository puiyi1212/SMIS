package com.interviewtraining;

public class Student extends UserAccount {
    private final String studentId;
    private final String name;
    private final String email;

    public Student(String studentId, String name, String email) {
        super(studentId);
        this.studentId = studentId;
        this.name = name;
        this.email = email;
    }

    public String getStudentId() { return studentId; }
    public String getName() { return name; }
    public String getEmail() { return email; }
    @Override
    public String getDisplayName() { return name; }

    static String validateNewPassword(String newPassword, String confirmation) {
        if (newPassword == null || newPassword.isEmpty()) return "New password cannot be empty.";
        if (!newPassword.equals(confirmation)) return "The new password and confirmation do not match.";
        if (newPassword.length() < 6) return "The new password must contain at least 6 characters.";
        return null;
    }
}
