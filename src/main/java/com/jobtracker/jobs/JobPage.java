package com.jobtracker.jobs;

import java.util.List;

public record JobPage(List<JobListItem> jobs, long total, JobCursor next, boolean continued) {

    public JobPage {
        jobs = List.copyOf(jobs);
    }

    public boolean hasMore() {
        return next != null;
    }
}
