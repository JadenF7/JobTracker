package com.jobtracker.alerts;

import com.jobtracker.IntegrationTest;
import com.jobtracker.accounts.UserService;
import com.jobtracker.email.EmailMessage;
import com.jobtracker.ingestion.IngestionService;
import com.jobtracker.ingestion.TestIngestion;
import com.jobtracker.ingestion.greenhouse.GreenhouseClient;
import com.jobtracker.labels.RoleFamily;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

@IntegrationTest
class AlertsEndToEndTest {

    private static final String BOARDS = "https://boards-api.greenhouse.io/v1/boards";
    private static final String NEW_JOB = """
            {
              "id": 9000001,
              "title": "Software Engineer, New Grad",
              "absolute_url": "https://job-boards.greenhouse.io/reddit/jobs/9000001",
              "location": {"name": "New York, NY"},
              "first_published": "2026-12-10T14:00:00-05:00"
            },""";

    @Autowired
    private ApplicationContext context;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private UserService users;
    @Autowired
    private AlertService alerts;
    @Autowired
    private AlertOutbox outbox;
    @Autowired
    private AlertEmail emails;
    @Autowired
    private Clock clock;
    @Autowired
    private MeterRegistry meters;

    @Test
    void aPostingThatAppearsBetweenTwoSyncsIsEmailedOnceAndAlone() throws IOException {
        jdbc.sql("TRUNCATE users, job_postings, companies RESTART IDENTITY CASCADE").update();
        Instant hourAgo = Instant.now().minus(Duration.ofHours(1));
        jdbc.sql("UPDATE alert_watermark SET processed_up_to = ?").param(Timestamp.from(hourAgo)).update();
        long ada = users.recordSignIn("google-ada", "ada@example.com", "Ada").getId();
        long search = alerts.create(ada, new SavedSearch(EnumSet.complementOf(EnumSet.of(RoleFamily.OTHER)), Set.of(),
                true, List.of(), List.of(), false, AlertFrequency.INSTANT));
        jdbc.sql("UPDATE alert_subscriptions SET created_at = ? WHERE id = ?").params(Timestamp.from(hourAgo), search).update();
        jdbc.sql("INSERT INTO companies (name, source, board_slug) VALUES ('Reddit', 'GREENHOUSE', 'reddit')").update();

        String board = new ClassPathResource("greenhouse/jobs.json").getContentAsString(StandardCharsets.UTF_8);
        String boardWithNewJob = board.replaceFirst("\"jobs\": \\[", "\"jobs\": [" + NEW_JOB);
        RestClient.Builder greenhouse = RestClient.builder().baseUrl(BOARDS);
        MockRestServiceServer server = MockRestServiceServer.bindTo(greenhouse).build();
        String noOffices = "{\"offices\": []}";
        server.expect(requestTo(BOARDS + "/reddit/jobs")).andRespond(withSuccess(board, MediaType.APPLICATION_JSON));
        server.expect(requestTo(BOARDS + "/reddit/offices")).andRespond(withSuccess(noOffices, MediaType.APPLICATION_JSON));
        server.expect(requestTo(BOARDS + "/reddit/jobs")).andRespond(withSuccess(boardWithNewJob, MediaType.APPLICATION_JSON));
        server.expect(requestTo(BOARDS + "/reddit/offices")).andRespond(withSuccess(noOffices, MediaType.APPLICATION_JSON));
        IngestionService sync = TestIngestion.service(context, new GreenhouseClient(greenhouse.build()));

        List<EmailMessage> inbox = new ArrayList<>();
        AlertSender sender = new AlertSender(outbox, emails, inbox::add,
                new AlertSenderProperties(Duration.ofMinutes(10), 3, Duration.ZERO), clock, meters);
        double sentBefore = meters.get("alerts.sent").counter().count();

        sync.syncAll();
        sender.sendDue();
        assertThat(inbox).isEmpty();

        sync.syncAll();
        assertThat(meters.get("alerts.pending").gauge().value()).isEqualTo(1);
        sender.sendDue();
        sender.sendDue();

        server.verify();
        assertThat(inbox).singleElement().satisfies(email -> {
            assertThat(email.to()).isEqualTo("ada@example.com");
            assertThat(email.subject()).isEqualTo("New job: Software Engineer, New Grad at Reddit");
            assertThat(email.text()).contains("https://job-boards.greenhouse.io/reddit/jobs/9000001")
                    .doesNotContain("Analytics Engineer", "Agency Partner Manager", "Account Executive");
        });
        assertThat(jdbc.sql("SELECT status FROM notification_log").query(String.class).list()).containsExactly("SENT");
        assertThat(meters.get("alerts.sent").counter().count() - sentBefore).isEqualTo(1);
        assertThat(meters.get("alerts.pending").gauge().value()).isZero();
    }
}
