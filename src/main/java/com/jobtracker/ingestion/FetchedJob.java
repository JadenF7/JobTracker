package com.jobtracker.ingestion;

public record FetchedJob(String externalId, String title, String location, boolean remote, String url) {}
