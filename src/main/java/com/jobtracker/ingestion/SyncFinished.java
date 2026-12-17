package com.jobtracker.ingestion;

/**
 * @param companiesSynced  boards whose jobs were fetched and written
 * @param companiesFailed  boards that could not be fetched or written
 * @param companiesSkipped boards that came back empty after a non-empty run and were left untouched
 */
public record SyncFinished(int companiesSynced, int companiesFailed, int companiesSkipped) {

    public SyncFinished(int companiesSynced, int companiesFailed) {
        this(companiesSynced, companiesFailed, 0);
    }
}
