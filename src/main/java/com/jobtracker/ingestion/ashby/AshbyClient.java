package com.jobtracker.ingestion.ashby;

import com.jobtracker.ingestion.FetchedBoard;
import com.jobtracker.ingestion.FetchedJob;
import com.jobtracker.ingestion.JobSource;
import com.jobtracker.jobs.Company;
import com.jobtracker.jobs.Source;
import com.jobtracker.locations.ProviderData;
import com.jobtracker.locations.ProviderPlace;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;

import java.util.ArrayList;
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
                isRemote(job.workplaceType(), location), job.jobUrl(), job.publishedAt(),
                ProviderData.ashby(addresses(job), job.workplaceType()));
    }

    private static List<ProviderPlace> addresses(AshbyResponse.Job job) {
        List<ProviderPlace> places = new ArrayList<>();
        place(job.address()).ifPresent(places::add);
        if (job.secondaryLocations() != null) {
            for (AshbyResponse.Secondary secondary : job.secondaryLocations()) {
                place(secondary.address()).ifPresentOrElse(places::add, () -> {
                    if (secondary.location() != null && !secondary.location().isBlank()) {
                        places.add(new ProviderPlace(null, null, secondary.location().strip()));
                    }
                });
            }
        }
        return places;
    }

    private static Optional<ProviderPlace> place(AshbyResponse.Address address) {
        if (address == null) {
            return Optional.empty();
        }
        AshbyResponse.Address postal = address.postal();
        if (postal.addressCountry() == null || postal.addressCountry().isBlank()) {
            return Optional.empty();
        }
        return Optional.of(new ProviderPlace(postal.addressCountry(), postal.addressRegion(),
                postal.addressLocality()));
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
