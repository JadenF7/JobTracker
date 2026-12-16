package com.jobtracker.ingestion.lever;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

final class LeverResponse {

    private LeverResponse() {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Posting(String id, @JsonProperty("text") String title, Categories categories,
                   String workplaceType, String hostedUrl, Long createdAt, String country) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Categories(String location, List<String> allLocations) {
    }
}
