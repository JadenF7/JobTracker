package com.jobtracker.ingestion.greenhouse;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
record GreenhouseResponse(List<Job> jobs) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Job(long id, String title, @JsonProperty("absolute_url") String absoluteUrl, Location location) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Location(String name) {
    }
}
