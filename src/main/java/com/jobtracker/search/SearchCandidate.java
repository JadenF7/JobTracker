package com.jobtracker.search;

import com.jobtracker.labels.RoleFamily;
import com.jobtracker.labels.Seniority;
import com.jobtracker.locations.WorkplaceType;

import java.util.List;
import java.util.Set;

public record SearchCandidate(RoleFamily roleFamily, Seniority seniority, String title, String location,
                              boolean remote, List<Place> places, String remoteScope, Set<String> remoteCountries,
                              long companyId, WorkplaceType workplaceType) {

    public record Place(String countryCode, String regionCode, String city) {

        public Place(String countryCode, String regionCode) {
            this(countryCode, regionCode, null);
        }

        boolean specific() {
            return regionCode != null || city != null;
        }
    }

    public SearchCandidate {
        places = places == null ? List.of() : List.copyOf(places);
        remoteCountries = remoteCountries == null ? Set.of() : Set.copyOf(remoteCountries);
    }

    public SearchCandidate(RoleFamily roleFamily, Seniority seniority, String title, String location, boolean remote,
                           List<Place> places, String remoteScope, Set<String> remoteCountries) {
        this(roleFamily, seniority, title, location, remote, places, remoteScope, remoteCountries, 0, null);
    }

    boolean openAcrossCountry() {
        return "NATIONWIDE".equals(remoteScope) || "WORLDWIDE".equals(remoteScope);
    }
}
