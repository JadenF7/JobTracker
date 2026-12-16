package com.jobtracker.ingestion.ashby;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
record AshbyResponse(List<Job> jobs) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Job(String id, String title, String location, String jobUrl, String workplaceType,
               Instant publishedAt, Boolean isListed) {

        boolean listed() {
            return !Boolean.FALSE.equals(isListed);
        }
    }
}
