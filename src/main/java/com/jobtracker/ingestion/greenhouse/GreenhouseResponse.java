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

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Offices(List<Office> offices) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Office(long id, String name, String location, @JsonProperty("parent_id") Long parentId,
                  List<Department> departments) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Department(List<JobRef> jobs) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record JobRef(long id) {
    }
}
