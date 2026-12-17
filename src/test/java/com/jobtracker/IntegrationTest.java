package com.jobtracker;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(properties = {
        "jobtracker.ingestion.enabled=false",
        "jobtracker.alerts.sender.enabled=false",
        "RESEND_API_KEY=",
        "jobtracker.email.delivery=LOG",
        "JOBTRACKER_BASE_URL=http://localhost:8080",
        "JOBTRACKER_EMAIL_FROM=JobTracker <test@example.com>",
        "GOOGLE_CLIENT_ID=test-client-id",
        "GOOGLE_CLIENT_SECRET=test-client-secret",
        "JOBTRACKER_CONTACT_EMAIL=help@example.com",
        "jobtracker.monitoring.heartbeat-url="
})
@Import(TestcontainersConfiguration.class)
public @interface IntegrationTest {
}
