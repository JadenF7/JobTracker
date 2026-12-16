package com.jobtracker.locations.report;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LocationCoverageTest {

    private static LocationCoverage.Place us(String region) {
        return new LocationCoverage.Place("US", region, null, "TEXT");
    }

    private final LocationCoverage coverage = new LocationCoverage(List.of(
            new LocationCoverage.Stored(1, "Acme", "GREENHOUSE", "Austin, TX", "UNKNOWN", null, List.of(us("TX"))),
            new LocationCoverage.Stored(2, "Acme", "GREENHOUSE", "Remote - US", "REMOTE", "NATIONWIDE",
                    List.of(us(null))),
            new LocationCoverage.Stored(3, "Acme", "ASHBY", "Remote", "REMOTE", "PROVIDER_COUNTRY_ONLY",
                    List.of(us(null))),
            new LocationCoverage.Stored(4, "Acme", "LEVER", "Remote", "REMOTE", "UNKNOWN", List.of())));

    @Test
    void gatesCountOnlyStatesAndExplicitNationwide() {
        assertThat(coverage.gates()).extracting(LocationCoverage.Gate::actual)
                .containsExactly(75.0, 200.0 / 3, 100.0 / 3);
        assertThat(coverage.gates()).extracting(LocationCoverage.Gate::passes).containsExactly(false, false, false);
    }

    @Test
    void theSummaryShowsEveryGate() {
        assertThat(coverage.summary()).contains("| Postings with a country | 75.0% | ≥ 97.0% | FAIL |",
                "| Remote postings with unknown scope | 33.3% | ≤ 1.0% | FAIL |", "| PROVIDER_COUNTRY_ONLY | 1 |");
    }

    @Test
    void multiPlacePostingsWithAnUnknownPlaceAreCounted() {
        LocationCoverage partial = new LocationCoverage(List.of(new LocationCoverage.Stored(1, "Acme", "GREENHOUSE",
                "Austin, TX; Springfield", "UNKNOWN", null, List.of(us("TX")))));

        assertThat(partial.summary()).contains("Of 1 postings that list several places, 0 (0.0%)");
        assertThat(partial.partialCsv()).isEqualTo("unresolved_place,postings\nSpringfield,1\n");
    }

    @Test
    void theHandCheckSampleIsRepeatableAndLeavesTheVerdictsBlank() {
        String first = coverage.handCheckCsv(3, 7);

        assertThat(first).isEqualTo(coverage.handCheckCsv(3, 7));
        assertThat(first.lines()).hasSize(4).first().asString().endsWith("country_ok,state_ok,nationwide_ok,notes");
        assertThat(first.lines().skip(1)).allSatisfy(line -> assertThat(line).endsWith(",,,,"));
    }
}
