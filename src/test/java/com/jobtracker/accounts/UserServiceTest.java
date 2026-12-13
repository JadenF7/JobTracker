package com.jobtracker.accounts;

import com.jobtracker.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;

@IntegrationTest
class UserServiceTest {

    @Autowired
    private UserService users;
    @Autowired
    private AppUserRepository repository;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private TransactionTemplate transaction;

    @BeforeEach
    void setUp() {
        jdbc.sql("TRUNCATE users RESTART IDENTITY CASCADE").update();
    }

    @Test
    void firstSignInCreatesExactlyOneUser() {
        AppUser user = users.recordSignIn("google-123", "ada@example.com", "Ada Lovelace");

        assertThat(repository.count()).isEqualTo(1);
        assertThat(user.getId()).isNotNull();
        assertThat(user.getGoogleSubject()).isEqualTo("google-123");
        assertThat(user.getEmail()).isEqualTo("ada@example.com");
        assertThat(user.getName()).isEqualTo("Ada Lovelace");
        assertThat(user.getCreatedAt()).isNotNull();
    }

    @Test
    void secondSignInDoesNotCreateADuplicate() {
        AppUser first = users.recordSignIn("google-123", "ada@example.com", "Ada Lovelace");
        AppUser second = users.recordSignIn("google-123", "ada@example.com", "Ada Lovelace");

        assertThat(repository.count()).isEqualTo(1);
        assertThat(second.getId()).isEqualTo(first.getId());
    }

    @Test
    void changedEmailAndNameAreUpdatedOnTheSameUser() {
        AppUser first = users.recordSignIn("google-123", "ada@example.com", "Ada Lovelace");
        AppUser later = users.recordSignIn("google-123", "ada@newmail.example", "Ada King");

        assertThat(repository.count()).isEqualTo(1);
        assertThat(later.getId()).isEqualTo(first.getId());
        assertThat(later.getEmail()).isEqualTo("ada@newmail.example");
        assertThat(later.getName()).isEqualTo("Ada King");
    }

    @Test
    void unchangedSignInWritesNothing() {
        users.recordSignIn("google-123", "ada@example.com", "Ada Lovelace");

        assertThat(upsert("google-123", "ada@example.com", "Ada Lovelace")).isZero();
        assertThat(upsert("google-123", "ada@example.com", "Ada King")).isEqualTo(1);
    }

    @Test
    void differentGoogleAccountsAreDifferentUsers() {
        users.recordSignIn("google-123", "ada@example.com", "Ada");
        users.recordSignIn("google-456", "grace@example.com", "Grace");

        assertThat(repository.count()).isEqualTo(2);
    }

    @Test
    void deleteRemovesOnlyThatUser() {
        AppUser ada = users.recordSignIn("google-123", "ada@example.com", "Ada");
        AppUser grace = users.recordSignIn("google-456", "grace@example.com", "Grace");

        assertThat(users.delete(ada.getId())).isTrue();
        assertThat(users.delete(ada.getId())).isFalse();
        assertThat(repository.findAll()).extracting(AppUser::getId).containsExactly(grace.getId());
        assertThat(users.findIdForSubject("google-123")).isEmpty();
    }

    @Test
    void signingInAgainAfterDeletionStartsANewAccount() {
        AppUser before = users.recordSignIn("google-123", "ada@example.com", "Ada");
        users.delete(before.getId());

        AppUser after = users.recordSignIn("google-123", "ada@example.com", "Ada");

        assertThat(after.getId()).isNotEqualTo(before.getId());
    }

    private int upsert(String googleSubject, String email, String name) {
        return transaction.execute(status -> repository.upsert(googleSubject, email, name));
    }
}
