package com.jobtracker.accounts;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class GoogleCredentialsCheckTest {

    @Test
    void startsWhenBothAreSet() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("GOOGLE_CLIENT_ID", "id")
                .withProperty("GOOGLE_CLIENT_SECRET", "secret");

        assertThatCode(() -> new GoogleCredentialsCheck(environment)).doesNotThrowAnyException();
    }

    @Test
    void namesBothWhenNeitherIsSet() {
        assertThatIllegalStateException()
                .isThrownBy(() -> new GoogleCredentialsCheck(new MockEnvironment()))
                .withMessageContaining("Set GOOGLE_CLIENT_ID and GOOGLE_CLIENT_SECRET");
    }

    @Test
    void namesOnlyTheMissingOne() {
        MockEnvironment environment = new MockEnvironment().withProperty("GOOGLE_CLIENT_ID", "id");

        assertThatIllegalStateException()
                .isThrownBy(() -> new GoogleCredentialsCheck(environment))
                .withMessageContaining("Set GOOGLE_CLIENT_SECRET before")
                .withMessageNotContaining("GOOGLE_CLIENT_ID");
    }

    @Test
    void treatsBlankAsMissing() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("GOOGLE_CLIENT_ID", "id")
                .withProperty("GOOGLE_CLIENT_SECRET", "  ");

        assertThatIllegalStateException()
                .isThrownBy(() -> new GoogleCredentialsCheck(environment))
                .withMessageContaining("GOOGLE_CLIENT_SECRET");
    }
}
