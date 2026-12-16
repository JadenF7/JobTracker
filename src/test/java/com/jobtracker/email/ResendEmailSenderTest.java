package com.jobtracker.email;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class ResendEmailSenderTest {

    private static final EmailProperties PROPERTIES = new EmailProperties("re_test_key", "JobTracker <onboarding@resend.dev>", EmailDelivery.RESEND);
    private static final EmailMessage MESSAGE = new EmailMessage("ada@example.com", "New job: Engineer at Acme",
            "<p>Engineer</p>", "Engineer", Map.of(), "alerts/1/abc");

    private MockRestServiceServer server;
    private EmailSender sender;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        sender = new EmailConfig().emailSender(PROPERTIES, EmailConfig.resendDefaults(builder, PROPERTIES).build());
    }

    @Test
    void postsTheEmailWithTheKeyAndAnIdempotencyKey() {
        server.expect(requestTo("https://api.resend.com/emails"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer re_test_key"))
                .andExpect(header("Idempotency-Key", "alerts/1/abc"))
                .andExpect(content().json("""
                        {"from": "JobTracker <onboarding@resend.dev>",
                         "to": ["ada@example.com"],
                         "subject": "New job: Engineer at Acme",
                         "html": "<p>Engineer</p>",
                         "text": "Engineer"}""", true))
                .andRespond(withSuccess("{\"id\": \"49a3999c\"}", MediaType.APPLICATION_JSON));

        sender.send(MESSAGE);

        server.verify();
    }

    @Test
    void headersAreSentAlongWithTheEmail() {
        EmailMessage message = new EmailMessage("ada@example.com", "New job", "<p>Engineer</p>", "Engineer",
                Map.of("List-Unsubscribe", "<https://jobtracker.example/unsubscribe?token=abc>",
                        "List-Unsubscribe-Post", "List-Unsubscribe=One-Click"), "alerts/1/abc");
        server.expect(requestTo("https://api.resend.com/emails"))
                .andExpect(content().json("""
                        {"headers": {"List-Unsubscribe": "<https://jobtracker.example/unsubscribe?token=abc>",
                                     "List-Unsubscribe-Post": "List-Unsubscribe=One-Click"}}"""))
                .andRespond(withSuccess("{\"id\": \"49a3999c\"}", MediaType.APPLICATION_JSON));

        sender.send(message);

        server.verify();
    }

    @Test
    void aServerErrorIsAFailure() {
        server.expect(requestTo("https://api.resend.com/emails")).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThatThrownBy(() -> sender.send(MESSAGE)).isInstanceOf(EmailSendException.class);
    }

    @Test
    void aRejectedRequestIsAFailure() {
        server.expect(requestTo("https://api.resend.com/emails")).andRespond(withStatus(HttpStatus.UNPROCESSABLE_CONTENT));

        assertThatThrownBy(() -> sender.send(MESSAGE)).isInstanceOf(EmailSendException.class);
    }

    @Test
    void tooManyRequestsIsARateLimitWithItsRetryAfter() {
        HttpHeaders headers = new HttpHeaders();
        headers.add("retry-after", "30");
        server.expect(requestTo("https://api.resend.com/emails"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).headers(headers)
                        .body("{\"name\": \"rate_limit_exceeded\"}").contentType(MediaType.APPLICATION_JSON));

        EmailRateLimitedException e = catchThrowableOfType(EmailRateLimitedException.class, () -> sender.send(MESSAGE));

        assertThat(e.retryAfter()).contains(Duration.ofSeconds(30));
    }

    @Test
    void aQuotaErrorWithoutRetryAfterIsStillARateLimit() {
        server.expect(requestTo("https://api.resend.com/emails"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS)
                        .body("{\"name\": \"daily_quota_exceeded\"}").contentType(MediaType.APPLICATION_JSON));

        EmailRateLimitedException e = catchThrowableOfType(EmailRateLimitedException.class, () -> sender.send(MESSAGE));

        assertThat(e.retryAfter()).isEmpty();
    }

    @Test
    void theDailyQuotaIsRecognised() {
        respond(HttpStatus.TOO_MANY_REQUESTS, "daily_quota_exceeded");

        assertThat(catchThrowableOfType(EmailRateLimitedException.class, () -> sender.send(MESSAGE)).limit())
                .isEqualTo(EmailRateLimitedException.Limit.DAILY_QUOTA);
    }

    @Test
    void theMonthlyQuotaIsRecognised() {
        respond(HttpStatus.TOO_MANY_REQUESTS, "monthly_quota_exceeded");

        assertThat(catchThrowableOfType(EmailRateLimitedException.class, () -> sender.send(MESSAGE)).limit())
                .isEqualTo(EmailRateLimitedException.Limit.MONTHLY_QUOTA);
    }

    @Test
    void aReusedKeyWithADifferentBodyMeansTheEmailWasAlreadySent() {
        respond(HttpStatus.CONFLICT, "invalid_idempotent_request");

        assertThatThrownBy(() -> sender.send(MESSAGE)).isInstanceOf(EmailAlreadySentException.class);
    }

    @Test
    void aConcurrentRequestWithTheSameKeyIsRetriedLater() {
        respond(HttpStatus.CONFLICT, "concurrent_idempotent_requests");

        assertThat(catchThrowableOfType(EmailRateLimitedException.class, () -> sender.send(MESSAGE)).limit())
                .isEqualTo(EmailRateLimitedException.Limit.REQUEST_RATE);
    }

    @Test
    void anyOtherConflictIsAnOrdinaryFailure() {
        respond(HttpStatus.CONFLICT, "something_else");

        assertThatThrownBy(() -> sender.send(MESSAGE)).isExactlyInstanceOf(EmailSendException.class);
    }

    private void respond(HttpStatus status, String errorName) {
        server.expect(requestTo("https://api.resend.com/emails"))
                .andRespond(withStatus(status).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"statusCode\": " + status.value() + ", \"name\": \"" + errorName + "\", \"message\": \"x\"}"));
    }

    @Test
    void logDeliveryNeverSendsEvenWithAKey() {
        EmailProperties logOnly = new EmailProperties("re_inherited_key", "JobTracker <onboarding@resend.dev>", EmailDelivery.LOG);
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer untouched = MockRestServiceServer.bindTo(builder).build();

        EmailSender logging = new EmailConfig().emailSender(logOnly, EmailConfig.resendDefaults(builder, logOnly).build());
        logging.send(MESSAGE);

        assertThat(logging).isInstanceOf(LoggingEmailSender.class);
        untouched.verify();
    }

    @Test
    void resendDeliveryWithoutAKeyFailsStartup() {
        EmailProperties noKey = new EmailProperties("", "JobTracker <alerts@example.com>", EmailDelivery.RESEND);
        RestClient client = EmailConfig.resendDefaults(RestClient.builder(), noKey).build();

        assertThatIllegalStateException()
                .isThrownBy(() -> new EmailConfig().emailSender(noKey, client))
                .withMessageContaining("RESEND_API_KEY is not set");
    }

    @Test
    void deliveryDefaultsToResend() {
        assertThat(new EmailProperties("key", "JobTracker <alerts@example.com>", null).delivery())
                .isEqualTo(EmailDelivery.RESEND);
    }
}
