package com.jobtracker.locations.report;

import com.jobtracker.locations.report.LocationAudit.RemoteScope;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class LocationAuditTest {

    private static LocationAudit.Posting posting(String source, String id, String location, boolean remote) {
        return new LocationAudit.Posting(source, "board", id, location, remote);
    }

    private static ProviderLocations.Found found(Set<String> countries, Set<String> states, int places,
                                                 String workplace) {
        return new ProviderLocations.Found(countries, states, places, workplace);
    }

    private static String key(String source, String id) {
        return ProviderLocations.key(new ProviderLocations.Board(source, "board"), id);
    }

    private static LocationAudit.Audited one(LocationAudit.Posting posting, ProviderLocations.Found provider) {
        Map<String, ProviderLocations.Found> map = provider == null ? Map.of()
                : Map.of(key(posting.source(), posting.externalId()), provider);
        return new LocationAudit(List.of(posting), map, true, Set.of()).rows().getFirst();
    }

    @Test
    void remoteWithOnlyAProviderUsCountryIsNotNationwide() {
        LocationAudit.Audited row = one(posting("ASHBY", "1", "Remote", true), found(Set.of("US"), Set.of(), 1,
                "REMOTE"));

        assertThat(row.inUs()).isTrue();
        assertThat(row.remoteScope()).isEqualTo(RemoteScope.PROVIDER_COUNTRY_ONLY);
        assertThat(row.nationwideInUs()).isFalse();
    }

    @Test
    void remoteNamingOnlyTheUsIsNationwideButSelectLocationsIsRestricted() {
        assertThat(one(posting("GREENHOUSE", "1", "Remote - US", true), null).nationwideInUs()).isTrue();
        assertThat(one(posting("GREENHOUSE", "1", "United States (Remote)", true), null).nationwideInUs()).isTrue();

        LocationAudit.Audited restricted = one(posting("GREENHOUSE", "1", "Remote - US: Select locations", true),
                null);
        assertThat(restricted.remoteScope()).isEqualTo(RemoteScope.RESTRICTED);
        assertThat(restricted.nationwideInUs()).isFalse();
    }

    @Test
    void aCountryOnlyPostingThatIsNotRemoteIsNotNationwide() {
        assertThat(one(posting("GREENHOUSE", "1", "United States", false), null).nationwideInUs()).isFalse();
    }

    @Test
    void greenhouseTextBeatsAConflictingUsOffice() {
        LocationAudit.Audited row = one(posting("GREENHOUSE", "1", "Remote - Canada", true),
                found(Set.of("US"), Set.of(), 1, null));

        assertThat(row.countries()).containsExactly("CA");
        assertThat(row.inUs()).isFalse();
        assertThat(row.disagrees()).isTrue();
    }

    @Test
    void leverCountrySettlesACodeThatIsAlsoAState() {
        LocationAudit.Audited row = one(posting("LEVER", "1", "Munich (DE)", false),
                found(Set.of("DE"), Set.of(), 1, "ON_SITE"));

        assertThat(row.text().ambiguousCode()).isTrue();
        assertThat(row.countries()).containsExactly("DE");
        assertThat(row.inUs()).isFalse();
        assertThat(row.usStates()).isEmpty();
    }

    @Test
    void greenhouseAmbiguousCodeAlsoDefersToAForeignProviderCountry() {
        LocationAudit.Audited row = one(posting("GREENHOUSE", "1", "Delhi, IN", false),
                found(Set.of("IN"), Set.of(), 1, null));

        assertThat(row.countries()).containsExactly("IN");
    }

    @Test
    void ashbyAddressFillsTheStateABareCityLacks() {
        LocationAudit.Audited row = one(posting("ASHBY", "1", "San Francisco", false),
                found(Set.of("US"), Set.of("CA"), 1, "ON_SITE"));

        assertThat(row.usStates()).containsExactly("CA");
        assertThat(row.text().cityOnly()).isTrue();
    }

    @Test
    void everyRemotePostingHasExactlyOneScope() {
        List<LocationAudit.Posting> postings = List.of(
                posting("GREENHOUSE", "1", "Remote - Worldwide", true),
                posting("GREENHOUSE", "2", "Remote - US: Select locations", true),
                posting("GREENHOUSE", "3", "Remote - TX", true),
                posting("GREENHOUSE", "4", "Remote - Chicago", true),
                posting("GREENHOUSE", "5", "Remote - US", true),
                posting("ASHBY", "6", "Remote", true),
                posting("GREENHOUSE", "7", "Remote, EMEA", true),
                posting("GREENHOUSE", "8", "Remote", true),
                posting("GREENHOUSE", "9", "Remote, Global, United States", true),
                posting("GREENHOUSE", "10", "Austin, TX", false));
        LocationAudit audit = new LocationAudit(postings, Map.of(key("ASHBY", "6"),
                found(Set.of("US"), Set.of(), 1, "REMOTE")), true, Set.of());

        Map<RemoteScope, Long> scopes = audit.remoteScopes();

        assertThat(scopes.values().stream().mapToLong(Long::longValue).sum())
                .isEqualTo(LocationAudit.count(audit.rows(), LocationAudit.Audited::remote)).isEqualTo(9);
        assertThat(scopes).containsEntry(RemoteScope.WORLDWIDE, 2L).containsEntry(RemoteScope.RESTRICTED, 1L)
                .containsEntry(RemoteScope.STATE, 1L).containsEntry(RemoteScope.CITY, 1L)
                .containsEntry(RemoteScope.NATIONWIDE, 1L).containsEntry(RemoteScope.PROVIDER_COUNTRY_ONLY, 1L)
                .containsEntry(RemoteScope.REGION, 1L).containsEntry(RemoteScope.UNKNOWN, 1L);
    }

    @Test
    void placeholdersAndProvinceCodesAreNotCityCandidates() {
        LocationAudit audit = new LocationAudit(List.of(
                posting("GREENHOUSE", "1", "N/A", false),
                posting("GREENHOUSE", "2", "Vancouver, BC", false),
                posting("GREENHOUSE", "3", "Bengaluru, Karnataka", false),
                posting("GREENHOUSE", "4", "Dublin", false)), Map.of(), true, Set.of());

        assertThat(audit.cityCandidates()).containsOnlyKeys("dublin");
        assertThat(audit.rows().get(0).text().placeholder()).isTrue();
        assertThat(audit.rows().get(1).countries()).containsExactly("CA");
        assertThat(audit.rows().get(2).countries()).containsExactly("IN");
    }

    @Test
    void theSameExternalIdOnTwoBoardsKeepsEachBoardsData() {
        ProviderLocations.Board a = new ProviderLocations.Board("GREENHOUSE", "a");
        ProviderLocations.Board b = new ProviderLocations.Board("GREENHOUSE", "b");
        LocationAudit audit = new LocationAudit(List.of(
                new LocationAudit.Posting("GREENHOUSE", "a", "1", "Remote", true),
                new LocationAudit.Posting("GREENHOUSE", "b", "1", "Remote", true)),
                Map.of(ProviderLocations.key(a, "1"), found(Set.of("US"), Set.of(), 1, null),
                        ProviderLocations.key(b, "1"), found(Set.of("DE"), Set.of(), 1, null)), true, Set.of());

        assertThat(audit.rows()).extracting(r -> r.countries()).containsExactly(Set.of("US"), Set.of("DE"));
    }

    @Test
    void unmatchedPostingsSayWhetherTheirBoardFailed() {
        ProviderLocations.Board failed = new ProviderLocations.Board("LEVER", "gone");
        LocationAudit audit = new LocationAudit(List.of(
                new LocationAudit.Posting("LEVER", "gone", "1", "Austin, TX", false),
                new LocationAudit.Posting("LEVER", "here", "2", "Austin, TX", false)), Map.of(), true, Set.of(failed));

        assertThat(audit.unmatched()).extracting(audit::fetchStatus)
                .containsExactly("board failed", "not in provider response");
    }

    @Test
    void aTextOnlyRunReportsNothingUnmatched() {
        LocationAudit audit = new LocationAudit(List.of(posting("LEVER", "1", "Austin, TX", false)), Map.of(), false,
                Set.of());

        assertThat(audit.unmatched()).isEmpty();
        assertThat(audit.rows().getFirst().usStates()).containsExactly("TX");
        assertThat(LocationAuditWriter.summary(audit, Instant.EPOCH, 0, List.of()))
                .contains("Provider metadata was not fetched").doesNotContain("Workplace type sent by providers");
    }

    @Test
    void anEmptySnapshotStillWritesASummary() {
        LocationAudit audit = new LocationAudit(List.of(), Map.of(), true, Set.of());

        assertThat(LocationAuditWriter.summary(audit, Instant.EPOCH, 0, List.of())).contains("| **All** | 0 |");
    }

    @Test
    void theSummaryNamesEveryProviderAndReconcilesRemote() {
        LocationAudit audit = new LocationAudit(List.of(
                posting("GREENHOUSE", "1", "Austin, TX", false),
                posting("LEVER", "2", "Munich (DE)", false),
                posting("ASHBY", "3", "Remote - US", true)),
                Map.of(key("LEVER", "2"), found(Set.of("DE"), Set.of(), 1, "ON_SITE")), true, Set.of());

        String summary = LocationAuditWriter.summary(audit, Instant.EPOCH, 3, List.of("ASHBY gone: IOException"));

        assertThat(summary).contains("| **All** | 3 |", "| GREENHOUSE | 1 |", "| LEVER | 1 |", "| ASHBY | 1 |",
                "| **State or explicitly nationwide** | 2 | 100.0% |", "| **Total** | 1 | 100.0% |",
                "| LEVER | ON_SITE 1 |", "ASHBY gone: IOException", "2 stored postings were not in the live");
    }

    @Test
    void csvValuesWithCommasOrQuotesAreQuoted() {
        assertThat(LocationAuditWriter.csv("Austin, TX")).isEqualTo("\"Austin, TX\"");
        assertThat(LocationAuditWriter.csv("say \"hi\"")).isEqualTo("\"say \"\"hi\"\"\"");
        assertThat(LocationAuditWriter.csv("Remote")).isEqualTo("Remote");
    }
}
