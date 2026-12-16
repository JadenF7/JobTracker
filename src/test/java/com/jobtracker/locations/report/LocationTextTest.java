package com.jobtracker.locations.report;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class LocationTextTest {

    @ParameterizedTest
    @CsvSource(delimiter = ';', value = {
            "Austin, TX; US; TX; CITY, STATE",
            "Costa Mesa, California, United States; US; CA; CITY, STATE, COUNTRY",
            "San Mateo, CA United States; US; CA; CITY, STATE, COUNTRY",
            "New York, NY; US; NY; CITY, STATE",
            "New York, New York, United States; US; NY; CITY, STATE, COUNTRY",
            "Washington, DC; US; DC; CITY, STATE",
            "Portland, OR; US; OR; CITY, STATE",
            "Massachusetts - Boston; US; MA; STATE, CITY",
            "Texas; US; TX; STATE",
            "Tokyo, Japan; JP; ''; CITY, COUNTRY",
            "London, UK; GB; ''; CITY, COUNTRY",
            "Singapore; SG; ''; COUNTRY",
            "United States; US; ''; COUNTRY"})
    void readsCountryAndState(String location, String country, String state, String shape) {
        LocationText.Reading reading = LocationText.read(location);

        assertThat(reading.countries()).containsExactly(country);
        assertThat(reading.usStates()).isEqualTo(state.isEmpty() ? Set.of() : Set.of(state));
        assertThat(reading.shape()).isEqualTo(shape);
        assertThat(reading.places()).isEqualTo(1);
    }

    @ParameterizedTest
    @CsvSource(delimiter = ';', value = {
            "Remote - US; US", "Remote - USA; US", "United States - Remote; US", "Remote-US; US",
            "US Remote; US", "Remote (Canada); CA", "Remote, California; US"})
    void readsRemoteWithACountry(String location, String country) {
        LocationText.Reading reading = LocationText.read(location);

        assertThat(reading.remote()).isTrue();
        assertThat(reading.countries()).containsExactly(country);
    }

    @Test
    void aBareRemoteHasNoGeography() {
        LocationText.Reading reading = LocationText.read("Remote");

        assertThat(reading.remote()).isTrue();
        assertThat(reading.hasGeography()).isFalse();
        assertThat(reading.cities()).isEmpty();
        assertThat(reading.shape()).isEqualTo("REMOTE");
    }

    @Test
    void worldwideRemoteIsNotUnknown() {
        LocationText.Reading reading = LocationText.read("Remote - Worldwide");

        assertThat(reading.worldwide()).isTrue();
        assertThat(reading.hasGeography()).isTrue();
    }

    @Test
    void aBareCityNeedsACityTable() {
        LocationText.Reading reading = LocationText.read("San Francisco");

        assertThat(reading.cityOnly()).isTrue();
        assertThat(reading.cities()).containsExactly("san francisco");
    }

    @Test
    void hybridAloneSaysNothingAboutWhere() {
        LocationText.Reading reading = LocationText.read("Hybrid");

        assertThat(reading.hybrid()).isTrue();
        assertThat(reading.empty()).isTrue();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '#', value = {
            "San Francisco, CA | New York City, NY# 2",
            "San Francisco, CA; New York, NY; Seattle, WA# 3",
            "San Francisco, CA, New York, NY# 2",
            "London / Paris# 2",
            "Remote - US or Canada# 2"})
    void countsSeveralPlaces(String location, int places) {
        LocationText.Reading reading = LocationText.read(location);

        assertThat(reading.places()).isEqualTo(places);
        assertThat(reading.shape()).startsWith("MULTIPLE: ");
    }

    @Test
    void severalPlacesKeepEveryState() {
        LocationText.Reading reading = LocationText.read("San Francisco, CA | New York City, NY");

        assertThat(reading.usStates()).containsExactly("CA", "NY");
        assertThat(reading.cities()).isEqualTo(List.of("san francisco", "new york city"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '#', value = {"N/A", "TBD", "LOCATION", "Unknown"})
    void placeholdersAreNotCities(String location) {
        LocationText.Reading reading = LocationText.read(location);

        assertThat(reading.placeholder()).isTrue();
        assertThat(reading.cities()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '#', value = {"Vancouver, BC# CA", "Toronto, Ontario# CA", "Bengaluru, Karnataka# IN"})
    void foreignProvincesNameTheirCountry(String location, String country) {
        LocationText.Reading reading = LocationText.read(location);

        assertThat(reading.countries()).containsExactly(country);
        assertThat(reading.usStates()).isEmpty();
    }

    @Test
    void slashesWithoutSpacesSeparatePlaces() {
        assertThat(LocationText.read("Dublin/London").places()).isEqualTo(2);
        assertThat(LocationText.read("US/Canada").countries()).containsExactly("US", "CA");
    }

    @Test
    void aBlankLocationIsEmpty() {
        assertThat(LocationText.read("  ").shape()).isEqualTo("(blank)");
        assertThat(LocationText.read(null).places()).isZero();
    }
}
