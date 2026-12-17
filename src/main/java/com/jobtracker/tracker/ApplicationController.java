package com.jobtracker.tracker;

import com.jobtracker.accounts.SignedInUser;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.ArrayList;
import java.util.List;

@Controller
class ApplicationController {

    private final ApplicationService applications;

    ApplicationController(ApplicationService applications) {
        this.applications = applications;
    }

    record StatusTab(String label, int count, String url, boolean current) {
    }

    @GetMapping("/applications")
    String list(@RequestParam(defaultValue = "") String search, @RequestParam(required = false) ApplicationStatus status,
                SignedInUser user, Model model) {
        TrackerView view = new TrackerView(search, status);
        ApplicationList list = ApplicationList.of(applications.list(user.id()), view.search(), status);
        List<StatusTab> tabs = new ArrayList<>();
        tabs.add(new StatusTab("All", list.matchingSearch(), view.withStatus(null), status == null));
        list.counts().forEach((each, count) ->
                tabs.add(new StatusTab(each.label(), count, view.withStatus(each), each == status)));
        model.addAttribute("applications", list.shown());
        model.addAttribute("total", list.total());
        model.addAttribute("tabs", tabs);
        model.addAttribute("view", view);
        return "applications";
    }

    @GetMapping("/applications/{id}")
    String details(@PathVariable long id, @RequestParam(defaultValue = "") String search,
                   @RequestParam(required = false) ApplicationStatus listStatus, SignedInUser user, Model model) {
        model.addAttribute("details", applications.details(user.id(), id));
        model.addAttribute("maxNotesLength", ApplicationService.MAX_NOTES_LENGTH);
        model.addAttribute("view", new TrackerView(search, listStatus));
        return "application";
    }

    @PostMapping("/applications/{id}/status")
    String changeStatus(@PathVariable long id, @RequestParam ApplicationStatus status,
                        @RequestParam(defaultValue = "") String search,
                        @RequestParam(required = false) ApplicationStatus listStatus, SignedInUser user) {
        applications.changeStatus(user.id(), id, status);
        return "redirect:" + new TrackerView(search, listStatus).detailsUrl(id);
    }

    @PostMapping("/applications/{id}/notes")
    String updateNotes(@PathVariable long id, @RequestParam(defaultValue = "") String notes,
                       @RequestParam(defaultValue = "") String search,
                       @RequestParam(required = false) ApplicationStatus listStatus, SignedInUser user) {
        applications.updateNotes(user.id(), id, notes);
        return "redirect:" + new TrackerView(search, listStatus).detailsUrl(id);
    }
}
