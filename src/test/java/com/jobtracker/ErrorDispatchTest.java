package com.jobtracker;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

/** Goes through a real server, so errors take the same route to the error page that they take in production. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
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
class ErrorDispatchTest {

    @LocalServerPort
    private int port;

    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void aMissingFileShowsTheNotFoundPage() throws Exception {
        HttpResponse<String> response = get("/js/missing.js");

        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(response.body()).contains("We couldn't find that page", "Go to the jobs page")
                .doesNotContain("Whitelabel");
    }

    @Test
    void aBadFilterLinkShowsTheBadRequestPage() throws Exception {
        HttpResponse<String> response = get("/?workplace=UNKNOWN");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.body()).contains("We couldn't process that request").doesNotContain("Whitelabel",
                "InvalidFilterException");
    }

    private HttpResponse<String> get(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Accept", "text/html").build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
