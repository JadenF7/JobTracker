package com.jobtracker.alerts;

import com.jobtracker.search.SearchOptions;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Controller
class UnsubscribeController {

    static final String PATH = "/unsubscribe";
    static final String ALL_PATH = "/unsubscribe/all";

    private static final Logger log = LoggerFactory.getLogger(UnsubscribeController.class);

    private final AlertService alerts;
    private final SearchOptions options;

    UnsubscribeController(AlertService alerts, SearchOptions options) {
        this.alerts = alerts;
        this.options = options;
    }

    @GetMapping(PATH)
    String confirm(@RequestParam(name = "token", required = false) List<String> tokens, Model model,
                   HttpServletResponse response) {
        Set<String> unique = unique(tokens);
        List<SavedSearch> searches = alerts.findByUnsubscribeTokens(unique);
        if (searches.isEmpty()) {
            return notFound(model, response);
        }
        model.addAttribute("state", "confirm");
        model.addAttribute("searches", searches);
        model.addAttribute("companyNames", options.companyNames());
        model.addAttribute("tokens", unique);
        return "unsubscribe";
    }

    @PostMapping(PATH)
    String unsubscribe(@RequestParam(name = "token", required = false) List<String> tokens, Model model,
                       HttpServletResponse response) {
        int stopped = alerts.unsubscribe(unique(tokens));
        if (stopped == 0) {
            return notFound(model, response);
        }
        log.info("Stopped {} saved searches from an unsubscribe link", stopped);
        model.addAttribute("state", "done");
        model.addAttribute("stopped", stopped);
        return "unsubscribe";
    }

    @GetMapping(ALL_PATH)
    String confirmAll(@RequestParam(required = false) String token, Model model, HttpServletResponse response) {
        Optional<Long> searches = token == null ? Optional.empty() : alerts.countSearchesForUnsubscribeAll(token);
        if (searches.isEmpty()) {
            return notFound(model, response);
        }
        model.addAttribute("state", "confirm-all");
        model.addAttribute("count", searches.get());
        model.addAttribute("token", token);
        return "unsubscribe";
    }

    @PostMapping(ALL_PATH)
    String unsubscribeAll(@RequestParam(required = false) String token, Model model, HttpServletResponse response) {
        Optional<Integer> stopped = token == null ? Optional.empty() : alerts.unsubscribeAll(token);
        if (stopped.isEmpty()) {
            return notFound(model, response);
        }
        log.info("Stopped all {} saved searches of a user from an unsubscribe-all link", stopped.get());
        model.addAttribute("state", "done-all");
        return "unsubscribe";
    }

    private static String notFound(Model model, HttpServletResponse response) {
        response.setStatus(HttpServletResponse.SC_NOT_FOUND);
        model.addAttribute("state", "unknown");
        return "unsubscribe";
    }

    private static Set<String> unique(List<String> tokens) {
        return tokens == null ? Set.of() : tokens.stream().filter(t -> !t.isBlank()).collect(Collectors.toSet());
    }
}
