package com.jobtracker.email;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(EmailProperties.class)
class EmailConfig {

    private static final Logger log = LoggerFactory.getLogger(EmailConfig.class);

    @Bean
    RestClient resendRestClient(RestClient.Builder builder, EmailProperties properties) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofSeconds(15));

        return resendDefaults(builder.requestFactory(requestFactory), properties).build();
    }

    static RestClient.Builder resendDefaults(RestClient.Builder builder, EmailProperties properties) {
        return builder
                .baseUrl("https://api.resend.com")
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + properties.resendApiKey())
                .defaultHeader(HttpHeaders.USER_AGENT, "JobTracker/0.1");
    }

    @Bean
    EmailSender emailSender(EmailProperties properties,
                            @Qualifier("resendRestClient") RestClient resend) {
        if (properties.delivery() == EmailDelivery.LOG) {
            log.warn("Email delivery is LOG: alert emails will be written to the log and never sent");
            return new LoggingEmailSender();
        }
        if (!properties.resendConfigured()) {
            throw new IllegalStateException("Email delivery is RESEND but RESEND_API_KEY is not set. Set it, or run with "
                    + "the local profile to write emails to the log instead.");
        }
        return new ResendEmailSender(resend, properties.from());
    }
}
