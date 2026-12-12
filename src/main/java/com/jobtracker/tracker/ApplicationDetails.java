package com.jobtracker.tracker;

import java.util.Arrays;
import java.util.List;

public record ApplicationDetails(ApplicationView application, List<StatusChange> history) {

    public List<ApplicationStatus> otherStatuses() {
        return Arrays.stream(ApplicationStatus.values())
                .filter(status -> status != application.status())
                .toList();
    }
}
