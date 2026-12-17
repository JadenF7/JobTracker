package com.jobtracker.jobs;

import com.jobtracker.accounts.UserService;
import com.jobtracker.labels.RoleFamily;
import com.jobtracker.labels.Seniority;
import com.jobtracker.locations.LocationCodes;
import com.jobtracker.locations.WorkplaceType;
import com.jobtracker.monitoring.SyncStatus;
import com.jobtracker.search.InvalidSearchException;
import com.jobtracker.search.SearchCriteria;
import com.jobtracker.search.SearchFields;
import com.jobtracker.search.SearchOptions;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.util.UriUtils;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

@Controller
class JobController {

    record Chip(String label, String removeUrl) {
    }

    private final JobSearch search;
    private final SearchOptions options;
    private final UserService users;

    private final SyncStatus syncStatus;

    JobController(JobSearch search, SearchOptions options, UserService users, SyncStatus syncStatus) {
        this.search = search;
        this.options = options;
        this.users = users;
        this.syncStatus = syncStatus;
    }

    @GetMapping("/")
    String jobs(@ModelAttribute("fields") SearchFields fields,
                @RequestParam(required = false) Integer postedWithin,
                @RequestParam(defaultValue = "false") boolean hideTracked,
                @RequestParam(required = false) String after,
                @AuthenticationPrincipal OidcUser user,
                HttpServletRequest request,
                Model model) {
        SearchCriteria criteria;
        try {
            criteria = fields.toCriteria();
        } catch (InvalidSearchException e) {
            throw new InvalidFilterException(e.getMessage());
        }
        JobFilter filter = new JobFilter(criteria, postedWithin, hideTracked && user != null);
        Long viewer = user == null ? null : users.findIdForSubject(user.getSubject()).orElse(null);
        JobPage page = search.search(filter, JobCursor.parse(after), viewer);
        SearchOptions.Choices choices = options.choicesFor(fields);

        model.addAttribute("jobs", page.jobs());
        model.addAttribute("page", page);
        model.addAttribute("updatedAgo", syncStatus.sinceLastSuccess().map(JobController::ago).orElse(null));
        model.addAttribute("newestUrl", without(request, "after", null));
        if (page.hasMore()) {
            model.addAttribute("nextUrl", url(request.getRequestURI(), request, Set.of("after"), null, null,
                    "after", page.next().token()));
        }
        model.addAttribute("filter", filter);
        model.addAttribute("choices", choices);
        model.addAttribute("roleOptions", JobFilter.SHOWN_ROLES);
        model.addAttribute("levelOptions", JobFilter.STATED_LEVELS);
        model.addAttribute("workplaceOptions", SearchCriteria.WORKPLACE_CHOICES);
        model.addAttribute("postedWithinOptions", postedWithinOptions(postedWithin));
        model.addAttribute("chips", chips(request, filter, fields, choices));
        model.addAttribute("saveSearchUrl", saveSearchUrl(request));
        return "jobs";
    }

    private static List<Integer> postedWithinOptions(Integer current) {
        TreeSet<Integer> days = new TreeSet<>(JobFilter.POSTED_WITHIN_PRESETS);
        if (current != null) {
            days.add(current);
        }
        return List.copyOf(days);
    }

    private static List<Chip> chips(HttpServletRequest request, JobFilter filter, SearchFields fields,
                                    SearchOptions.Choices choices) {
        SearchCriteria criteria = filter.criteria();
        List<Chip> chips = new ArrayList<>();
        if (!criteria.keywords().isEmpty()) {
            chips.add(chip(request, "Title has " + String.join(" or ", criteria.keywords()), "keywords", null));
        }
        for (RoleFamily role : criteria.roles()) {
            chips.add(chip(request, role.label(), "role", role.name()));
        }
        for (Seniority level : criteria.levels()) {
            chips.add(chip(request, level.label(), "level", level.name()));
        }
        if (!criteria.includeUnstatedLevel()) {
            chips.add(chip(request, "Level stated", "excludeUnstated", null));
        }
        for (String country : criteria.countries()) {
            chips.add(chip(request, LocationCodes.countryName(country), "country", country));
        }
        for (String state : criteria.usStates()) {
            chips.add(chip(request, LocationCodes.usStateName(state), "state", state));
        }
        if (criteria.filtersByPlace() && !criteria.includeNationwideRemote()) {
            chips.add(chip(request, "No nationwide remote", "excludeNationwide", null));
        }
        Map<String, String> companyNames = new java.util.HashMap<>();
        choices.companies().forEach(option -> companyNames.put(option.value(), option.label()));
        for (Long company : criteria.companies()) {
            chips.add(chip(request, companyNames.getOrDefault(String.valueOf(company), "Company " + company),
                    "company", String.valueOf(company)));
        }
        for (WorkplaceType workplace : criteria.workplaces()) {
            chips.add(chip(request, workplace.label(), "workplace", workplace.name()));
        }
        if (criteria.remoteOnly()) {
            chips.add(chip(request, "Remote only", "remote", null));
        }
        if (!criteria.locationText().isEmpty()) {
            chips.add(chip(request, "Location has " + String.join(" or ", criteria.locationText()), "locations", null));
        }
        if (filter.postedWithinDays() != null) {
            chips.add(chip(request, filter.postedWithinDays() == 1 ? "Past 24 hours"
                    : "Past " + filter.postedWithinDays() + " days", "postedWithin", null));
        }
        if (filter.hideTracked()) {
            chips.add(chip(request, "Hiding tracked jobs", "hideTracked", null));
        }
        return chips;
    }

    private static Chip chip(HttpServletRequest request, String label, String name, String value) {
        return new Chip(label, without(request, name, value));
    }

    private static String saveSearchUrl(HttpServletRequest request) {
        return url("/alerts/new", request, Set.of("after", "postedWithin", "hideTracked"), null, null,
                "fromResults", "true");
    }

    /** The current page's address without one value of a filter, or the whole filter when value is null. */
    private static String without(HttpServletRequest request, String name, String value) {
        return url(request.getRequestURI(), request, Set.of("after"), name, value);
    }

    /** Every value is fully percent-encoded, so a keyword like C++ or R&D comes back exactly as typed. */
    private static String url(String path, HttpServletRequest request, Set<String> dropped, String name,
                              String value, String... extra) {
        List<String> pairs = new ArrayList<>();
        request.getParameterMap().forEach((param, values) -> {
            if (dropped.contains(param) || (param.equals(name) && value == null)) {
                return;
            }
            Arrays.stream(values)
                    .filter(v -> !param.equals(name) || !v.equalsIgnoreCase(value))
                    .forEach(v -> pairs.add(encode(param) + "=" + encode(v)));
        });
        for (int i = 0; i + 1 < extra.length; i += 2) {
            pairs.add(encode(extra[i]) + "=" + encode(extra[i + 1]));
        }
        return pairs.isEmpty() ? path : path + "?" + String.join("&", pairs);
    }

    private static String encode(String text) {
        return UriUtils.encode(text, StandardCharsets.UTF_8);
    }

    private static String ago(Duration age) {
        if (age.toMinutes() < 1) {
            return "just now";
        }
        if (age.toHours() < 1) {
            return age.toMinutes() + " min ago";
        }
        if (age.toDays() < 1) {
            return age.toHours() + " h ago";
        }
        return age.toDays() + " d ago";
    }
}
