package com.jobtracker.jobs;

import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
class JobController {

    private static final int PAGE_SIZE = 100;

    private final JobPostingRepository postings;

    JobController(JobPostingRepository postings) {
        this.postings = postings;
    }

    @GetMapping("/")
    String newestJobs(Model model) {
        model.addAttribute("jobs", postings.findNewest(Limit.of(PAGE_SIZE)));
        return "jobs";
    }
}
