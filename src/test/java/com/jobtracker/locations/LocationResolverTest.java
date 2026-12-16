package com.jobtracker.locations;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class LocationResolverTest {

    private static LocationResolution text(String location) {
        return LocationResolver.resolve(location, ProviderData.none());
    }

    @ParameterizedTest
    @CsvSource(delimiter = ';', nullValues = "null", value = {
            "Austin, TX; US; TX; Austin",
            "Costa Mesa, California, United States; US; CA; Costa Mesa",
            "San Mateo, CA United States; US; CA; San Mateo",
            "New York, NY; US; NY; New York",
            "Washington, DC; US; DC; Washington",
            "Portland, OR; US; OR; Portland",
            "Massachusetts - Boston; US; MA; Boston",
            "Texas; US; TX; null",
            "Tokyo, Japan; JP; null; Tokyo",
            "London, UK; GB; null; London",
            "Vancouver, BC; CA; BC; Vancouver",
            "Bengaluru, Karnataka; IN; KA; Bengaluru",
            "Dublin, IE; IE; null; Dublin",
            "United States; US; null; null",
            "ES - Barcelona, Spain; ES; null; Barcelona",
            "US-NY; US; NY; null",
            "US-CA-Menlo Park; US; CA; Menlo Park",
            "Western Australia, Australia; AU; WA; null",
            "Toronto, CAN; CA; ON; Toronto"})
    void readsOnePlaceFromText(String location, String country, String region, String city) {
        assertThat(text(location).locations()).extracting(ResolvedLocation::countryCode,
                ResolvedLocation::regionCode, ResolvedLocation::city).containsExactly(tuple(country, region, city));
    }

    @ParameterizedTest
    @CsvSource(delimiter = ';', nullValues = "null", value = {
            "San Francisco; US; CA; San Francisco",
            "NYC; US; NY; New York",
            "Bangalore; IN; KA; Bengaluru",
            "Chicago, United States; US; IL; Chicago",
            "Munich, DE; DE; null; Munich",
            "Dublin; IE; null; Dublin"})
    void fillsBareCitiesFromTheCityTable(String location, String country, String region, String city) {
        assertThat(text(location).locations()).singleElement().satisfies(place -> {
            assertThat(place.countryCode()).isEqualTo(country);
            assertThat(place.regionCode()).isEqualTo(region);
            assertThat(place.city()).isEqualTo(city);
            assertThat(place.source()).isEqualTo(LocationSource.CITY_TABLE);
        });
    }

    @Test
    void anUnknownBareCityStaysUnresolved() {
        assertThat(text("Springfield").locations()).isEmpty();
        assertThat(text("N/A").locations()).isEmpty();
    }

    @Test
    void severalPlacesEachKeepTheirOwnState() {
        assertThat(text("San Francisco, CA | New York City, NY; Austin, TX").locations())
                .extracting(ResolvedLocation::regionCode).containsExactly("CA", "NY", "TX");
    }

    @Test
    void ashbyAddressesWinAndSecondaryLocationsBecomeRows() {
        LocationResolution resolution = LocationResolver.resolve("San Francisco", ProviderData.ashby(List.of(
                new ProviderPlace("United States", "California", "San Francisco"),
                new ProviderPlace("USA", "New York", "New York"),
                new ProviderPlace("Canada", "Ontario", "Toronto")), "Hybrid"));

        assertThat(resolution.locations()).extracting(ResolvedLocation::countryCode, ResolvedLocation::regionCode,
                ResolvedLocation::source).containsExactly(
                tuple("US", "CA", LocationSource.PROVIDER_ADDRESS),
                tuple("US", "NY", LocationSource.PROVIDER_ADDRESS),
                tuple("CA", "ON", LocationSource.PROVIDER_ADDRESS));
        assertThat(resolution.workplace()).isEqualTo(WorkplaceType.HYBRID);
        assertThat(resolution.remoteScope()).isNull();
    }

    @Test
    void ashbyCityNamesAreTidied() {
        LocationResolution resolution = LocationResolver.resolve("New York, NY", ProviderData.ashby(List.of(
                new ProviderPlace("United States", "New York", "New York City"),
                new ProviderPlace("Bulgaria", null, "Bulgaria")), null));

        assertThat(resolution.locations()).extracting(ResolvedLocation::countryCode, ResolvedLocation::city)
                .containsExactly(tuple("US", "New York"), tuple("BG", null));
    }

    @Test
    void leverCountrySettlesACodeThatIsAlsoAState() {
        LocationResolution resolution = LocationResolver.resolve("Munich (DE)",
                ProviderData.lever("DE", List.of("Munich (DE)", "Berlin (DE)"), "onsite"));

        assertThat(resolution.locations()).extracting(ResolvedLocation::countryCode, ResolvedLocation::regionCode)
                .containsOnly(tuple("DE", null));
        assertThat(resolution.locations()).extracting(ResolvedLocation::city).containsExactly("Munich", "Berlin");
        assertThat(resolution.workplace()).isEqualTo(WorkplaceType.ON_SITE);
    }

    @Test
    void leverKeepsEveryCountryItLists() {
        LocationResolution resolution = LocationResolver.resolve("Austin, TX",
                ProviderData.lever("US", List.of("Austin, TX", "Toronto, Canada", "London, United Kingdom"), null));

        assertThat(resolution.locations()).extracting(ResolvedLocation::countryCode)
                .containsExactly("US", "CA", "GB");
    }

    @Test
    void leverCountryAloneStillPlacesTheJob() {
        LocationResolution resolution = LocationResolver.resolve("Remote", ProviderData.lever("US",
                List.of("Remote"), "remote"));

        assertThat(resolution.locations()).extracting(ResolvedLocation::countryCode, ResolvedLocation::source)
                .containsExactly(tuple("US", LocationSource.PROVIDER_COUNTRY));
        assertThat(resolution.remoteScope()).isEqualTo(RemoteScope.PROVIDER_COUNTRY_ONLY);
    }

    @Test
    void greenhouseTextBeatsAConflictingOffice() {
        LocationResolution resolution = LocationResolver.resolve("Remote - Canada",
                ProviderData.greenhouse(List.of("US - Remote Zone 1, United States")));

        assertThat(resolution.locations()).extracting(ResolvedLocation::countryCode).containsExactly("CA");
        assertThat(resolution.remoteScope()).isEqualTo(RemoteScope.NATIONWIDE);
    }

    @Test
    void greenhouseOfficesFillInWhenTheTextNamesNoCountry() {
        LocationResolution resolution = LocationResolver.resolve("Hybrid",
                ProviderData.greenhouse(List.of("Paris, France, EMEA")));

        assertThat(resolution.locations()).extracting(ResolvedLocation::countryCode, ResolvedLocation::city,
                ResolvedLocation::source).containsExactly(tuple("FR", "Paris", LocationSource.OFFICE));
        assertThat(resolution.workplace()).isEqualTo(WorkplaceType.HYBRID);
    }

    @ParameterizedTest
    @CsvSource(delimiter = ';', value = {
            "Remote - US; NATIONWIDE",
            "United States (Remote); NATIONWIDE",
            "Remote (United States | Canada); NATIONWIDE",
            "Remote - Worldwide; WORLDWIDE",
            "Remote - US: Select locations; RESTRICTED",
            "Canada - Remote (ON, AB, BC, or NS Only); RESTRICTED",
            "Remote, California; STATE",
            "Remote - Austin, TX; CITY",
            "Remote - Chicago; CITY",
            "Remote, EMEA; REGION",
            "Remote; UNKNOWN"})
    void remoteScopeComesFromTheText(String location, RemoteScope scope) {
        LocationResolution resolution = text(location);

        assertThat(resolution.workplace()).isEqualTo(WorkplaceType.REMOTE);
        assertThat(resolution.remoteScope()).isEqualTo(scope);
    }

    @Test
    void aProviderCountryOnARemoteJobIsNeverNationwide() {
        LocationResolution resolution = LocationResolver.resolve("Remote", ProviderData.ashby(List.of(
                new ProviderPlace("United States", null, null)), "Remote"));

        assertThat(resolution.remoteScope()).isEqualTo(RemoteScope.PROVIDER_COUNTRY_ONLY);
    }

    @Test
    void aCountryOnlyJobThatIsNotRemoteHasNoRemoteScope() {
        LocationResolution resolution = text("United States");

        assertThat(resolution.workplace()).isEqualTo(WorkplaceType.UNKNOWN);
        assertThat(resolution.remoteScope()).isNull();
    }

    @Test
    void theTextDecidesWorkplaceWhenTheProviderDoesNot() {
        assertThat(text("Hybrid - San Francisco").workplace()).isEqualTo(WorkplaceType.HYBRID);
        assertThat(text("San Francisco, CA (On-site)").workplace()).isEqualTo(WorkplaceType.ON_SITE);
        assertThat(LocationResolver.resolve("Remote - US", ProviderData.lever("US", List.of("Remote - US"),
                "unspecified")).workplace()).isEqualTo(WorkplaceType.REMOTE);
    }

    @Test
    void aVagueRowIsDroppedWhenASpecificOneCoversIt() {
        LocationResolution resolution = LocationResolver.resolve("Austin, TX", ProviderData.ashby(List.of(
                new ProviderPlace("United States", null, null)), null));

        assertThat(resolution.locations()).extracting(ResolvedLocation::regionCode).containsExactly("TX");
    }

    @Test
    void theFingerprintChangesWhenAnyPartChanges() {
        assertThat(text("Austin, TX").fingerprint()).isEqualTo(text("Austin, TX").fingerprint())
                .isNotEqualTo(text("Austin, TX (Remote)").fingerprint())
                .isNotEqualTo(text("Dallas, TX").fingerprint());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '#', value = {"Washington, DC", "Washington, D.C.", "Washington D.C.",
            "Washington, D.C., United States"})
    void washingtonDcIsTheDistrictNotTheState(String location) {
        assertThat(text(location).locations()).extracting(ResolvedLocation::regionCode, ResolvedLocation::city)
                .containsExactly(tuple("DC", "Washington"));
    }

    @Test
    void aCountryFollowedByAQualifierIsStillRead() {
        LocationResolution resolution = LocationResolver.resolve("Remote - Canada: Select locations",
                ProviderData.greenhouse(List.of("NAMER", "US - Remote, United States, NAMER")));

        assertThat(resolution.locations()).extracting(ResolvedLocation::countryCode, ResolvedLocation::city)
                .containsExactly(tuple("CA", null));
        assertThat(resolution.remoteScope()).isEqualTo(RemoteScope.RESTRICTED);
    }

    @Test
    void aRegionNameIsNeverACity() {
        assertThat(LocationResolver.resolve("Remote", ProviderData.greenhouse(List.of("NAMER"))).locations())
                .isEmpty();
    }

    @Test
    void everyListedCityIsKept() {
        assertThat(text("Los Angeles; Phoenix; San Diego; Seattle").locations())
                .extracting(ResolvedLocation::regionCode, ResolvedLocation::city)
                .containsExactly(tuple("CA", "Los Angeles"), tuple("AZ", "Phoenix"), tuple("CA", "San Diego"),
                        tuple("WA", "Seattle"));
    }

    @Test
    void anUnknownPlaceIsReportedAsUnresolved() {
        assertThat(text("Austin, TX; Springfield").unresolved()).containsExactly("Springfield");
    }

    @Test
    void remoteAcrossTheCountryStillCountsNextToAnOffice() {
        LocationResolution resolution = text("San Francisco, CA, US; Remote, US");

        assertThat(resolution.remoteScope()).isEqualTo(RemoteScope.NATIONWIDE);
        assertThat(resolution.locations()).extracting(ResolvedLocation::regionCode).containsExactly("CA");
    }

    @Test
    void anAshbySecondaryLocationWithOnlyTextIsKept() {
        LocationResolution resolution = LocationResolver.resolve("San Francisco", ProviderData.ashby(List.of(
                new ProviderPlace("United States", "California", "San Francisco"),
                new ProviderPlace(null, null, "Austin, TX")), "OnSite"));

        assertThat(resolution.locations()).extracting(ResolvedLocation::regionCode, ResolvedLocation::source)
                .containsExactly(tuple("CA", LocationSource.PROVIDER_ADDRESS), tuple("TX", LocationSource.PROVIDER_LIST));
    }

    @Test
    void aListOfProvincesKeepsEveryProvince() {
        assertThat(text("Canada - Remote (ON, AB, BC, or NS Only)").locations())
                .extracting(ResolvedLocation::regionCode).containsExactly("ON", "AB", "BC", "NS");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '#', value = {"San Francisco HQ", "San Francisco Office", "SF Bay Area"})
    void officeAndAreaWordsAfterACityAreIgnored(String location) {
        assertThat(text(location).locations()).extracting(ResolvedLocation::city).containsExactly("San Francisco");
    }

    @Test
    void rewordedTextChangesTheFingerprint() {
        assertThat(text("Austin, TX").fingerprint()).isNotEqualTo(text("Austin, Texas").fingerprint());
    }

    @Test
    void blankLocationsResolveToNothing() {
        assertThat(text(null).locations()).isEmpty();
        assertThat(text(" ").workplace()).isEqualTo(WorkplaceType.UNKNOWN);
    }
}
