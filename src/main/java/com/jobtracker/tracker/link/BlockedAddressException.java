package com.jobtracker.tracker.link;

public class BlockedAddressException extends PageFetchException {

    BlockedAddressException(String message) {
        super(message);
    }
}
