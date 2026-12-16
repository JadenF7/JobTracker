package com.jobtracker.accounts;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Component;

@Component
class GoogleSignIn implements OAuth2UserService<OidcUserRequest, OidcUser> {

    private final OAuth2UserService<OidcUserRequest, OidcUser> google;
    private final UserService users;
    private final AccessProperties access;

    @Autowired
    GoogleSignIn(UserService users, AccessProperties access) {
        this(new OidcUserService(), users, access);
    }

    GoogleSignIn(OAuth2UserService<OidcUserRequest, OidcUser> google, UserService users, AccessProperties access) {
        this.google = google;
        this.users = users;
        this.access = access;
    }

    @Override
    public OidcUser loadUser(OidcUserRequest request) {
        OidcUser user = google.loadUser(request);
        if (user.getEmail() == null || user.getEmail().isBlank()) {
            throw new OAuth2AuthenticationException(new OAuth2Error("missing_email"),
                    "Google did not share an email address");
        }
        if (!access.admits(user.getEmail(), user.getEmailVerified())) {
            throw new OAuth2AuthenticationException(new OAuth2Error(SignInFailureHandler.NOT_INVITED),
                    "This Google account is not on the tester list");
        }
        users.recordSignIn(user.getSubject(), user.getEmail(), user.getFullName());
        return user;
    }
}
