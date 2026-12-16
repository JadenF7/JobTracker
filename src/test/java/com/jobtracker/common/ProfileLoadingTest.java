package com.jobtracker.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.util.HashMap;
import java.util.Map;

import com.jobtracker.JobTrackerApplication;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationEnvironmentPreparedEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;

class ProfileLoadingTest {

    @Test
    void localProfileSuppliesDevelopmentDefaults() {
        ConfigurableEnvironment environment = prepare("local", Map.of());

        assertThat(environment.getProperty("jobtracker.email.delivery")).isEqualTo("LOG");
        assertThat(environment.getProperty("jobtracker.base-url"))
                .isEqualTo(System.getenv().getOrDefault("JOBTRACKER_BASE_URL", "http://localhost:8080"));
    }

    @Test
    void productionProfileSecuresCookiesAndTrustsTheProxy() {
        ConfigurableEnvironment environment = prepare("prod", productionSettings());

        assertThat(environment.getProperty("server.servlet.session.cookie.secure")).isEqualTo("true");
        assertThat(environment.getProperty("server.forward-headers-strategy")).isEqualTo("native");
        assertThat(environment.getProperty("jobtracker.email.delivery")).isEqualTo("RESEND");
    }

    @Test
    void productionStartupNamesTheMissingDatabaseCredentials() {
        Map<String, Object> settings = productionSettings();
        settings.remove("spring.datasource.username");
        settings.remove("spring.datasource.password");

        assertThatIllegalStateException()
                .isThrownBy(() -> application("prod", settings).run())
                .withMessageContaining("Set SPRING_DATASOURCE_USERNAME")
                .withMessageContaining("Set SPRING_DATASOURCE_PASSWORD");
    }

    @Test
    void productionStartupRejectsLogDeliveryEvenWhenTheLocalProfileIsAlsoOn() {
        SpringApplication application = application("prod", productionSettings());
        application.setAdditionalProfiles("prod", "local");

        assertThatIllegalStateException()
                .isThrownBy(application::run)
                .withMessageContaining("Email delivery is LOG");
    }

    private static ConfigurableEnvironment prepare(String profile, Map<String, Object> settings) {
        SpringApplication application = application(profile, settings);
        application.addListeners(new StopAfterChecks());
        return catchThrowableOfType(StopAfterChecks.Stopped.class, application::run).environment;
    }

    private static SpringApplication application(String profile, Map<String, Object> settings) {
        Map<String, Object> defaults = new HashMap<>(settings);
        defaults.putIfAbsent("GOOGLE_CLIENT_ID", "test-client-id");
        defaults.putIfAbsent("GOOGLE_CLIENT_SECRET", "test-client-secret");
        SpringApplication application = new SpringApplication(JobTrackerApplication.class);
        application.setAdditionalProfiles(profile);
        application.setDefaultProperties(defaults);
        return application;
    }

    private static Map<String, Object> productionSettings() {
        Map<String, Object> settings = new HashMap<>();
        settings.put("JOBTRACKER_BASE_URL", "https://jobs.example.com");
        settings.put("JOBTRACKER_EMAIL_FROM", "JobTracker <alerts@example.com>");
        settings.put("RESEND_API_KEY", "re_test_not_real");
        settings.put("spring.datasource.url", "jdbc:postgresql://db.example.com:5432/jobtracker");
        settings.put("spring.datasource.username", "jobtracker");
        settings.put("spring.datasource.password", "not-real");
        return settings;
    }

    private static final class StopAfterChecks implements ApplicationListener<ApplicationEnvironmentPreparedEvent>, Ordered {

        @Override
        public void onApplicationEvent(ApplicationEnvironmentPreparedEvent event) {
            throw new Stopped(event.getEnvironment());
        }

        @Override
        public int getOrder() {
            return Ordered.LOWEST_PRECEDENCE;
        }

        private static final class Stopped extends RuntimeException {

            private final transient ConfigurableEnvironment environment;

            private Stopped(ConfigurableEnvironment environment) {
                super("stopped after the configuration checks");
                this.environment = environment;
            }
        }
    }
}
