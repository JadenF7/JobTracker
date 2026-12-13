package com.jobtracker.email;

public class EmailAlreadySentException extends RuntimeException {

    public EmailAlreadySentException(String message, Throwable cause) {
        super(message, cause);
    }
}
