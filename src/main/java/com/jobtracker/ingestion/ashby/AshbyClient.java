package com.jobtracker.ingestion.ashby;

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
public class AshbyClient implements JobSource {

    private final RestClient restClient;

    public AshbyClient(@Qualifier("ashbyRestClient") RestClient restClient) {
        this.restClient = restClient;
    }

    @Override
    public Source source() {
        return Source.ASHBY;
    }

    @Override
    public List<FetchedJob> fetchJobs(Company company) {
        AshbyResponse response = restClient.get()
                .uri("/{board}", company.getBoardSlug())
                .retrieve()
                .body(AshbyResponse.class);

        if (response == null || response.jobs() == null) {
            throw new RestClientException("Ashby returned no job list for " + company.getBoardSlug());
        }
        return response.jobs().stream().map(AshbyClient::toFetchedJob).toList();
    }

    @Override
    public Optional<FetchedJob> fetchJob(String boardSlug, String externalId) {
        try {
            return fetchJobs(new Company(boardSlug, Source.ASHBY, boardSlug)).stream()
                    .filter(job -> job.externalId().equalsIgnoreCase(externalId))
                    .findFirst();
        } catch (HttpClientErrorException.NotFound e) {
            return Optional.empty();
        }
    }

    static FetchedJob toFetchedJob(AshbyResponse.Job job) {
        String location = blankToNull(job.location());
        return new FetchedJob(job.id(), job.title().strip(), location,
                isRemote(job.workplaceType(), location), job.jobUrl(), job.publishedAt());
    }

    private static boolean isRemote(String workplaceType, String location) {
        if (workplaceType != null) {
            return "Remote".equals(workplaceType);
        }
        return location != null && location.toLowerCase(Locale.ROOT).contains("remote");
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
