package com.jobtracker.ingestion.greenhouse;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
record GreenhouseResponse(List<Job> jobs) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Job(long id, String title, @JsonProperty("absolute_url") String absoluteUrl, Location location,
               @JsonProperty("first_published") Instant firstPublished) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Location(String name) {
    }
}
