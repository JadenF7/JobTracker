package com.jobtracker.ingestion.lever;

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

class LeverClientTest {

    private static final String BASE_URL = "https://api.lever.co/v0/postings";
    private static final String ACME_JOBS = BASE_URL + "/acme?mode=json";

    private final Company acme = new Company("Acme", Source.LEVER, "acme");

    private MockRestServiceServer server;
    private LeverClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE_URL);
        server = MockRestServiceServer.bindTo(builder).build();
        client = new LeverClient(builder.build());
    }

    @Test
    void mapsASavedRealResponse() {
        server.expect(requestTo(ACME_JOBS))
                .andRespond(withSuccess(new ClassPathResource("lever/jobs.json"), MediaType.APPLICATION_JSON));

        List<FetchedJob> jobs = client.fetchJobs(acme);

        assertThat(jobs).usingRecursiveFieldByFieldElementComparatorIgnoringFields("provider").containsExactly(
                new FetchedJob("0ccbe620-a3ef-41d1-a5c4-68e56b3c91d0", "American Tech Fellowship",
                        "North America", true,
                        "https://jobs.lever.co/palantir/0ccbe620-a3ef-41d1-a5c4-68e56b3c91d0",
                        Instant.ofEpochMilli(1750119374985L)),
                new FetchedJob("93b9a474-0e4e-4214-9c9a-974496478068",
                        "Artist & Label Partnerships Manager - GSA (15-month fixed-term)", "Berlin", false,
                        "https://jobs.lever.co/spotify/93b9a474-0e4e-4214-9c9a-974496478068",
                        Instant.ofEpochMilli(1792602675772L)),
                new FetchedJob("cf13d272-92ac-407d-89bf-7f20d20f7961",
                        "Account Executive - Enterprise, Spotify Technology", "New York, NY", true,
                        "https://jobs.lever.co/spotify/cf13d272-92ac-407d-89bf-7f20d20f7961",
                        Instant.ofEpochMilli(1792767393133L)),
                new FetchedJob("6ed76ce8-4156-4b60-b120-403538bd66cd", "Administrative Business Partner",
                        "Singapore, Singapore", false,
                        "https://jobs.lever.co/palantir/6ed76ce8-4156-4b60-b120-403538bd66cd",
                        Instant.ofEpochMilli(1786469891368L)));
        server.verify();
    }

    @Test
    void passesCountryAndEveryLocationOnToTheLocationResolver() {
        server.expect(requestTo(ACME_JOBS))
                .andRespond(withSuccess(new ClassPathResource("lever/jobs.json"), MediaType.APPLICATION_JSON));

        List<FetchedJob> jobs = client.fetchJobs(acme);
        LocationResolution berlin = LocationResolver.resolve(jobs.get(1).location(), jobs.get(1).provider());
        LocationResolution twoCities = LocationResolver.resolve(jobs.get(2).location(), jobs.get(2).provider());

        assertThat(berlin.locations()).extracting(ResolvedLocation::countryCode, ResolvedLocation::city)
                .containsExactly(tuple("DE", "Berlin"));
        assertThat(berlin.workplace()).isEqualTo(WorkplaceType.ON_SITE);
        assertThat(twoCities.locations()).extracting(ResolvedLocation::regionCode).containsExactly("NY", "CA");
    }

    @Test
    void unspecifiedWorkplaceTypeFallsBackToLocationText() {
        var posting = new LeverResponse.Posting("id-1", "Engineer",
                new LeverResponse.Categories("Remote, US", null), "unspecified", "https://example.com/1", null, null);

        assertThat(LeverClient.toFetchedJob(posting).remote()).isTrue();
    }

    @Test
    void emptyBoardReturnsEmptyList() {
        server.expect(requestTo(ACME_JOBS)).andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

        assertThat(client.fetchJobs(acme)).isEmpty();
    }

    @Test
    void objectInsteadOfArrayThrowsInsteadOfLookingEmpty() {
        server.expect(requestTo(ACME_JOBS))
                .andRespond(withSuccess("{\"ok\": false}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.fetchJobs(acme)).isInstanceOf(RestClientException.class);
    }

    @Test
    void missingBoardThrowsNotFound() {
        server.expect(requestTo(ACME_JOBS)).andRespond(withStatus(HttpStatus.NOT_FOUND)
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"ok\":false,\"error\":\"Document not found\"}"));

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
        server.expect(requestTo(BASE_URL + "/veeva/fe7921e2-83a4-45ea-a217-68958446d4b8"))
                .andRespond(withSuccess(new ClassPathResource("lever/job.json"), MediaType.APPLICATION_JSON));

        assertThat(client.fetchJob("veeva", "fe7921e2-83a4-45ea-a217-68958446d4b8")).get()
                .usingRecursiveComparison().ignoringFields("provider").isEqualTo(
                new FetchedJob("fe7921e2-83a4-45ea-a217-68958446d4b8",
                        "Associate Consultant - Agentic CRM Implementation (Entry-Level)", "United Kingdom - London",
                        false, "https://jobs.lever.co/veeva/fe7921e2-83a4-45ea-a217-68958446d4b8",
                        Instant.ofEpochMilli(1797015650389L)));
    }

    @Test
    void aJobThatNoLongerExistsIsEmpty() {
        server.expect(requestTo(BASE_URL + "/veeva/00000000-0000-0000-0000-000000000000"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThat(client.fetchJob("veeva", "00000000-0000-0000-0000-000000000000")).isEmpty();
    }
}
