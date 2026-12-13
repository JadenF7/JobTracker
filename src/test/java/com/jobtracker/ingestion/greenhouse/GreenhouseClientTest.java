package com.jobtracker.ingestion.greenhouse;

import com.jobtracker.ingestion.FetchedJob;
import com.jobtracker.jobs.Company;
import com.jobtracker.jobs.Source;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class GreenhouseClientTest {

    private static final String BASE_URL = "https://boards-api.greenhouse.io/v1/boards";
    private static final String ACME_JOBS = BASE_URL + "/acme/jobs";

    private final Company acme = new Company("Acme", Source.GREENHOUSE, "acme");

    private MockRestServiceServer server;
    private GreenhouseClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE_URL);
        server = MockRestServiceServer.bindTo(builder).build();
        client = new GreenhouseClient(builder.build());
    }

    @Test
    void mapsASavedRealResponse() {
        server.expect(requestTo(ACME_JOBS))
                .andRespond(withSuccess(new ClassPathResource("greenhouse/jobs.json"), MediaType.APPLICATION_JSON));

        assertThat(client.fetchJobs(acme)).containsExactly(
                new FetchedJob("8153017", "Account Executive, Mid-Market (DACH)", "Amsterdam, Netherlands",
                        false, "https://job-boards.greenhouse.io/reddit/jobs/8153017",
                        Instant.parse("2026-10-07T09:26:26Z")),
                new FetchedJob("8282760", "Analytics Engineer", "Remote - United States",
                        true, "https://job-boards.greenhouse.io/reddit/jobs/8282760",
                        Instant.parse("2026-10-14T22:03:16Z")),
                new FetchedJob("8337323", "Agency Partner Manager", null,
                        false, "https://job-boards.greenhouse.io/reddit/jobs/8337323",
                        Instant.parse("2026-11-04T23:43:38Z")));
        server.verify();
    }

    @Test
    void emptyBoardReturnsEmptyList() {
        server.expect(requestTo(ACME_JOBS))
                .andRespond(withSuccess("{\"jobs\": [], \"meta\": {\"total\": 0}}", MediaType.APPLICATION_JSON));

        assertThat(client.fetchJobs(acme)).isEmpty();
    }

    @Test
    void responseWithoutJobListThrowsInsteadOfLookingEmpty() {
        server.expect(requestTo(ACME_JOBS)).andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.fetchJobs(acme)).isInstanceOf(RestClientException.class);
    }

    @Test
    void missingBoardThrowsNotFound() {
        server.expect(requestTo(ACME_JOBS)).andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThatThrownBy(() -> client.fetchJobs(acme)).isInstanceOf(HttpClientErrorException.NotFound.class);
    }

    @Test
    void rateLimitThrows() {
        server.expect(requestTo(ACME_JOBS)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));

        assertThatThrownBy(() -> client.fetchJobs(acme)).isInstanceOf(HttpClientErrorException.TooManyRequests.class);
    }

    @Test
    void serverErrorThrows() {
        server.expect(requestTo(ACME_JOBS)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThatThrownBy(() -> client.fetchJobs(acme)).isInstanceOf(HttpServerErrorException.class);
    }

    @Test
    void fetchesOneJobFromASavedRealResponse() {
        server.expect(requestTo(BASE_URL + "/coinbase/jobs/8477646"))
                .andRespond(withSuccess(new ClassPathResource("greenhouse/job.json"), MediaType.APPLICATION_JSON));

        assertThat(client.fetchJob("coinbase", "8477646")).contains(
                new FetchedJob("8477646", "Senior Technical Program Manager, Onboarding, Growth & Yield",
                        "Remote - USA", true, "https://www.coinbase.com/careers/positions/8477646?gh_jid=8477646",
                        Instant.parse("2026-12-12T18:22:10Z")));
    }

    @Test
    void aJobThatNoLongerExistsIsEmpty() {
        server.expect(requestTo(BASE_URL + "/coinbase/jobs/1")).andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThat(client.fetchJob("coinbase", "1")).isEmpty();
    }
}
