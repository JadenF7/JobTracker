package com.jobtracker.ingestion.greenhouse;

import com.jobtracker.ingestion.FetchedJob;
import com.jobtracker.ingestion.JobSource;
import com.jobtracker.jobs.Company;
import com.jobtracker.jobs.Source;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;

import java.util.List;
import java.util.Optional;
import java.util.Locale;

@Component
public class GreenhouseClient implements JobSource {

    private final RestClient restClient;

    public GreenhouseClient(@Qualifier("greenhouseRestClient") RestClient restClient) {
        this.restClient = restClient;
    }

    @Override
    public Source source() {
        return Source.GREENHOUSE;
    }

    @Override
    public List<FetchedJob> fetchJobs(Company company) {
        GreenhouseResponse response = restClient.get()
                .uri("/{board}/jobs", company.getBoardSlug())
                .retrieve()
                .body(GreenhouseResponse.class);

        if (response == null || response.jobs() == null) {
            throw new RestClientException("Greenhouse returned no job list for " + company.getBoardSlug());
        }
        return response.jobs().stream().map(GreenhouseClient::toFetchedJob).toList();
    }

    @Override
    public Optional<FetchedJob> fetchJob(String boardSlug, String externalId) {
        try {
            GreenhouseResponse.Job job = restClient.get()
                    .uri("/{board}/jobs/{id}", boardSlug, externalId)
                    .retrieve()
                    .body(GreenhouseResponse.Job.class);
            return Optional.ofNullable(job).map(GreenhouseClient::toFetchedJob);
        } catch (HttpClientErrorException.NotFound e) {
            return Optional.empty();
        }
    }

    static FetchedJob toFetchedJob(GreenhouseResponse.Job job) {
        String location = job.location() == null ? null : blankToNull(job.location().name());
        boolean remote = location != null && location.toLowerCase(Locale.ROOT).contains("remote");
        return new FetchedJob(String.valueOf(job.id()), job.title().strip(), location, remote, job.absoluteUrl(),
                job.firstPublished());
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
