package com.jobtracker.alerts;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "jobtracker.alerts.sender.enabled", havingValue = "true", matchIfMissing = true)
class AlertSenderScheduler {

    private final AlertSender sender;

    AlertSenderScheduler(AlertSender sender) {
        this.sender = sender;
    }

    @Scheduled(initialDelayString = "${jobtracker.alerts.sender.initial-delay}",
            fixedDelayString = "${jobtracker.alerts.sender.interval}")
    void run() {
        sender.sendDue();
    }
}
