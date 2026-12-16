package com.jobtracker.ingestion.ashby;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
record AshbyResponse(List<Job> jobs) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Job(String id, String title, String location, String jobUrl, String workplaceType,
               Instant publishedAt, Boolean isListed, Address address, List<Secondary> secondaryLocations) {

        boolean listed() {
            return !Boolean.FALSE.equals(isListed);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Secondary(String location, Address address) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Address(Address postalAddress, String addressCountry, String addressRegion, String addressLocality) {

        Address postal() {
            return postalAddress != null ? postalAddress : this;
        }
    }
}
