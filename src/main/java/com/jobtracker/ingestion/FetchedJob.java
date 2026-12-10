package com.jobtracker.ingestion;

import java.time.Instant;

public record FetchedJob(String externalId, String title, String location, boolean remote, String url,
                         Instant postedAt) {}
