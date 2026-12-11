package com.jobtracker.jobs;

import com.jobtracker.labels.RoleFamily;
import com.jobtracker.labels.Seniority;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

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
                Model model) {
        JobFilter filter = new JobFilter(roles, levels, remote, !excludeUnstated, postedWithin);
        model.addAttribute("jobs", search.search(filter));
        model.addAttribute("filter", filter);
        model.addAttribute("roleOptions", JobFilter.SHOWN_ROLES);
        model.addAttribute("levelOptions", JobFilter.STATED_LEVELS);
        model.addAttribute("maxPostedWithin", JobFilter.MAX_POSTED_WITHIN_DAYS);
        return "jobs";
    }
}
