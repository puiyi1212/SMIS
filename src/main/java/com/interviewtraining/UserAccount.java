package com.interviewtraining;

public abstract class UserAccount {
    private final String accountId;

    protected UserAccount(String accountId) {
        this.accountId = accountId;
    }

    public abstract String getDisplayName();

    public String getAccountId() {
        return accountId;
    }
}
