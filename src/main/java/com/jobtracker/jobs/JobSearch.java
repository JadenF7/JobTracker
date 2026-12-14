package com.jobtracker.jobs;

import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Service
public class JobSearch {

    private static final Limit PAGE_SIZE = Limit.of(100);

    private final JobPostingRepository postings;
    private final CompanyRepository companies;

    JobSearch(JobPostingRepository postings, CompanyRepository companies) {
        this.postings = postings;
        this.companies = companies;
    }

    public List<JobListItem> search(JobFilter filter) {
        return postings.search(filter.rolesToShow(), filter.levelsToShow(), filter.remoteOnly(),
                filter.postedSince(Instant.now()), PAGE_SIZE);
    }

    public Optional<JobListItem> find(long id) {
        return postings.findItem(id);
    }

    public boolean isOpen(long id) {
        return postings.findById(id).map(JobPosting::isActive).orElse(false);
    }

    public Optional<JobListItem> findByUrl(String url) {
        return postings.findItemsByUrl(url, Limit.of(1)).stream().findFirst();
    }

    public Optional<JobListItem> findOnBoard(Source source, String boardSlug, String externalId) {
        return postings.findItemOnBoard(source, boardSlug, externalId);
    }

    public Optional<JobListItem> findBySourceAndExternalId(Source source, String externalId) {
        return postings.findItemsBySourceAndExternalId(source, externalId, Limit.of(1)).stream().findFirst();
    }

    public Optional<String> companyName(Source source, String boardSlug) {
        return companies.findFirstBySourceAndBoardSlugIgnoreCase(source, boardSlug).map(Company::getName);
    }
}
