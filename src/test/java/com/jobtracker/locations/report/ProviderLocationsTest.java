package com.jobtracker.locations.report;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ProviderLocationsTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void ashbyGivesCountryStateSecondaryPlacesAndWorkplace() {
        Map<String, ProviderLocations.Found> jobs = ProviderLocations.ashby(json("""
                {"jobs": [
                  {"id": "a1", "isListed": true, "workplaceType": "Hybrid",
                   "address": {"postalAddress": {"addressCountry": "United States", "addressRegion": "California"}},
                   "secondaryLocations": [{"address": {"postalAddress": {"addressCountry": "USA",
                                                                       "addressRegion": "New York"}}}]},
                  {"id": "a2", "isListed": false, "address": {"postalAddress": {"addressCountry": "Canada"}}},
                  {"id": "a3", "workplaceType": "Remote", "secondaryLocations": []}
                ]}"""));

        assertThat(jobs).containsOnlyKeys("a1", "a3");
        assertThat(jobs.get("a1").countries()).containsExactly("US");
        assertThat(jobs.get("a1").usStates()).containsExactly("CA", "NY");
        assertThat(jobs.get("a1").places()).isEqualTo(2);
        assertThat(jobs.get("a1").workplace()).isEqualTo("HYBRID");
        assertThat(jobs.get("a3").hasCountry()).isFalse();
        assertThat(jobs.get("a3").workplace()).isEqualTo("REMOTE");
    }

    @Test
    void ashbyAcceptsFlatAndNestedSecondaryAddressesAndFallsBackToText() {
        Map<String, ProviderLocations.Found> jobs = ProviderLocations.ashby(json("""
                {"jobs": [{"id": "a1",
                  "address": {"postalAddress": {"addressCountry": "USA", "addressRegion": "Texas"}},
                  "secondaryLocations": [
                    {"location": "San Francisco", "address": {"addressCountry": "USA", "addressRegion": "California"}},
                    {"location": "Toronto", "address": {"postalAddress": {"addressCountry": "Canada"}}},
                    {"location": "London, United Kingdom", "address": {}},
                    {"location": "Berlin, Germany"}]},
                  {"id": "a2", "address": {}, "secondaryLocations": []}]}"""));

        assertThat(jobs.get("a1").countries()).containsExactly("US", "CA", "GB", "DE");
        assertThat(jobs.get("a1").usStates()).containsExactly("TX", "CA");
        assertThat(jobs.get("a1").places()).isEqualTo(5);
        assertThat(jobs.get("a2").hasCountry()).isFalse();
        assertThat(jobs.get("a2").places()).isZero();
    }

    @Test
    void leverKeepsEveryCountryAcrossItsLocations() {
        Map<String, ProviderLocations.Found> jobs = ProviderLocations.lever(json("""
                [{"id": "l1", "country": "US",
                  "categories": {"allLocations": ["Austin, TX", "Toronto, Canada", "London, United Kingdom"]}}]"""));

        assertThat(jobs.get("l1").countries()).containsExactly("US", "CA", "GB");
        assertThat(jobs.get("l1").usStates()).containsExactly("TX");
        assertThat(jobs.get("l1").places()).isEqualTo(3);
    }

    @Test
    void leverGivesAnIsoCountryAndEveryListedLocation() {
        Map<String, ProviderLocations.Found> jobs = ProviderLocations.lever(json("""
                [{"id": "l1", "country": "DE", "workplaceType": "onsite",
                  "categories": {"location": "München (DE)", "allLocations": ["München (DE)", "Berlin (DE)"]}},
                 {"id": "l2", "workplaceType": "unspecified",
                  "categories": {"allLocations": ["Austin, TX", "Denver, CO"]}}]"""));

        assertThat(jobs.get("l1").countries()).containsExactly("DE");
        assertThat(jobs.get("l1").usStates()).isEmpty();
        assertThat(jobs.get("l1").places()).isEqualTo(2);
        assertThat(jobs.get("l1").workplace()).isEqualTo("ON_SITE");
        assertThat(jobs.get("l2").usStates()).containsExactly("TX", "CO");
        assertThat(jobs.get("l2").workplace()).isNull();
    }

    @Test
    void greenhouseUsesTheLeafOfficeAndItsParents() {
        Map<String, ProviderLocations.Found> jobs = ProviderLocations.greenhouseOffices(json("""
                {"offices": [
                  {"id": 1, "name": "EMEA", "location": "EMEA", "parent_id": null, "departments": [
                    {"jobs": [{"id": 100}]}]},
                  {"id": 2, "name": "France", "location": "France", "parent_id": 1, "departments": []},
                  {"id": 3, "name": "Paris", "location": "", "parent_id": 2, "departments": [
                    {"jobs": [{"id": 100}]}]},
                  {"id": 4, "name": "Munich, Germany", "location": "DE", "parent_id": null, "departments": [
                    {"jobs": [{"id": 200}]}]},
                  {"id": 5, "name": "Austin, TX", "location": "Austin, TX", "parent_id": null, "departments": [
                    {"jobs": [{"id": 300}]}]},
                  {"id": 6, "name": "Remote - Canada", "location": null, "parent_id": null, "departments": [
                    {"jobs": [{"id": 300}]}]}
                ]}"""));

        assertThat(jobs.get("100").countries()).containsExactly("FR");
        assertThat(jobs.get("100").places()).isEqualTo(1);
        assertThat(jobs.get("200").countries()).containsExactly("DE");
        assertThat(jobs.get("200").usStates()).isEmpty();
        assertThat(jobs.get("300").countries()).containsExactly("US", "CA");
        assertThat(jobs.get("300").places()).isEqualTo(2);
    }

    @Test
    void workplaceNamesAreNormalized() {
        assertThat(ProviderLocations.workplace("OnSite")).isEqualTo("ON_SITE");
        assertThat(ProviderLocations.workplace("on-site")).isEqualTo("ON_SITE");
        assertThat(ProviderLocations.workplace("remote")).isEqualTo("REMOTE");
        assertThat(ProviderLocations.workplace("unspecified")).isNull();
        assertThat(ProviderLocations.workplace(null)).isNull();
    }

    private static JsonNode json(String text) {
        return JSON.readTree(text);
    }
}
