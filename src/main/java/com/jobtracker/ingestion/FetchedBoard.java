package com.jobtracker.ingestion;

import java.util.List;

public record FetchedBoard(List<FetchedJob> jobs, int returned) {

    public FetchedBoard {
        jobs = List.copyOf(jobs);
    }

    boolean providerSentNothing() {
        return returned == 0;
    }
}
