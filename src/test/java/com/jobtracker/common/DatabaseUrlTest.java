package com.jobtracker.common;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

class DatabaseUrlTest {

    @Test
    void turnsAPostgresUrlIntoSpringSettings() {
        assertThat(DatabaseUrl.toSpring("postgresql://jobtracker:p%40ss+w0rd@dpg-abc123-a:5432/jobtracker_db"))
                .containsEntry("spring.datasource.url", "jdbc:postgresql://dpg-abc123-a:5432/jobtracker_db")
                .containsEntry("spring.datasource.username", "jobtracker")
                .containsEntry("spring.datasource.password", "p@ss+w0rd");
    }

    @Test
    void keepsQueryOptionsAndCopesWithoutAPort() {
        assertThat(DatabaseUrl.toSpring("postgres://u:p@db.example.com/app?sslmode=require"))
                .containsEntry("spring.datasource.url", "jdbc:postgresql://db.example.com/app?sslmode=require");
    }

    @ParameterizedTest
    @ValueSource(strings = {"mysql://u:p@host/db", "postgresql://u:p@host", "postgresql://u:secret@/db", "not a url"})
    void rejectsAnythingElseWithoutEchoingThePassword(String url) {
        assertThatIllegalStateException()
                .isThrownBy(() -> DatabaseUrl.toSpring(url))
                .withMessageContaining("DATABASE_URL")
                .withMessageNotContaining("secret");
    }

    @Test
    void blankSpringDatasourceVariablesDoNotHideIt() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("DATABASE_URL", "postgresql://u:p@db/app")
                .withProperty("spring.datasource.url", "")
                .withProperty("spring.datasource.username", " ")
                .withProperty("spring.datasource.password", "");

        new DatabaseUrl().postProcessEnvironment(environment, null);

        assertThat(environment.getProperty("spring.datasource.url")).isEqualTo("jdbc:postgresql://db/app");
        assertThat(environment.getProperty("spring.datasource.username")).isEqualTo("u");
        assertThat(environment.getProperty("spring.datasource.password")).isEqualTo("p");
    }

    @Test
    void anExplicitUserOrPasswordStillWinsOverTheUrlsOwn() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("DATABASE_URL", "postgresql://u:p@db/app")
                .withProperty("spring.datasource.username", "chosen");

        new DatabaseUrl().postProcessEnvironment(environment, null);

        assertThat(environment.getProperty("spring.datasource.url")).isEqualTo("jdbc:postgresql://db/app");
        assertThat(environment.getProperty("spring.datasource.username")).isEqualTo("chosen");
        assertThat(environment.getProperty("spring.datasource.password")).isEqualTo("p");
    }

    @Test
    void withoutADatabaseUrlNothingChanges() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("spring.datasource.url", "jdbc:postgresql://chosen/db");

        new DatabaseUrl().postProcessEnvironment(environment, null);

        assertThat(environment.getPropertySources().contains("DATABASE_URL")).isFalse();
    }

    @Test
    void anExplicitSpringDatasourceWins() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("DATABASE_URL", "postgresql://u:p@other/db")
                .withProperty("spring.datasource.url", "jdbc:postgresql://chosen/db");

        new DatabaseUrl().postProcessEnvironment(environment, null);

        assertThat(environment.getProperty("spring.datasource.url")).isEqualTo("jdbc:postgresql://chosen/db");
        assertThat(environment.getProperty("spring.datasource.username")).isNull();
    }
}
