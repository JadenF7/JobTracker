package com.jobtracker.email;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("jobtracker.email")
public record EmailProperties(String resendApiKey, @NotBlank String from) {

    boolean resendConfigured() {
        return StringUtils.hasText(resendApiKey);
    }
}
