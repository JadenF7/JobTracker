package com.jobtracker.alerts;

import java.util.List;
import java.util.UUID;

record DueAlerts(long userId, UUID batchKey, String email, String name, List<DueAlert> alerts,
                 List<String> unsubscribeTokens, String unsubscribeAllToken) {

    List<Long> notificationIds() {
        return alerts.stream().map(DueAlert::notificationId).toList();
    }
}
