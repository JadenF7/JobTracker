package com.jobtracker.ingestion;

import com.jobtracker.locations.ProviderData;

import java.time.Instant;

public record FetchedJob(String externalId, String title, String location, boolean remote, String url,
                         Instant postedAt, ProviderData provider) {

    public FetchedJob {
        provider = provider == null ? ProviderData.none() : provider;
    }

    public FetchedJob(String externalId, String title, String location, boolean remote, String url,
                      Instant postedAt) {
        this(externalId, title, location, remote, url, postedAt, ProviderData.none());
    }
}
