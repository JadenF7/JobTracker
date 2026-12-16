package com.jobtracker.alerts;

import com.jobtracker.common.ExclusiveJobs;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "jobtracker.alerts.sender.enabled", havingValue = "true", matchIfMissing = true)
class AlertSenderScheduler {

    private final AlertSender sender;
    private final ExclusiveJobs exclusive;

    AlertSenderScheduler(AlertSender sender, ExclusiveJobs exclusive) {
        this.sender = sender;
        this.exclusive = exclusive;
    }

    @Scheduled(initialDelayString = "${jobtracker.alerts.sender.initial-delay}",
            fixedDelayString = "${jobtracker.alerts.sender.interval}")
    void run() {
        exclusive.runAlone("alert-sender", sender::sendDue);
    }
}
