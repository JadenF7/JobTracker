package com.jobtracker.locations;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Types;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Component
public class JobLocationStore {

    public record Change(long postingId, LocationResolution resolution) {
    }

    private record Row(long postingId, int position, ResolvedLocation location) {
    }

    private final JdbcTemplate jdbc;

    JobLocationStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Map<String, StoredPosting> storedForCompany(long companyId) {
        Map<String, StoredPosting> stored = new HashMap<>();
        jdbc.query("SELECT id, external_id, location_fingerprint FROM job_postings WHERE company_id = ?",
                rs -> {
                    stored.put(rs.getString("external_id"),
                            new StoredPosting(rs.getLong("id"), rs.getString("location_fingerprint")));
                }, companyId);
        return stored;
    }

    public void replace(List<Change> changes) {
        if (changes.isEmpty()) {
            return;
        }
        jdbc.batchUpdate("""
                        UPDATE job_postings
                        SET workplace_type = ?, remote_scope = ?, location_fingerprint = ?, location_version = ?,
                            remote_countries = ?
                        WHERE id = ?""",
                changes, 500, (statement, change) -> {
                    LocationResolution resolution = change.resolution();
                    statement.setString(1, resolution.workplace().name());
                    if (resolution.remoteScope() == null) {
                        statement.setNull(2, Types.VARCHAR);
                    } else {
                        statement.setString(2, resolution.remoteScope().name());
                    }
                    statement.setString(3, resolution.fingerprint());
                    statement.setInt(4, LocationResolver.VERSION);
                    statement.setArray(5, statement.getConnection().createArrayOf("text",
                            resolution.remoteCountries().toArray()));
                    statement.setLong(6, change.postingId());
                });
        writeRows(changes);
    }

    public int replaceIfOutdated(List<Change> changes) {
        List<Object[]> arguments = changes.stream().map(change -> new Object[]{
                change.resolution().workplace().name(),
                change.resolution().remoteScope() == null ? null : change.resolution().remoteScope().name(),
                change.resolution().fingerprint(), LocationResolver.VERSION,
                change.resolution().remoteCountries().toArray(String[]::new), change.postingId(),
                LocationResolver.VERSION}).toList();
        int[] updated = jdbc.batchUpdate("""
                UPDATE job_postings
                SET workplace_type = ?, remote_scope = ?, location_fingerprint = ?, location_version = ?,
                    remote_countries = ?
                WHERE id = ? AND location_version < ?""", arguments);
        List<Change> applied = new ArrayList<>();
        for (int i = 0; i < changes.size(); i++) {
            if (updated[i] == 1) {
                applied.add(changes.get(i));
            }
        }
        writeRows(applied);
        return applied.size();
    }

    private void writeRows(List<Change> changes) {
        if (changes.isEmpty()) {
            return;
        }
        jdbc.batchUpdate("DELETE FROM job_posting_locations WHERE job_posting_id = ?", changes, 500,
                (statement, change) -> statement.setLong(1, change.postingId()));
        List<Row> rows = new ArrayList<>();
        for (Change change : changes) {
            List<ResolvedLocation> locations = change.resolution().locations();
            for (int i = 0; i < locations.size(); i++) {
                rows.add(new Row(change.postingId(), i, locations.get(i)));
            }
        }
        jdbc.batchUpdate("""
                        INSERT INTO job_posting_locations
                            (job_posting_id, position, country_code, region_code, city, raw_location, source)
                        VALUES (?, ?, ?, ?, ?, ?, ?)""",
                rows, 500, (statement, row) -> {
                    statement.setLong(1, row.postingId());
                    statement.setInt(2, row.position());
                    statement.setString(3, row.location().countryCode());
                    statement.setString(4, row.location().regionCode());
                    statement.setString(5, row.location().city());
                    statement.setString(6, row.location().rawLocation());
                    statement.setString(7, row.location().source().name());
                });
    }

    public record StoredPosting(long id, String fingerprint) {
    }
}
