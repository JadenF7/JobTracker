package com.jobtracker.search;

import com.jobtracker.labels.RoleFamily;
import com.jobtracker.labels.Seniority;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SearchCriteriaTest {

    private static final SearchCriteria ANY = new SearchCriteria(Set.of(), Set.of(), true, List.of(), List.of(), false);

    private static SearchCandidate posting(String scope, SearchCandidate.Place... places) {
        return posting(scope, Set.of(), places);
    }

    private static SearchCandidate posting(String scope, Set<String> remoteCountries, SearchCandidate.Place... places) {
        return new SearchCandidate(RoleFamily.SOFTWARE, Seniority.ENTRY, "Engineer", "", scope != null,
                List.of(places), scope, remoteCountries);
    }

    private static SearchCriteria in(List<String> countries, List<String> states, boolean nationwide) {
        return ANY.withPlaces(countries, states, nationwide);
    }

    private static SearchCandidate.Place us(String state) {
        return new SearchCandidate.Place("US", state);
    }

    @Test
    void aStateNarrowsTheUnitedStatesToThatState() {
        SearchCriteria texas = ANY.withPlaces(List.of("US"), List.of("TX"), false);

        assertThat(texas.matches(posting(null, us("TX")))).isTrue();
        assertThat(texas.matches(posting(null, us("CA")))).isFalse();
        assertThat(texas.matches(posting(null, us(null)))).isFalse();
    }

    @Test
    void anyListedPlaceIsEnough() {
        SearchCriteria canada = ANY.withPlaces(List.of("CA"), List.of(), false);

        assertThat(canada.matches(posting(null, us("CO"), new SearchCandidate.Place("CA", "ON")))).isTrue();
    }

    @Test
    void nationwideRemoteCountsOnlyInItsOwnCountryAndOnlyWhenAskedFor() {
        SearchCandidate remoteUs = posting("NATIONWIDE", Set.of("US"), us(null));

        assertThat(ANY.withPlaces(List.of(), List.of("TX"), true).matches(remoteUs)).isTrue();
        assertThat(ANY.withPlaces(List.of(), List.of("TX"), false).matches(remoteUs)).isFalse();
        assertThat(ANY.withPlaces(List.of("CA"), List.of(), true).matches(remoteUs)).isFalse();
    }

    @Test
    void worldwideRemoteCountsEverywhereAndUnknownRemoteNowhere() {
        SearchCriteria texas = ANY.withPlaces(List.of(), List.of("TX"), true);

        assertThat(texas.matches(posting("WORLDWIDE"))).isTrue();
        assertThat(texas.matches(posting("UNKNOWN"))).isFalse();
        assertThat(texas.matches(posting("PROVIDER_COUNTRY_ONLY", us(null)))).isFalse();
    }

    @Test
    void withoutPlacesEveryPostingPassesThePlaceCheck() {
        assertThat(ANY.matches(posting("UNKNOWN"))).isTrue();
        assertThat(ANY.isUnfiltered()).isTrue();
        assertThat(ANY.withPlaces(List.of("us"), List.of(), true).isUnfiltered()).isFalse();
    }

    @Test
    void nationwideRemoteInOneCountryDoesNotLeakIntoAnother() {
        SearchCandidate sfOfficeRemoteCanada = posting("NATIONWIDE", Set.of("CA"),
                new SearchCandidate.Place("US", "CA", "San Francisco"), new SearchCandidate.Place("CA", null));

        assertThat(in(List.of(), List.of("CA"), true).matches(sfOfficeRemoteCanada)).isTrue();
        assertThat(in(List.of(), List.of("TX"), true).matches(sfOfficeRemoteCanada)).isFalse();
        assertThat(in(List.of("CA"), List.of(), true).matches(sfOfficeRemoteCanada)).isTrue();
        assertThat(in(List.of("CA"), List.of(), false).matches(sfOfficeRemoteCanada)).isFalse();
    }

    @Test
    void turningTheSwitchOffKeepsOnlyRealPlaces() {
        assertThat(in(List.of("US"), List.of(), false).matches(posting("WORLDWIDE"))).isFalse();
        assertThat(in(List.of("US"), List.of(), false).matches(posting("WORLDWIDE", us(null)))).isFalse();
        assertThat(in(List.of("US"), List.of(), false).matches(posting("NATIONWIDE", Set.of("US"), us(null))))
                .isFalse();
        assertThat(in(List.of(), List.of("TX"), false).matches(
                posting("NATIONWIDE", Set.of("US"), new SearchCandidate.Place("US", "TX", "Austin")))).isTrue();
        assertThat(in(List.of("US"), List.of(), false).matches(posting(null, us(null)))).isTrue();
    }

    @Test
    void canadaTheCountryAndCaliforniaTheStateStayApart() {
        SearchCandidate toronto = posting(null, new SearchCandidate.Place("CA", "ON", "Toronto"));
        SearchCandidate losAngeles = posting(null, us("CA"));

        assertThat(in(List.of("CA"), List.of(), false).matches(toronto)).isTrue();
        assertThat(in(List.of("CA"), List.of(), false).matches(losAngeles)).isFalse();
        assertThat(in(List.of(), List.of("CA"), false).matches(toronto)).isFalse();
        assertThat(in(List.of(), List.of("CA"), false).matches(losAngeles)).isTrue();
    }

    @Test
    void tooManyPlacesAreRejectedBeforeTheDatabaseSeesThem() {
        List<String> countries = java.util.Arrays.stream(java.util.Locale.getISOCountries()).limit(61).toList();

        assertThatThrownBy(() -> in(countries, List.of(), true))
                .isInstanceOf(InvalidSearchException.class).hasMessage("Pick at most 60 countries.");
        assertThat(in(countries.subList(0, 60), List.of(), true).countries()).hasSize(60);
    }

    @Test
    void blankAndMissingCodesAreSkipped() {
        assertThat(in(java.util.Arrays.asList("us", null, " "), java.util.Arrays.asList(null, "tx"), true))
                .extracting(SearchCriteria::countries, SearchCriteria::usStates)
                .containsExactly(java.util.Set.of("US"), java.util.Set.of("TX"));
    }

    @Test
    void theCriteriaCannotBeChangedAfterTheFact() {
        SearchCriteria software = new SearchCriteria(Set.of(RoleFamily.SOFTWARE), Set.of(), true, List.of(),
                List.of(), false);

        assertThatThrownBy(() -> software.roles().add(RoleFamily.DATA))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> SearchCriteria.SHOWN_ROLES.clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void codesAreCheckedAndTidied() {
        assertThat(ANY.withPlaces(List.of(" us ", "ca"), List.of("tx"), true).countries()).containsExactly("CA", "US");
        assertThatThrownBy(() -> ANY.withPlaces(List.of("UK"), List.of(), true))
                .isInstanceOf(InvalidSearchException.class).hasMessage("Unknown country code.");
        assertThatThrownBy(() -> ANY.withPlaces(List.of(), List.of("ON"), true))
                .isInstanceOf(InvalidSearchException.class).hasMessage("Unknown US state code.");
    }

    @Test
    void otherRolesAreNeverSearchable() {
        assertThatThrownBy(() -> new SearchCriteria(Set.of(RoleFamily.OTHER), Set.of(), true, List.of(), List.of(),
                false)).isInstanceOf(InvalidSearchException.class);
    }
}
