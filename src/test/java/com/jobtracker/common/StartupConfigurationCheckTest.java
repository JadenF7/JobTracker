package com.jobtracker.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;

class StartupConfigurationCheckTest {

    @Test
    void localStartsWithLogDelivery() {
        MockEnvironment environment = withGoogle(new MockEnvironment())
                .withProperty("jobtracker.base-url", "http://localhost:8080")
                .withProperty("jobtracker.email.from", "JobTracker <onboarding@resend.dev>")
                .withProperty("jobtracker.email.delivery", "LOG");

        assertThatCode(() -> StartupConfigurationCheck.check(environment)).doesNotThrowAnyException();
    }

    @Test
    void withoutAProfileStartsWhenEverythingIsSupplied() {
        MockEnvironment environment = withGoogle(new MockEnvironment())
                .withProperty("jobtracker.base-url", "http://jobs.internal:8080")
                .withProperty("jobtracker.email.from", "alerts@example.com")
                .withProperty("jobtracker.email.resend-api-key", "re_key");

        assertThat(StartupConfigurationCheck.problems(environment)).isEmpty();
    }

    @Test
    void namesEveryMissingSettingAtOnce() {
        assertThatIllegalStateException()
                .isThrownBy(() -> StartupConfigurationCheck.check(new MockEnvironment()))
                .withMessageContaining("Set GOOGLE_CLIENT_ID and GOOGLE_CLIENT_SECRET")
                .withMessageContaining("JOBTRACKER_BASE_URL")
                .withMessageContaining("JOBTRACKER_EMAIL_FROM")
                .withMessageContaining("RESEND_API_KEY");
    }

    @Test
    void namesOnlyTheMissingGoogleSetting() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("GOOGLE_CLIENT_ID", "id")
                .withProperty("GOOGLE_CLIENT_SECRET", "  ");

