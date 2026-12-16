package com.jobtracker.jobs;

import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Service
public class JobSearch {

    static final int PAGE_SIZE = 50;

    private final JobPostingRepository postings;
    private final CompanyRepository companies;

    JobSearch(JobPostingRepository postings, CompanyRepository companies) {
        this.postings = postings;
        this.companies = companies;
    }

    public JobPage search(JobFilter filter, JobCursor after) {
        Instant postedSince = filter.postedSince(Instant.now());
        List<JobListItem> rows = postings.search(filter.rolesToShow(), filter.levelsToShow(), filter.remoteOnly(),
                postedSince, after == null ? null : after.sortedAt(), after == null ? 0 : after.id(),
                Limit.of(PAGE_SIZE + 1));
        boolean more = rows.size() > PAGE_SIZE;
        List<JobListItem> page = more ? rows.subList(0, PAGE_SIZE) : rows;
        long total = postings.countMatching(filter.rolesToShow(), filter.levelsToShow(), filter.remoteOnly(),
                postedSince);
        return new JobPage(page, total, more ? JobCursor.after(page.getLast()) : null, after != null);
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
