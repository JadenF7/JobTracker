package com.jobtracker.ingestion;

public record SyncFinished(int companiesSynced, int companiesFailed) {
}
