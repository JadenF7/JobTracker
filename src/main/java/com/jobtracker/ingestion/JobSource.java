package com.jobtracker.ingestion;

import com.jobtracker.jobs.Company;
import com.jobtracker.jobs.Source;

import java.util.List;
import java.util.Optional;

public interface JobSource {

    Source source();

    List<FetchedJob> fetchJobs(Company company);

    Optional<FetchedJob> fetchJob(String boardSlug, String externalId);
}
