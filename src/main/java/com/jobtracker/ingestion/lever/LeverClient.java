package com.jobtracker.ingestion.lever;

import com.jobtracker.ingestion.FetchedJob;
import com.jobtracker.ingestion.JobSource;
import com.jobtracker.jobs.Company;
import com.jobtracker.jobs.Source;
import com.jobtracker.locations.ProviderData;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Locale;

@Component
public class LeverClient implements JobSource {

    private final RestClient restClient;

    public LeverClient(@Qualifier("leverRestClient") RestClient restClient) {
        this.restClient = restClient;
    }

    @Override
    public Source source() {
        return Source.LEVER;
    }

    @Override
    public List<FetchedJob> fetchJobs(Company company) {
        LeverResponse.Posting[] postings = restClient.get()
                .uri("/{site}?mode=json", company.getBoardSlug())
                .retrieve()
                .body(LeverResponse.Posting[].class);

        if (postings == null) {
            throw new RestClientException("Lever returned no posting list for " + company.getBoardSlug());
        }
        return Arrays.stream(postings).map(LeverClient::toFetchedJob).toList();
    }

    @Override
    public Optional<FetchedJob> fetchJob(String boardSlug, String externalId) {
        try {
            LeverResponse.Posting posting = restClient.get()
                    .uri("/{site}/{id}", boardSlug, externalId)
                    .retrieve()
                    .body(LeverResponse.Posting.class);
            return Optional.ofNullable(posting).map(LeverClient::toFetchedJob);
        } catch (HttpClientErrorException.NotFound e) {
            return Optional.empty();
        }
    }

    static FetchedJob toFetchedJob(LeverResponse.Posting posting) {
        String location = posting.categories() == null ? null : blankToNull(posting.categories().location());
        List<String> all = posting.categories() == null || posting.categories().allLocations() == null
                || posting.categories().allLocations().isEmpty()
                ? (location == null ? List.of() : List.of(location))
                : posting.categories().allLocations().stream().filter(l -> l != null && !l.isBlank()).toList();
        return new FetchedJob(posting.id(), posting.title().strip(), location,
                isRemote(posting.workplaceType(), location), posting.hostedUrl(),
                posting.createdAt() == null ? null : Instant.ofEpochMilli(posting.createdAt()),
                ProviderData.lever(posting.country(), all, posting.workplaceType()));
    }

    private static boolean isRemote(String workplaceType, String location) {
        if (workplaceType != null && !"unspecified".equals(workplaceType)) {
            return "remote".equals(workplaceType);
        }
        return location != null && location.toLowerCase(Locale.ROOT).contains("remote");
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
