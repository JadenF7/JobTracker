package com.jobtracker.ingestion;

import com.jobtracker.jobs.Company;
import com.jobtracker.jobs.Source;

import java.util.List;
import java.util.Optional;

public interface JobSource {

    Source source();

    List<FetchedJob> fetchJobs(Company company);

    default FetchedBoard fetchBoard(Company company) {
        List<FetchedJob> jobs = fetchJobs(company);
        return new FetchedBoard(jobs, jobs.size());
    }

    Optional<FetchedJob> fetchJob(String boardSlug, String externalId);
}
