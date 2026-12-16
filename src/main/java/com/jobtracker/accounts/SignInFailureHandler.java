package com.jobtracker.accounts;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.web.DefaultRedirectStrategy;
import org.springframework.security.web.RedirectStrategy;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;

import java.io.IOException;

class SignInFailureHandler implements AuthenticationFailureHandler {

    static final String NOT_INVITED = "not_invited";

    private final RedirectStrategy redirect = new DefaultRedirectStrategy();

    @Override
    public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
                                        AuthenticationException exception) throws IOException {
        boolean notInvited = exception instanceof OAuth2AuthenticationException oauth
                && NOT_INVITED.equals(oauth.getError().getErrorCode());
        redirect.sendRedirect(request, response, notInvited ? "/welcome?notInvited" : "/welcome?signInFailed");
    }
}
