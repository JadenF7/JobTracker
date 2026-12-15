package com.jobtracker.alerts;

import com.jobtracker.IntegrationTest;
import com.jobtracker.accounts.UserService;
import com.jobtracker.labels.RoleFamily;
import com.jobtracker.labels.Seniority;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.sql.Array;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@IntegrationTest
class AlertServiceTest {

    @Autowired
    private AlertService alerts;
    @Autowired
    private UserService users;
    @Autowired
    private JdbcClient jdbc;

    private long ada;
    private long grace;

    @BeforeEach
    void setUp() {
        jdbc.sql("TRUNCATE users RESTART IDENTITY CASCADE").update();
        ada = users.recordSignIn("google-ada", "ada@example.com", "Ada").getId();
        grace = users.recordSignIn("google-grace", "grace@example.com", "Grace").getId();
    }

    @Test
    void aSearchIsStoredAsTextArraysAndReadBackTheSame() throws Exception {
        SavedSearch search = new SavedSearch(Set.of(RoleFamily.SOFTWARE, RoleFamily.DATA), Set.of(Seniority.ENTRY),
                false, List.of("backend", "Platform"), List.of("New York"), true, AlertFrequency.DAILY);

        long id = alerts.create(ada, search);

        assertThat(alerts.get(ada, id)).isEqualTo(search);
        assertThat(column(id, "role_families")).containsExactlyInAnyOrder("SOFTWARE", "DATA");
        assertThat(column(id, "seniorities")).containsExactly("ENTRY");
        assertThat(column(id, "keywords")).containsExactly("backend", "Platform");
        assertThat(jdbc.sql("SELECT frequency FROM alert_subscriptions WHERE id = ?").param(id)
                .query(String.class).single()).isEqualTo("DAILY");
    }

    @Test
    void listShowsOnlyYourOwnSearchesOldestFirst() {
        long first = alerts.create(ada, search(RoleFamily.SOFTWARE));
        alerts.create(grace, search(RoleFamily.DATA));
        long second = alerts.create(ada, search(RoleFamily.SECURITY));

        assertThat(alerts.list(ada)).extracting(SavedSearchView::id).containsExactly(first, second);
        assertThat(alerts.list(grace)).hasSize(1);
    }

    @Test
    void updateReplacesTheCriteria() {
        long id = alerts.create(ada, search(RoleFamily.SOFTWARE));
        SavedSearch changed = new SavedSearch(Set.of(RoleFamily.AI_ML), Set.of(), true, List.of(), List.of(), false,
                AlertFrequency.DAILY);

        alerts.update(ada, id, changed);

        assertThat(alerts.get(ada, id)).isEqualTo(changed);
    }

    @Test
    void someoneElsesSearchCannotBeReadChangedOrDeleted() {
        long adas = alerts.create(ada, search(RoleFamily.SOFTWARE));

        assertThatThrownBy(() -> alerts.get(grace, adas)).isInstanceOf(SavedSearchNotFoundException.class);
        assertThatThrownBy(() -> alerts.update(grace, adas, search(RoleFamily.DATA)))
                .isInstanceOf(SavedSearchNotFoundException.class);
        assertThatThrownBy(() -> alerts.delete(grace, adas)).isInstanceOf(SavedSearchNotFoundException.class);

        assertThat(alerts.get(ada, adas)).isEqualTo(search(RoleFamily.SOFTWARE));
    }

    @Test
    void deleteRemovesTheSearch() {
        long id = alerts.create(ada, search(RoleFamily.SOFTWARE));

        alerts.delete(ada, id);

        assertThat(alerts.list(ada)).isEmpty();
        assertThatThrownBy(() -> alerts.delete(ada, id)).isInstanceOf(SavedSearchNotFoundException.class);
    }

    @Test
    void deletingAnAccountDeletesItsSearches() {
        alerts.create(ada, search(RoleFamily.SOFTWARE));
        alerts.create(ada, search(RoleFamily.DATA));
        alerts.create(grace, search(RoleFamily.SECURITY));

        users.delete(ada);

        assertThat(jdbc.sql("SELECT user_id FROM alert_subscriptions").query(Long.class).list()).containsExactly(grace);
    }

    @Test
    void theDatabaseRejectsValuesTheAppWouldNever() {
        assertThatThrownBy(() -> insert("{OTHER}", "{}", "INSTANT")).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insert("{}", "{}", "INSTANT")).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insert("{SOFTWARE}", "{NOT_STATED}", "INSTANT")).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> insert("{SOFTWARE}", "{}", "WEEKLY")).isInstanceOf(DataIntegrityViolationException.class);
        insert("{SOFTWARE}", "{ENTRY}", "DAILY");
    }

    private void insert(String roles, String levels, String frequency) {
        jdbc.sql("""
                        INSERT INTO alert_subscriptions (user_id, role_families, seniorities, frequency, unsubscribe_token)
                        VALUES (?, ?::text[], ?::text[], ?, gen_random_uuid()::text)""")
                .params(ada, roles, levels, frequency).update();
    }

    private List<String> column(long id, String name) throws Exception {
        Array array = jdbc.sql("SELECT " + name + " FROM alert_subscriptions WHERE id = ?").param(id)
                .query((rs, row) -> rs.getArray(1)).single();
        return List.of((String[]) array.getArray());
    }

    private static SavedSearch search(RoleFamily role) {
        return new SavedSearch(Set.of(role), Set.of(), true, List.of(), List.of(), false, AlertFrequency.INSTANT);
    }
}
