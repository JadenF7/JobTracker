package com.jobtracker.accounts;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;

class AccessPropertiesTest {

    @Test
    void aCommaSeparatedVariableBindsToEveryTester() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("jobtracker.access.invite-only", "true")
                .withProperty("jobtracker.access.allowed-emails", "Ada@Example.com, grace@example.com,,");

        AccessProperties access = Binder.get(environment).bind("jobtracker.access", AccessProperties.class).get();

        assertThat(access.allowedEmails()).containsExactly("ada@example.com", "grace@example.com");
        assertThat(access.admits("GRACE@example.com", true)).isTrue();
        assertThat(access.admits("mallory@example.com", true)).isFalse();
    }

    @Test
    void openAccessAdmitsAnyone() {
        assertThat(new AccessProperties(false, null).admits("anyone@example.com", null)).isTrue();
    }
}