        assertThat(StartupConfigurationCheck.problems(environment))
                .anyMatch(problem -> problem.contains("Set GOOGLE_CLIENT_SECRET."))
                .noneMatch(problem -> problem.contains("GOOGLE_CLIENT_ID"));
    }

    @Test
    void productionStartsWhenEverythingIsSet() {
        assertThat(StartupConfigurationCheck.problems(production())).isEmpty();
    }

    @Test
    void productionNeedsAContactAddressForFeedbackAndPrivacyRequests() {
        assertThat(StartupConfigurationCheck.problems(production().withProperty("jobtracker.contact-email", " ")))
                .singleElement().asString().startsWith("Set JOBTRACKER_CONTACT_EMAIL");
    }

    @ParameterizedTest
    @ValueSource(strings = {"help", "JobTracker <help@example.com>", "help@localhost"})
    void aContactAddressMustBeAPlainEmailAddressAnywhere(String contact) {
        MockEnvironment local = withGoogle(new MockEnvironment())
                .withProperty("jobtracker.base-url", "http://localhost:8080")
                .withProperty("jobtracker.email.from", "alerts@example.com")
                .withProperty("jobtracker.email.delivery", "LOG")
                .withProperty("jobtracker.contact-email", contact);

        assertThat(StartupConfigurationCheck.problems(local))
                .containsExactly("JOBTRACKER_CONTACT_EMAIL must be a plain email address, such as help@example.com.");
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://hc-ping.com/abc", "hc-ping.com/abc", "https://", "not a url"})
    void aHeartbeatUrlMustBeHttps(String url) {
        assertThat(StartupConfigurationCheck.problems(production().withProperty("jobtracker.monitoring.heartbeat-url", url)))
                .singleElement().asString().startsWith("JOBTRACKER_HEARTBEAT_URL must be an https address");
    }

    @Test
    void theHeartbeatIsOptionalAndAcceptsAnHttpsPingUrl() {
        assertThat(StartupConfigurationCheck.problems(production()
                .withProperty("jobtracker.monitoring.heartbeat-url", "https://hc-ping.com/0f1e2d3c"))).isEmpty();
    }

    @Test
    void productionReportsEachMissingDatabaseSettingTogether() {
        MockEnvironment environment = production()
                .withProperty("spring.datasource.username", "")
                .withProperty("spring.datasource.password", " ");

        assertThat(StartupConfigurationCheck.problems(environment)).containsExactly(
                "Set SPRING_DATASOURCE_USERNAME for the production database.",
                "Set SPRING_DATASOURCE_PASSWORD for the production database.");
    }

    @Test
    void productionRejectsHttpAndLocalAddresses() {
        assertThat(StartupConfigurationCheck.problems(production().withProperty("jobtracker.base-url", "http://jobs.example.com")))
                .containsExactly("JOBTRACKER_BASE_URL must use https in production.");
        assertThat(StartupConfigurationCheck.problems(production().withProperty("jobtracker.base-url", "https://localhost:8443")))
                .singleElement().asString().contains("points at this machine");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://jobs.example.com?source=test",
            "https://jobs.example.com#section",
            "https://user:secret@jobs.example.com",
            "https://jobs.example.com/app"})
    void rejectsBaseUrlsThatWouldBreakLinks(String baseUrl) {
        assertThat(StartupConfigurationCheck.problems(production().withProperty("jobtracker.base-url", baseUrl)))
                .singleElement().asString()
                .contains("must be only a scheme and host")
                .doesNotContain("secret");
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://bad url", "jobs.example.com", "ftp://jobs.example.com"})
    void rejectsBaseUrlsThatAreNotWebAddresses(String baseUrl) {
        assertThat(StartupConfigurationCheck.problems(production().withProperty("jobtracker.base-url", baseUrl)))
                .containsExactly("JOBTRACKER_BASE_URL is not a valid http or https address.");
    }

    @Test
    void acceptsABaseUrlWithATrailingSlash() {
        assertThat(StartupConfigurationCheck.problems(production().withProperty("jobtracker.base-url", "https://jobs.example.com/")))
                .isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"JobTracker", "invalid-email", "alerts@", "JobTracker <alerts@example>", "<>"})
    void rejectsSendersThatAreNotAddresses(String from) {
        assertThat(StartupConfigurationCheck.problems(production().withProperty("jobtracker.email.from", from)))
                .containsExactly("JOBTRACKER_EMAIL_FROM must be an email address, alone or as \"Name <address>\".");
    }

    @ParameterizedTest
    @ValueSource(strings = {"alerts@example.com", "JobTracker <alerts@mail.example.co.uk>"})
    void acceptsPlainAndNamedSenders(String from) {
        assertThat(StartupConfigurationCheck.problems(production().withProperty("jobtracker.email.from", from))).isEmpty();
    }

    @Test
    void productionRejectsTheTestSenderAndLogDelivery() {
        MockEnvironment environment = production()
                .withProperty("jobtracker.email.from", "JobTracker <onboarding@resend.dev>")
                .withProperty("jobtracker.email.delivery", "log");

        assertThat(StartupConfigurationCheck.problems(environment))
                .hasSize(2)
                .anyMatch(problem -> problem.contains("Resend's test address"))
                .anyMatch(problem -> problem.contains("Email delivery is LOG"));
    }

    @Test
    void rejectsAnUnknownDeliveryMode() {
        assertThat(StartupConfigurationCheck.problems(production().withProperty("jobtracker.email.delivery", "smtp")))
                .containsExactly("jobtracker.email.delivery must be LOG or RESEND.");
    }

    private static MockEnvironment withGoogle(MockEnvironment environment) {
        return environment.withProperty("GOOGLE_CLIENT_ID", "id").withProperty("GOOGLE_CLIENT_SECRET", "secret");
    }

    @Test
    void productionWithNoDatabaseNamesBothWaysToSetOne() {
        MockEnvironment environment = production()
                .withProperty("spring.datasource.url", "")
                .withProperty("spring.datasource.username", "")
                .withProperty("spring.datasource.password", "");

        assertThat(StartupConfigurationCheck.problems(environment)).singleElement().asString()
                .startsWith("Set DATABASE_URL, or SPRING_DATASOURCE_URL");
    }

    @Test
    void inviteOnlyProductionNeedsAtLeastOneTester() {
        assertThat(StartupConfigurationCheck.problems(production().withProperty("jobtracker.access.invite-only", "true")
                        .withProperty("jobtracker.access.allowed-emails", " , ")))
                .singleElement().asString().contains("JOBTRACKER_ALLOWED_EMAILS", "JOBTRACKER_INVITE_ONLY=false");
        assertThat(StartupConfigurationCheck.problems(production().withProperty("jobtracker.access.invite-only", "true")
                        .withProperty("jobtracker.access.allowed-emails", "ada@example.com")))
                .isEmpty();
        assertThat(StartupConfigurationCheck.problems(production().withProperty("jobtracker.access.invite-only", "false")))
                .isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"jaden", "ada@example.com, tester@", "invalid-email,@example.com"})
    void inviteOnlyProductionRejectsTestersThatAreNotAddressesWithoutListingThem(String testers) {
        assertThat(StartupConfigurationCheck.problems(production().withProperty("jobtracker.access.invite-only", "true")
                        .withProperty("jobtracker.access.allowed-emails", testers)))
                .singleElement().asString()
                .contains("JOBTRACKER_ALLOWED_EMAILS has", "not an email address")
                .doesNotContain("jaden", "tester@", "invalid-email");
    }

    @Test
    void anInviteOnlySwitchThatIsNotABooleanIsNamed() {
        assertThat(StartupConfigurationCheck.problems(production().withProperty("jobtracker.access.invite-only", "maybe")))
                .containsExactly("JOBTRACKER_INVITE_ONLY must be true or false.");
    }

    private static MockEnvironment production() {
        MockEnvironment environment = withGoogle(new MockEnvironment())
                .withProperty("jobtracker.base-url", "https://jobs.example.com")
                .withProperty("jobtracker.email.from", "JobTracker <alerts@example.com>")
                .withProperty("jobtracker.email.resend-api-key", "re_live_example")
                .withProperty("spring.datasource.url", "jdbc:postgresql://db.example.com:5432/jobtracker")
                .withProperty("spring.datasource.username", "jobtracker")
                .withProperty("spring.datasource.password", "secret")
                .withProperty("jobtracker.contact-email", "help@example.com");
        environment.setActiveProfiles("prod");
        return environment;
    }
}
