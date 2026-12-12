package com.jobtracker.accounts;

class AccountMissingException extends RuntimeException {

    AccountMissingException() {
        super("No account for the signed-in Google user");
    }
}
