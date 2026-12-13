package com.jobtracker.alerts;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.NOT_FOUND)
public class SavedSearchNotFoundException extends RuntimeException {

    public SavedSearchNotFoundException(long id) {
        super("No saved search " + id);
    }
}
