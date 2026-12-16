package com.jobtracker.locations;

import java.util.List;
import java.util.stream.Collectors;

public record LocationResolution(List<ResolvedLocation> locations, WorkplaceType workplace, RemoteScope remoteScope,
                                 List<String> unresolved) {

    public LocationResolution {
        locations = List.copyOf(locations);
        unresolved = List.copyOf(unresolved);
    }

    public String fingerprint() {
        return LocationResolver.VERSION + "|" + workplace + "|" + remoteScope + "|"
                + locations.stream().map(ResolvedLocation::key).collect(Collectors.joining(";"));
    }
}
