package com.jobtracker;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "jobtracker.ingestion.enabled=false",
        "jobtracker.alerts.sender.enabled=false",
        "RESEND_API_KEY=",
        "jobtracker.email.delivery=LOG",
        "JOBTRACKER_BASE_URL=http://localhost:8080",
        "JOBTRACKER_EMAIL_FROM=JobTracker <test@example.com>",
        "GOOGLE_CLIENT_ID=test-client-id",
        "GOOGLE_CLIENT_SECRET=test-client-secret",
        "management.server.port=0"
})
@Import(TestcontainersConfiguration.class)
class ManagementServerTest {

    private final RestClient http = RestClient.builder()
            .requestFactory(new JdkClientHttpRequestFactory(HttpClient.newHttpClient()))
            .build();

    @LocalServerPort
    private int appPort;
    @LocalManagementPort
    private int managementPort;
    @Autowired
    private Environment environment;

    @ParameterizedTest
    @ValueSource(strings = {"alerts.sent", "alerts.pending", "alerts.failed?tag=outcome:gave_up"})
    void theManagementPortServesAlertMetricsWithoutSignIn(String metric) {
        Response response = get(managementPort, "/actuator/metrics/" + metric);

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.body()).contains("\"name\":\"" + metric.replaceAll("\\?.*", "") + "\"");
    }

    @Test
    void theManagementPortOnlyListensOnThisMachine() {
        assertThat(environment.getProperty("management.server.address")).isEqualTo("127.0.0.1");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/actuator/metrics", "/actuator/metrics/alerts.sent", "/actuator/health"})
    void theAppPortServesNoActuatorEndpoints(String path) {
        Response response = get(appPort, path);

        assertThat(response.status()).isEqualTo(302);
        assertThat(response.location()).endsWith("/oauth2/authorization/google");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/livez", "/readyz"})
    void theAppPortKeepsPublicHealthChecksForTheHost(String path) {
        Response response = get(appPort, path);

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.body()).contains("\"status\":\"UP\"");
    }

    private Response get(int port, String path) {
        return http.get().uri("http://localhost:" + port + path)
                .exchange((request, response) -> new Response(response.getStatusCode().value(),
                        response.getHeaders().getFirst(HttpHeaders.LOCATION),
                        new String(response.getBody().readAllBytes())));
    }

    private record Response(int status, String location, String body) {
    }
}
