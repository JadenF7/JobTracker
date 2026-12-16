package com.jobtracker.ingestion.ashby;

import com.jobtracker.ingestion.FetchedBoard;
import com.jobtracker.ingestion.FetchedJob;
import com.jobtracker.locations.LocationResolution;
import com.jobtracker.locations.LocationResolver;
import com.jobtracker.locations.ResolvedLocation;
import com.jobtracker.locations.WorkplaceType;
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
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class AshbyClientTest {

    private static final String BASE_URL = "https://api.ashbyhq.com/posting-api/job-board";
    private static final String ACME_JOBS = BASE_URL + "/acme";
    private static final String OPENAI_JOB = "https://jobs.ashbyhq.com/openai/";

    private final Company acme = new Company("Acme", Source.ASHBY, "acme");

    private MockRestServiceServer server;
    private AshbyClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE_URL);
        server = MockRestServiceServer.bindTo(builder).build();
        client = new AshbyClient(builder.build());
    }

    @Test
    void mapsASavedRealResponse() {
        server.expect(requestTo(ACME_JOBS))
                .andRespond(withSuccess(new ClassPathResource("ashby/jobs.json"), MediaType.APPLICATION_JSON));

        List<FetchedJob> jobs = client.fetchJobs(acme);

        assertThat(jobs).usingRecursiveFieldByFieldElementComparatorIgnoringFields("provider").containsExactly(
                new FetchedJob("c414f15f-60c4-40b5-a896-d2ad6c7f4415", "Senior Technical Program Manager - Security",
                        "US - Remote", true, OPENAI_JOB + "c414f15f-60c4-40b5-a896-d2ad6c7f4415",
                        Instant.parse("2026-06-25T17:30:54.205Z")),
                new FetchedJob("fc5bbc77-a30c-4e7a-9acc-8a2e748545b4", "Data Engineer",
                        "San Francisco", false, OPENAI_JOB + "fc5bbc77-a30c-4e7a-9acc-8a2e748545b4",
                        Instant.parse("2023-09-26T22:34:48.884Z")),
                new FetchedJob("3f99bfef-5b1a-48ea-aed0-2dbd57b12722", "Firmware Engineer, Robotics",
                        "San Francisco", false, OPENAI_JOB + "3f99bfef-5b1a-48ea-aed0-2dbd57b12722",
                        Instant.parse("2026-11-12T05:32:21.658Z")),
                new FetchedJob("240d459b-696d-43eb-8497-fab3e56ecd9b", "Research Engineer",
                        "San Francisco", false, OPENAI_JOB + "240d459b-696d-43eb-8497-fab3e56ecd9b",
                        Instant.parse("2025-04-05T00:03:20.653Z")));
        server.verify();
    }

    @Test
    void passesEveryAddressOnToTheLocationResolver() {
        server.expect(requestTo(ACME_JOBS))
                .andRespond(withSuccess(new ClassPathResource("ashby/jobs.json"), MediaType.APPLICATION_JSON));

        FetchedJob remote = client.fetchJobs(acme).getFirst();
        LocationResolution resolution = LocationResolver.resolve(remote.location(), remote.provider());

        assertThat(remote.provider().addresses()).hasSize(4);
        assertThat(resolution.locations()).extracting(ResolvedLocation::countryCode, ResolvedLocation::regionCode)
                .containsExactly(tuple("US", "NY"), tuple("US", "WA"), tuple("US", "DC"));
        assertThat(resolution.workplace()).isEqualTo(WorkplaceType.REMOTE);
    }

    @Test
    void missingWorkplaceTypeFallsBackToLocationText() {
        var job = new AshbyResponse.Job("id-1", "Engineer", "Remote - US", "https://example.com/1", null, null, null,
                null, null);

        assertThat(AshbyClient.toFetchedJob(job).remote()).isTrue();
    }

    @Test
    void boardIngestionSkipsUnlistedJobsButDirectLinksStillFindThem() {
        String board = """
                {"jobs": [
                  {"id": "listed", "title": "Backend Engineer", "jobUrl": "https://jobs.ashbyhq.com/acme/listed", "isListed": true},
                  {"id": "unlisted", "title": "Confidential Engineer", "jobUrl": "https://jobs.ashbyhq.com/acme/unlisted", "isListed": false},
                  {"id": "unstated", "title": "Data Engineer", "jobUrl": "https://jobs.ashbyhq.com/acme/unstated"}
                ]}""";
        server.expect(requestTo(ACME_JOBS)).andRespond(withSuccess(board, MediaType.APPLICATION_JSON));
        server.expect(requestTo(ACME_JOBS)).andRespond(withSuccess(board, MediaType.APPLICATION_JSON));

        assertThat(client.fetchJobs(acme)).extracting(FetchedJob::externalId).containsExactly("listed", "unstated");
        assertThat(client.fetchJob("acme", "unlisted")).map(FetchedJob::title).contains("Confidential Engineer");
        server.verify();
    }

    @Test
    void aBoardOfOnlyUnlistedJobsSaysTheProviderStillSentThem() {
        server.expect(requestTo(ACME_JOBS)).andRespond(withSuccess("""
                {"jobs": [
                  {"id": "a", "title": "Engineer", "jobUrl": "https://jobs.ashbyhq.com/acme/a", "isListed": false},
                  {"id": "b", "title": "Designer", "jobUrl": "https://jobs.ashbyhq.com/acme/b", "isListed": false}
                ]}""", MediaType.APPLICATION_JSON));

        FetchedBoard board = client.fetchBoard(acme);

        assertThat(board.jobs()).isEmpty();
        assertThat(board.returned()).isEqualTo(2);
    }

    @Test
    void emptyBoardReturnsEmptyList() {
        server.expect(requestTo(ACME_JOBS))
                .andRespond(withSuccess("{\"apiVersion\": \"1\", \"jobs\": []}", MediaType.APPLICATION_JSON));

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
    void findsOneJobInTheBoardBecauseAshbyHasNoSingleJobEndpoint() {
        server.expect(requestTo(ACME_JOBS))
                .andRespond(withSuccess(new ClassPathResource("ashby/jobs.json"), MediaType.APPLICATION_JSON));

        assertThat(client.fetchJob("acme", "FC5BBC77-A30C-4E7A-9ACC-8A2E748545B4")).get()
                .usingRecursiveComparison().ignoringFields("provider").isEqualTo(
                new FetchedJob("fc5bbc77-a30c-4e7a-9acc-8a2e748545b4", "Data Engineer", "San Francisco", false,
                        OPENAI_JOB + "fc5bbc77-a30c-4e7a-9acc-8a2e748545b4", Instant.parse("2023-09-26T22:34:48.884Z")));
    }

    @Test
    void aJobMissingFromTheBoardIsEmpty() {
        server.expect(requestTo(ACME_JOBS))
                .andRespond(withSuccess(new ClassPathResource("ashby/jobs.json"), MediaType.APPLICATION_JSON));

        assertThat(client.fetchJob("acme", "00000000-0000-0000-0000-000000000000")).isEmpty();
    }

    @Test
    void aBoardThatNoLongerExistsIsEmpty() {
        server.expect(requestTo(ACME_JOBS)).andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThat(client.fetchJob("acme", "fc5bbc77-a30c-4e7a-9acc-8a2e748545b4")).isEmpty();
    }
}
