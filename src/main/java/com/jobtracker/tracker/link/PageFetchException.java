package com.jobtracker.tracker.link;

public class PageFetchException extends RuntimeException {

    PageFetchException(String message) {
        super(message);
    }

    PageFetchException(String message, Throwable cause) {
        super(message, cause);
    }
}
