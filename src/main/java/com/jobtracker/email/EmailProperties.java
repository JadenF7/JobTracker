package com.jobtracker.email;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

@ConfigurationProperties("jobtracker.email")
public record EmailProperties(String resendApiKey, String from, EmailDelivery delivery) {

    public EmailProperties {
        delivery = delivery == null ? EmailDelivery.RESEND : delivery;
    }

    boolean resendConfigured() {
        return StringUtils.hasText(resendApiKey);
    }
}
