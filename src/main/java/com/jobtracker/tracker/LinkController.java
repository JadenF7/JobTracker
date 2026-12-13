package com.jobtracker.tracker;

import com.jobtracker.accounts.SignedInUser;
import com.jobtracker.tracker.link.InvalidLinkException;
import com.jobtracker.tracker.link.LinkResolver;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
class LinkController {

    private final LinkResolver links;
    private final ApplicationService applications;

    LinkController(LinkResolver links, ApplicationService applications) {
        this.links = links;
        this.applications = applications;
    }

    @GetMapping("/applications/new")
    String pasteForm(Model model) {
        addLimits(model);
        return "new-application";
    }

    @PostMapping("/applications/new")
    String lookUp(@RequestParam(defaultValue = "") String url, Model model) {
        model.addAttribute("pasted", url);
        try {
            model.addAttribute("draft", links.resolve(url));
        } catch (InvalidLinkException e) {
            model.addAttribute("error", e.getMessage());
        }
        addLimits(model);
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
