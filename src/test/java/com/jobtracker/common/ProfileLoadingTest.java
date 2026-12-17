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
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

class ProfileLoadingTest {

    @Test
    void localProfileSuppliesDevelopmentDefaults() {
        ConfigurableEnvironment environment = prepare("local", Map.of());

        assertThat(environment.getProperty("jobtracker.email.delivery")).isEqualTo("LOG");
        assertThat(environment.getProperty("jobtracker.base-url")).isEqualTo("http://localhost:8080");
    }

    @Test
    void productionProfileSecuresCookiesAndTrustsTheProxy() {
        ConfigurableEnvironment environment = prepare("prod", productionSettings());

        assertThat(environment.getProperty("server.servlet.session.cookie.secure")).isEqualTo("true");
        assertThat(environment.getProperty("server.forward-headers-strategy")).isEqualTo("native");
        assertThat(environment.getProperty("jobtracker.email.delivery")).isEqualTo("RESEND");
    }

    @Test
    void productionIsInviteOnlyAndListensOnTheHostsPort() {
        Map<String, Object> settings = productionSettings();
        settings.put("PORT", "10000");

        ConfigurableEnvironment environment = prepare("prod", settings);

        assertThat(environment.getProperty("jobtracker.access.invite-only")).isEqualTo("true");
        assertThat(environment.getProperty("server.port")).isEqualTo("10000");
    }

    @Test
    void productionStartupRefusesInviteOnlyWithNoTesters() {
        Map<String, Object> settings = productionSettings();
        settings.remove("JOBTRACKER_ALLOWED_EMAILS");

        assertThatIllegalStateException()
                .isThrownBy(() -> application("prod", settings).run())
                .withMessageContaining("Set JOBTRACKER_ALLOWED_EMAILS");
    }

    @Test
    void productionAcceptsTheHostsDatabaseUrlInPlaceOfSpringSettings() {
        Map<String, Object> settings = productionSettings();
        settings.remove("spring.datasource.url");
        settings.remove("spring.datasource.username");
        settings.remove("spring.datasource.password");
        settings.put("DATABASE_URL", "postgresql://jobtracker:not-real@dpg-example-a/jobtracker");

        ConfigurableEnvironment environment = prepare("prod", settings);

        assertThat(environment.getProperty("spring.datasource.url")).isEqualTo("jdbc:postgresql://dpg-example-a/jobtracker");
        assertThat(environment.getProperty("spring.datasource.username")).isEqualTo("jobtracker");
        assertThat(environment.getProperty("spring.datasource.password")).isEqualTo("not-real");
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
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().replace(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                new SystemEnvironmentPropertySource(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, defaults));
        SpringApplication application = new SpringApplication(JobTrackerApplication.class);
        application.setEnvironment(environment);
        application.setAdditionalProfiles(profile);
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
        settings.put("JOBTRACKER_ALLOWED_EMAILS", "ada@example.com");
        settings.put("JOBTRACKER_CONTACT_EMAIL", "help@example.com");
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
