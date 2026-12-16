package com.jobtracker.tracker;

import com.jobtracker.accounts.SignedInUser;
import com.jobtracker.tracker.link.InvalidLinkException;
import com.jobtracker.tracker.link.LinkResolver;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
class LinkController {

    private final LinkResolver links;
    private final ApplicationService applications;
    private final LinkLookupLimiter limiter;

    LinkController(LinkResolver links, ApplicationService applications, LinkLookupLimiter limiter) {
        this.links = links;
        this.applications = applications;
        this.limiter = limiter;
    }

    @GetMapping("/applications/new")
    String pasteForm(Model model) {
        addLimits(model);
        return "new-application";
    }

    @PostMapping("/applications/new")
    String lookUp(@RequestParam(defaultValue = "") String url, SignedInUser user, Model model,
                  HttpServletResponse response) {
        model.addAttribute("pasted", url);
        addLimits(model);
        var wait = limiter.tryAcquire(user.id());
        if (wait.isPresent()) {
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            long seconds = Math.max(1, (wait.get().toMillis() + 999) / 1000);
            response.setHeader("Retry-After", String.valueOf(seconds));
            long minutes = (seconds + 59) / 60;
            model.addAttribute("error", "You've looked up a lot of links in the last few minutes. Try again in "
                    + minutes + (minutes == 1 ? " minute." : " minutes."));
            return "new-application";
        }
        try {
            model.addAttribute("draft", links.resolve(url));
        } catch (InvalidLinkException e) {
            model.addAttribute("error", e.getMessage());
        }
        return "new-application";
    }

    @PostMapping("/applications")
    String save(@RequestParam String url, @RequestParam String company, @RequestParam String title,
                SignedInUser user) {
        long id = applications.createFromLink(user.id(), url, company, title);
        return "redirect:/applications/" + id;
    }

    private static void addLimits(Model model) {
        model.addAttribute("maxUrlLength", LinkResolver.MAX_URL_LENGTH);
        model.addAttribute("maxTextLength", ApplicationService.MAX_TEXT_LENGTH);
    }
}
