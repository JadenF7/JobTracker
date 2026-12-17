package com.jobtracker.labels.report;

import com.jobtracker.labels.Labels;
import com.jobtracker.locations.WorkplaceType;
import com.jobtracker.search.SearchCandidate;

import java.time.Instant;
import java.util.List;
import java.util.Set;

record PostingRow(long id, String company, String title, String location, boolean remote, Instant firstSeenAt,
                  Labels stored, int classifierVersion, List<SearchCandidate.Place> places, String remoteScope,
                  Set<String> remoteCountries, long companyId, WorkplaceType workplaceType) {

    PostingRow {
        places = places == null ? List.of() : List.copyOf(places);
        remoteCountries = remoteCountries == null ? Set.of() : Set.copyOf(remoteCountries);
    }

    PostingRow(long id, String company, String title, String location, boolean remote, Instant firstSeenAt,
               Labels stored, int classifierVersion) {
        this(id, company, title, location, remote, firstSeenAt, stored, classifierVersion, List.of(), null, Set.of(),
                0, null);
    }

    SearchCandidate candidate(Labels labels) {
        return new SearchCandidate(labels.roleFamily(), labels.seniority(), title, location, remote, places,
                remoteScope, remoteCountries, companyId, workplaceType);
    }
}
