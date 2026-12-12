package com.jobtracker.tracker;

import com.jobtracker.accounts.UserService;
import com.jobtracker.jobs.JobSearch;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

import java.util.Set;

@ControllerAdvice(basePackageClasses = JobSearch.class)
class JobsPageTrackingAdvice {

    private final ApplicationService applications;
    private final UserService users;

    JobsPageTrackingAdvice(ApplicationService applications, UserService users) {
        this.applications = applications;
        this.users = users;
    }

    @ModelAttribute("trackedJobIds")
    Set<Long> trackedJobIds(@AuthenticationPrincipal OidcUser user) {
        if (user == null) {
            return Set.of();
        }
        return users.findIdForSubject(user.getSubject())
                .map(applications::trackedPostingIds)
                .orElse(Set.of());
    }

    @ModelAttribute("returnTo")
    String returnTo(HttpServletRequest request) {
        String query = request.getQueryString();
        return query == null ? request.getRequestURI() : request.getRequestURI() + "?" + query;
    }
}
