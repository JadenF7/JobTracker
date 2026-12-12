package com.jobtracker.tracker;

import com.jobtracker.accounts.SignedInUser;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
class ApplicationController {

    private final ApplicationService applications;

    ApplicationController(ApplicationService applications) {
        this.applications = applications;
    }

    @GetMapping("/applications")
    String list(SignedInUser user, Model model) {
        model.addAttribute("applications", applications.list(user.id()));
        return "applications";
    }

    @GetMapping("/applications/{id}")
    String details(@PathVariable long id, SignedInUser user, Model model) {
        model.addAttribute("details", applications.details(user.id(), id));
        model.addAttribute("maxNotesLength", ApplicationService.MAX_NOTES_LENGTH);
        return "application";
    }

    @PostMapping("/applications/{id}/status")
    String changeStatus(@PathVariable long id, @RequestParam ApplicationStatus status, SignedInUser user) {
        applications.changeStatus(user.id(), id, status);
        return "redirect:/applications/" + id;
    }

    @PostMapping("/applications/{id}/notes")
    String updateNotes(@PathVariable long id, @RequestParam(defaultValue = "") String notes, SignedInUser user) {
        applications.updateNotes(user.id(), id, notes);
        return "redirect:/applications/" + id;
    }
}
