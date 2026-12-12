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

    JobSearch(JobPostingRepository postings) {
        this.postings = postings;
    }

    public List<JobListItem> search(JobFilter filter) {
        return postings.search(filter.rolesToShow(), filter.levelsToShow(), filter.remoteOnly(),
                filter.postedSince(Instant.now()), PAGE_SIZE);
    }

    public Optional<JobListItem> find(long id) {
        return postings.findItem(id);
    }
}
