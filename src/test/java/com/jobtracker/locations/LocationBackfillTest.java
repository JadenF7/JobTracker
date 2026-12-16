package com.jobtracker.locations;

import com.jobtracker.IntegrationTest;
import com.jobtracker.jobs.Company;
import com.jobtracker.jobs.CompanyRepository;
import com.jobtracker.jobs.Source;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import static org.assertj.core.api.Assertions.assertThat;

@IntegrationTest
class LocationBackfillTest {

    @Autowired
    private LocationBackfill backfill;
    @Autowired
    private CompanyRepository companies;
    @Autowired
    private JdbcClient jdbc;

    private Long acmeId;

    @BeforeEach
    void setUp() {
        jdbc.sql("TRUNCATE job_postings, companies RESTART IDENTITY CASCADE").update();
        acmeId = companies.save(new Company("Acme", Source.GREENHOUSE, "acme")).getId();
    }

    @Test
    void resolvesEveryOlderRowFromItsTextAcrossBatches() {
        jdbc.sql("""
                        INSERT INTO job_postings (company_id, external_id, title, url, location, role_family, seniority,
                                                  classifier_version)
                        SELECT ?, n::text, 'Engineer', 'https://example.com/' || n, 'Austin, TX', 'OTHER',
                               'NOT_STATED', 0
                        FROM generate_series(1, 1201) AS n""")
                .param(acmeId).update();

        assertThat(backfill.resolveOutdated()).isEqualTo(1201);

        assertThat(jdbc.sql("SELECT count(*) FROM job_posting_locations WHERE region_code = 'TX'")
                .query(Integer.class).single()).isEqualTo(1201);
        assertThat(jdbc.sql("SELECT count(*) FROM job_postings WHERE location_version = ?")
                .param(LocationResolver.VERSION).query(Integer.class).single()).isEqualTo(1201);
        assertThat(backfill.resolveOutdated()).isZero();
    }

    @Test
    void leavesRowsThatASyncAlreadyResolved() {
        jdbc.sql("""
                        INSERT INTO job_postings (company_id, external_id, title, url, location, role_family, seniority,
                                                  classifier_version, location_version, workplace_type)
                        VALUES (?, '1', 'Engineer', 'https://example.com/1', 'San Francisco', 'OTHER', 'NOT_STATED', 0,
                                ?, 'HYBRID')""")
                .param(acmeId).param(LocationResolver.VERSION).update();

        assertThat(backfill.resolveOutdated()).isZero();

        assertThat(jdbc.sql("SELECT workplace_type FROM job_postings").query(String.class).single())
                .isEqualTo("HYBRID");
    }

    @Test
    void deletingAPostingDeletesItsLocations() {
        jdbc.sql("""
                        INSERT INTO job_postings (company_id, external_id, title, url, location, role_family, seniority,
                                                  classifier_version)
                        VALUES (?, '1', 'Engineer', 'https://example.com/1', 'Austin, TX', 'OTHER', 'NOT_STATED', 0)""")
                .param(acmeId).update();
        backfill.resolveOutdated();

        jdbc.sql("DELETE FROM job_postings").update();

        assertThat(jdbc.sql("SELECT count(*) FROM job_posting_locations").query(Integer.class).single()).isZero();
    }
}
