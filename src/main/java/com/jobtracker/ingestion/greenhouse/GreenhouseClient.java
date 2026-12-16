package com.jobtracker.ingestion.greenhouse;

import com.jobtracker.ingestion.FetchedJob;
import com.jobtracker.ingestion.JobSource;
import com.jobtracker.jobs.Company;
import com.jobtracker.jobs.Source;
import com.jobtracker.locations.ProviderData;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Component
public class GreenhouseClient implements JobSource {

    private static final Logger log = LoggerFactory.getLogger(GreenhouseClient.class);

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
        Optional<Map<Long, List<String>>> offices = offices(company.getBoardSlug());
        return response.jobs().stream()
                .map(job -> withOffices(toFetchedJob(job), offices.map(byJob -> ProviderData.greenhouse(
                        byJob.getOrDefault(job.id(), List.of()))).orElseGet(ProviderData::greenhouseWithoutOffices)))
                .toList();
    }

    Optional<Map<Long, List<String>>> offices(String boardSlug) {
        try {
            GreenhouseResponse.Offices response = restClient.get()
                    .uri("/{board}/offices", boardSlug)
                    .retrieve()
                    .body(GreenhouseResponse.Offices.class);
            if (response == null || response.offices() == null) {
                log.info("No office data for {}: the response had no office list", boardSlug);
                return Optional.empty();
            }
            return Optional.of(officeNamesByJob(response.offices()));
        } catch (RestClientException e) {
            log.info("No office data for {}: {}", boardSlug, e.getMessage());
            return Optional.empty();
        }
    }

    static Map<Long, List<String>> officeNamesByJob(List<GreenhouseResponse.Office> offices) {
        Map<Long, GreenhouseResponse.Office> byId = new HashMap<>();
        offices.forEach(office -> byId.put(office.id(), office));
        Map<Long, Set<Long>> officesByJob = new HashMap<>();
        for (GreenhouseResponse.Office office : offices) {
            if (office.departments() == null) {
                continue;
            }
            for (GreenhouseResponse.Department department : office.departments()) {
                if (department.jobs() != null) {
                    department.jobs().forEach(job -> officesByJob
                            .computeIfAbsent(job.id(), id -> new LinkedHashSet<>()).add(office.id()));
                }
            }
        }
        Map<Long, List<String>> names = new HashMap<>();
        officesByJob.forEach((jobId, ids) -> {
            Set<Long> leaves = new LinkedHashSet<>(ids);
            ids.forEach(id -> leaves.removeAll(ancestors(byId, id)));
            names.put(jobId, leaves.stream().map(id -> officeName(byId, id)).toList());
        });
        return names;
    }

    private static List<Long> ancestors(Map<Long, GreenhouseResponse.Office> byId, long id) {
        List<Long> chain = new ArrayList<>();
        GreenhouseResponse.Office office = byId.get(id);
        while (office != null && office.parentId() != null && chain.size() < 10) {
            chain.add(office.parentId());
            office = byId.get(office.parentId());
        }
        return chain;
    }

    private static String officeName(Map<Long, GreenhouseResponse.Office> byId, long id) {
        List<String> parts = new ArrayList<>();
        parts.add(label(byId.get(id)));
        ancestors(byId, id).forEach(ancestor -> parts.add(label(byId.get(ancestor))));
        return String.join(", ", parts.stream().filter(part -> !part.isBlank()).toList());
    }

    private static String label(GreenhouseResponse.Office office) {
        if (office == null) {
            return "";
        }
        String location = blankToNull(office.location());
        String name = blankToNull(office.name());
        if (location != null && location.length() == 2 && name != null) {
            return name + ", " + location;
        }
        return location != null ? location : name == null ? "" : name;
    }

    private static FetchedJob withOffices(FetchedJob job, ProviderData provider) {
        return new FetchedJob(job.externalId(), job.title(), job.location(), job.remote(), job.url(),
                job.postedAt(), provider);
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
