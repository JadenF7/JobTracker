package com.jobtracker.locations;

import java.util.Collections;
import java.util.List;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.stream.Collectors;

public record LocationResolution(List<ResolvedLocation> locations, WorkplaceType workplace, RemoteScope remoteScope,
                                 SortedSet<String> remoteCountries, List<String> unresolved) {

    public LocationResolution {
        locations = List.copyOf(locations);
        remoteCountries = Collections.unmodifiableSortedSet(new TreeSet<>(remoteCountries));
        unresolved = List.copyOf(unresolved);
    }

    public String fingerprint() {
        return LocationResolver.VERSION + "|" + workplace + "|" + remoteScope + "|" + remoteCountries + "|"
                + locations.stream().map(ResolvedLocation::key).collect(Collectors.joining(";"));
    }
}
