package com.jobtracker.ingestion.ashby;

import com.jobtracker.ingestion.FetchedBoard;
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
        return fetchBoard(company).jobs();
    }

    @Override
    public FetchedBoard fetchBoard(Company company) {
        List<AshbyResponse.Job> all = allJobs(company.getBoardSlug());
        List<FetchedJob> listed = all.stream()
                .filter(AshbyResponse.Job::listed)
                .map(AshbyClient::toFetchedJob)
                .toList();
        return new FetchedBoard(listed, all.size());
    }

    @Override
    public Optional<FetchedJob> fetchJob(String boardSlug, String externalId) {
        try {
            return allJobs(boardSlug).stream()
                    .filter(job -> job.id().equalsIgnoreCase(externalId))
                    .findFirst()
                    .map(AshbyClient::toFetchedJob);
        } catch (HttpClientErrorException.NotFound e) {
            return Optional.empty();
        }
    }

    private List<AshbyResponse.Job> allJobs(String boardSlug) {
        AshbyResponse response = restClient.get()
                .uri("/{board}", boardSlug)
                .retrieve()
                .body(AshbyResponse.class);

        if (response == null || response.jobs() == null) {
            throw new RestClientException("Ashby returned no job list for " + boardSlug);
        }
        return response.jobs();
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
