package com.jobtracker.tracker;

import com.jobtracker.jobs.JobListItem;

public record TrackPreview(JobListItem job, boolean open, Long applicationId) {
}
