package com.jobtracker.locations;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

public final class LocationResolver {

    public static final int VERSION = 2;

    private LocationResolver() {
    }

    public static LocationResolution resolve(String location, ProviderData provider) {
        ProviderData data = provider == null ? ProviderData.none() : provider;
        LocationText.Reading text = LocationText.read(location, data.countryCode());
        List<ResolvedLocation> fromText = text.places().stream().map(LocationResolver::resolved).toList();

        List<ResolvedLocation> locations = data.trusted() ? trusted(data, fromText) : untrusted(data, fromText);
        WorkplaceType workplace = workplace(data, text);
        RemoteScope scope = workplace == WorkplaceType.REMOTE ? scope(text, fromText, locations) : null;
        Set<String> remoteCountries = scope != RemoteScope.NATIONWIDE ? Set.of()
                : text.remoteAcrossCountry() ? text.remoteCountries()
                : fromText.stream().map(ResolvedLocation::countryCode).collect(Collectors.toSet());
        return new LocationResolution(simplest(locations), workplace, scope, new TreeSet<>(remoteCountries),
                text.unplaced());
    }

    private static List<ResolvedLocation> trusted(ProviderData data, List<ResolvedLocation> fromText) {
        List<ResolvedLocation> fromProvider = new ArrayList<>();
        for (ProviderPlace place : data.addresses()) {
            if (place.country() == null || place.country().isBlank()) {
                LocationText.read(place.city(), null).places().forEach(p -> fromProvider.add(new ResolvedLocation(
                        p.country(), p.region(), p.city(), p.raw(), LocationSource.PROVIDER_LIST)));
            } else {
                address(place).ifPresent(fromProvider::add);
            }
        }
        for (String raw : data.locationTexts()) {
            List<LocationText.Place> places = LocationText.read(raw, data.countryCode()).places();
            if (places.isEmpty() && data.countryCode() != null && data.locationTexts().size() == 1) {
                Places.isoCode(data.countryCode()).ifPresent(code -> fromProvider.add(
                        new ResolvedLocation(code, null, null, raw, LocationSource.PROVIDER_COUNTRY)));
            }
            places.forEach(p -> fromProvider.add(new ResolvedLocation(p.country(), p.region(), p.city(), p.raw(),
                    p.source() == LocationSource.CITY_TABLE ? LocationSource.CITY_TABLE
                            : LocationSource.PROVIDER_LIST)));
        }
        if (fromProvider.isEmpty() && data.countryCode() != null) {
            Optional<String> code = Places.isoCode(data.countryCode());
            if (code.isPresent()) {
                List<ResolvedLocation> matching = fromText.stream()
                        .filter(l -> l.countryCode().equals(code.get())).toList();
                if (!matching.isEmpty()) {
                    return matching;
                }
                fromProvider.add(new ResolvedLocation(code.get(), null, null, null, LocationSource.PROVIDER_COUNTRY));
            }
        }
        if (fromProvider.isEmpty()) {
            return fromText;
        }
        Set<String> countries = fromProvider.stream().map(ResolvedLocation::countryCode).collect(Collectors.toSet());
        List<ResolvedLocation> merged = new ArrayList<>(fromProvider);
        for (ResolvedLocation place : fromText) {
            if (countries.contains(place.countryCode()) && merged.stream().noneMatch(m -> m.covers(place))) {
                merged.add(place);
            }
        }
        return merged;
    }

    private static List<ResolvedLocation> untrusted(ProviderData data, List<ResolvedLocation> fromText) {
        if (!fromText.isEmpty()) {
            return fromText;
        }
        List<ResolvedLocation> offices = new ArrayList<>();
        for (String office : data.officeNames()) {
            LocationText.read(office, null).places().forEach(p -> offices.add(
                    new ResolvedLocation(p.country(), p.region(), p.city(), office, LocationSource.OFFICE)));
        }
        return offices;
    }

    private static Optional<ResolvedLocation> address(ProviderPlace place) {
        if (place.country() == null || place.country().isBlank()) {
            return Optional.empty();
        }
        return Places.countryOrCode(place.country()).map(country -> {
            String region = null;
            if (place.region() != null && !place.region().isBlank()) {
                region = country.equals("US") ? Places.state(place.region()).orElse(null)
                        : Places.foreignRegion(place.region(), true).filter(r -> r.country().equals(country))
                        .map(Places.Region::code).orElse(null);
            }
            String city = place.city() == null || place.city().isBlank()
                    || Places.country(place.city()).isPresent() ? null : place.city().strip();
            if (city != null) {
                city = Places.city(city).filter(known -> known.country().equals(country))
                        .map(Places.City::name).orElse(city);
            }
            String raw = String.join(", ", java.util.stream.Stream.of(place.city(), place.region(), place.country())
                    .filter(v -> v != null && !v.isBlank()).toList());
            return new ResolvedLocation(country, region, city, raw, LocationSource.PROVIDER_ADDRESS);
        });
    }

    private static ResolvedLocation resolved(LocationText.Place place) {
        return new ResolvedLocation(place.country(), place.region(), place.city(), place.raw(), place.source());
    }

    private static WorkplaceType workplace(ProviderData data, LocationText.Reading text) {
        WorkplaceType fromProvider = WorkplaceType.fromProvider(data.workplaceType());
        if (fromProvider != WorkplaceType.UNKNOWN) {
            return fromProvider;
        }
        if (text.hybrid()) {
            return WorkplaceType.HYBRID;
        }
        if (text.remote()) {
            return WorkplaceType.REMOTE;
        }
        return text.onSite() ? WorkplaceType.ON_SITE : WorkplaceType.UNKNOWN;
    }

    private static RemoteScope scope(LocationText.Reading text, List<ResolvedLocation> fromText,
                                     List<ResolvedLocation> locations) {
        if (text.worldwide()) {
            return RemoteScope.WORLDWIDE;
        }
        if (text.restricted()) {
            return RemoteScope.RESTRICTED;
        }
        if (text.remoteAcrossCountry() && !text.namesRegion()) {
            return RemoteScope.NATIONWIDE;
        }
        if (fromText.stream().anyMatch(l -> l.city() != null) || !text.unplaced().isEmpty()) {
            return RemoteScope.CITY;
        }
        if (fromText.stream().anyMatch(l -> l.regionCode() != null)) {
            return RemoteScope.STATE;
        }
        if (!fromText.isEmpty() && !text.namesRegion()) {
            return RemoteScope.NATIONWIDE;
        }
        if (!locations.isEmpty()) {
            return RemoteScope.PROVIDER_COUNTRY_ONLY;
        }
        return text.namesRegion() ? RemoteScope.REGION : RemoteScope.UNKNOWN;
    }

    private static List<ResolvedLocation> simplest(List<ResolvedLocation> locations) {
        List<ResolvedLocation> kept = new ArrayList<>();
        for (ResolvedLocation location : locations) {
            boolean vaguer = locations.stream().anyMatch(other -> other != location
                    && other.countryCode().equals(location.countryCode())
                    && location.regionCode() == null && location.city() == null
                    && (other.regionCode() != null || other.city() != null));
            boolean duplicate = kept.stream().anyMatch(k -> k.countryCode().equals(location.countryCode())
                    && java.util.Objects.equals(k.regionCode(), location.regionCode())
                    && (location.city() == null || location.city().equalsIgnoreCase(
                    k.city() == null ? "" : k.city())));
            if (!vaguer && !duplicate) {
                kept.add(location);
            }
        }
        return kept;
    }
}
