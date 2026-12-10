package com.jobtracker.ingestion.lever;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

final class LeverResponse {

    private LeverResponse() {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Posting(String id, @JsonProperty("text") String title, Categories categories,
                   String workplaceType, String hostedUrl, Long createdAt) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Categories(String location) {
    }
}
