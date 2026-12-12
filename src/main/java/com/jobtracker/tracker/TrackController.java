package com.jobtracker.tracker;

import com.jobtracker.accounts.UserService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.view.RedirectView;

import java.util.Optional;

@Controller
class TrackController {

    private final ApplicationService applications;
    private final UserService users;

    TrackController(ApplicationService applications, UserService users) {
        this.applications = applications;
        this.users = users;
    }

    @PostMapping("/applications/track")
    RedirectView track(@RequestParam long jobId,
                       @RequestParam(required = false) String returnTo,
                       @AuthenticationPrincipal OidcUser user) {
        Optional<Long> userId = users.findIdForSubject(user.getSubject());
        if (userId.isEmpty()) {
            return new RedirectView("/oauth2/authorization/google", true);
        }
        applications.track(userId.get(), jobId);
        RedirectView redirect = new RedirectView(localPathOrHome(returnTo), true);
        redirect.setExpandUriTemplateVariables(false);
        return redirect;
    }

    static String localPathOrHome(String returnTo) {
        if (returnTo == null
                || !returnTo.startsWith("/")
                || returnTo.startsWith("//")
                || returnTo.startsWith("/\\")
                || returnTo.chars().anyMatch(Character::isISOControl)) {
            return "/";
        }
        return returnTo;
    }
}
