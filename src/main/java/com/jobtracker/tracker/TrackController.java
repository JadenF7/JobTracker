package com.jobtracker.tracker;

import com.jobtracker.accounts.SignedInUser;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.view.RedirectView;

@Controller
class TrackController {

    private final ApplicationService applications;

    TrackController(ApplicationService applications) {
        this.applications = applications;
    }

    @GetMapping("/applications/track")
    String confirm(@RequestParam long jobId, SignedInUser user, Model model) {
        model.addAttribute("preview", applications.previewTracking(user.id(), jobId));
        return "track";
    }

    @PostMapping("/applications/track")
    RedirectView track(@RequestParam long jobId, @RequestParam(required = false) String returnTo, SignedInUser user) {
        applications.track(user.id(), jobId);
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
