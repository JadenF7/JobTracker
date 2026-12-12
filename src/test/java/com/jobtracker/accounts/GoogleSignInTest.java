package com.jobtracker.accounts;

import com.jobtracker.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@IntegrationTest
class GoogleSignInTest {

    @Autowired
    private UserService users;
    @Autowired
    private AppUserRepository repository;
    @Autowired
    private JdbcClient jdbc;

    private GoogleSignIn signIn;

    @BeforeEach
    void setUp() {
        jdbc.sql("TRUNCATE users RESTART IDENTITY CASCADE").update();
        signIn = new GoogleSignIn(request -> new DefaultOidcUser(List.of(), request.getIdToken()), users);
    }

    @Test
    void signingInWithGoogleRecordsTheUser() {
        OidcUser user = signIn.loadUser(request("google-123", "ada@example.com", "Ada Lovelace"));

        assertThat(user.getSubject()).isEqualTo("google-123");
        AppUser stored = repository.findByGoogleSubject("google-123").orElseThrow();
        assertThat(stored.getEmail()).isEqualTo("ada@example.com");
        assertThat(stored.getName()).isEqualTo("Ada Lovelace");
    }

    @Test
    void signingInTwiceKeepsOneUser() {
        signIn.loadUser(request("google-123", "ada@example.com", "Ada Lovelace"));
        signIn.loadUser(request("google-123", "ada@example.com", "Ada Lovelace"));

        assertThat(repository.count()).isEqualTo(1);
    }

    @Test
    void googleAccountWithoutAnEmailIsRefusedAndNotStored() {
        assertThatThrownBy(() -> signIn.loadUser(request("google-123", null, "Ada Lovelace")))
                .isInstanceOf(OAuth2AuthenticationException.class);

        assertThat(repository.count()).isZero();
    }

    private static OidcUserRequest request(String subject, String email, String name) {
        Instant now = Instant.now();
        OidcIdToken.Builder idToken = OidcIdToken.withTokenValue("id-token")
                .subject(subject)
                .issuedAt(now)
                .expiresAt(now.plusSeconds(60))
                .claim("name", name);
        if (email != null) {
            idToken.claim("email", email);
        }
        return new OidcUserRequest(
                CommonOAuth2Provider.GOOGLE.getBuilder("google").clientId("test").clientSecret("test").build(),
                new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "access-token", now, now.plusSeconds(60)),
                idToken.build());
    }
}
