package com.jobtracker.ingestion;

import com.jobtracker.IntegrationTest;
import com.jobtracker.jobs.Company;
import com.jobtracker.jobs.CompanyRepository;
import com.jobtracker.jobs.Source;
import com.jobtracker.labels.TitleClassifier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import static org.assertj.core.api.Assertions.assertThat;

@IntegrationTest
class LabelBackfillTest {

    @Autowired
    private LabelBackfill backfill;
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
    void relabelsPostingsFromAnOlderClassifierVersion() {
        insert("1", "Senior Data Scientist", "OTHER", "NOT_STATED", 0);

        assertThat(backfill.relabelOutdated()).isEqualTo(1);

        assertThat(labels("1")).isEqualTo("DATA|SENIOR|" + TitleClassifier.CLASSIFIER_VERSION);
    }

    @Test
    void leavesCurrentPostingsAlone() {
        insert("1", "Senior Data Scientist", "OTHER", "NOT_STATED", TitleClassifier.CLASSIFIER_VERSION);

        assertThat(backfill.relabelOutdated()).isZero();

        assertThat(labels("1")).isEqualTo("OTHER|NOT_STATED|" + TitleClassifier.CLASSIFIER_VERSION);
    }

    @Test
    void relabelsEveryRowAcrossSeveralBatches() {
        jdbc.sql("""
                        INSERT INTO job_postings (company_id, external_id, title, url, role_family, seniority,
                                                  classifier_version)
                        SELECT ?, n::text, 'Software Engineer II', 'https://example.com/' || n, 'OTHER', 'NOT_STATED', 0
                        FROM generate_series(1, 1201) AS n""")
                .param(acmeId).update();

        assertThat(backfill.relabelOutdated()).isEqualTo(1201);

        assertThat(jdbc.sql("SELECT count(*) FROM job_postings WHERE role_family = 'SOFTWARE' AND seniority = 'MID'")
                .query(Integer.class).single()).isEqualTo(1201);
    }

    private void insert(String externalId, String title, String roleFamily, String seniority, int version) {
        jdbc.sql("""
                        INSERT INTO job_postings (company_id, external_id, title, url, role_family, seniority,
                                                  classifier_version)
                        VALUES (?, ?, ?, ?, ?, ?, ?)""")
                .params(acmeId, externalId, title, "https://example.com/" + externalId, roleFamily, seniority, version)
                .update();
    }

    private String labels(String externalId) {
        return jdbc.sql("""
                        SELECT role_family || '|' || seniority || '|' || classifier_version
                        FROM job_postings WHERE external_id = ?""")
                .param(externalId).query(String.class).single();
    }
}
