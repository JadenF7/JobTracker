package com.jobtracker.jobs;

import com.jobtracker.labels.RoleFamily;
import com.jobtracker.labels.Seniority;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.Set;

@Controller
class JobController {

    private final JobSearch search;

    JobController(JobSearch search) {
        this.search = search;
    }

    @GetMapping("/")
    String jobs(@RequestParam(name = "role", required = false) Set<RoleFamily> roles,
                @RequestParam(name = "level", required = false) Set<Seniority> levels,
                @RequestParam(defaultValue = "false") boolean remote,
                @RequestParam(defaultValue = "false") boolean excludeUnstated,
                @RequestParam(required = false) Integer postedWithin,
                @RequestParam(required = false) String after,
                HttpServletRequest request,
                Model model) {
        JobFilter filter = new JobFilter(roles, levels, remote, !excludeUnstated, postedWithin);
        JobPage page = search.search(filter, JobCursor.parse(after));
        model.addAttribute("jobs", page.jobs());
        model.addAttribute("page", page);
        model.addAttribute("newestUrl", withAfter(request, null));
        if (page.hasMore()) {
            model.addAttribute("nextUrl", withAfter(request, page.next().token()));
        }
        model.addAttribute("filter", filter);
        model.addAttribute("roleOptions", JobFilter.SHOWN_ROLES);
        model.addAttribute("levelOptions", JobFilter.STATED_LEVELS);
        model.addAttribute("maxPostedWithin", JobFilter.MAX_POSTED_WITHIN_DAYS);
        return "jobs";
    }

    private static String withAfter(HttpServletRequest request, String token) {
        UriComponentsBuilder url = UriComponentsBuilder.fromPath(request.getRequestURI())
                .query(request.getQueryString());
        if (token == null) {
            url.replaceQueryParam("after");
        } else {
            url.replaceQueryParam("after", token);
        }
        return url.build().toUriString();
    }
}
