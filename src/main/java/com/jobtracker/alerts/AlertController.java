package com.jobtracker.alerts;

import com.jobtracker.accounts.SignedInUser;
import com.jobtracker.jobs.JobFilter;
import com.jobtracker.labels.RoleFamily;
import com.jobtracker.labels.Seniority;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

@Controller
class AlertController {

    private final AlertService alerts;
    private final AlertMatchingProperties matching;

    AlertController(AlertService alerts, AlertMatchingProperties matching) {
        this.alerts = alerts;
        this.matching = matching;
    }

    @GetMapping("/alerts")
    String list(SignedInUser user, Model model) {
        model.addAttribute("searches", alerts.list(user.id()));
        model.addAttribute("instantPerDay", matching.instantEmailsPerDay());
        model.addAttribute("digestTime", matching.digestTimeUtc());
        return "alerts";
    }

    @GetMapping("/alerts/new")
    String newForm(@RequestParam(name = "role", required = false) Set<RoleFamily> roles,
                   @RequestParam(name = "level", required = false) Set<Seniority> levels,
                   @RequestParam(defaultValue = "false") boolean excludeUnstated,
                   @RequestParam(defaultValue = "false") boolean remote,
                   SignedInUser user, Model model) {
        SearchForm form = roles == null && levels == null && !excludeUnstated && !remote
                ? SearchForm.blank()
                : new SearchForm(shownRoles(roles), statedLevels(levels), excludeUnstated, "", "", remote, null,
                        null, null, false);
        return form(model, form, "/alerts", null);
    }

    @PostMapping("/alerts")
    String create(@RequestParam(name = "role", required = false) Set<RoleFamily> roles,
                  @RequestParam(name = "level", required = false) Set<Seniority> levels,
                  @RequestParam(defaultValue = "false") boolean excludeUnstated,
                  @RequestParam(required = false) String keywords,
                  @RequestParam(required = false) String locations,
                  @RequestParam(defaultValue = "false") boolean remote,
                  @RequestParam(required = false) AlertFrequency frequency,
                  @RequestParam(name = "country", required = false) List<String> countries,
                  @RequestParam(name = "state", required = false) List<String> states,
                  @RequestParam(defaultValue = "false") boolean excludeNationwide,
                  SignedInUser user, Model model, HttpServletResponse response) {
        SearchForm form = new SearchForm(roles, levels, excludeUnstated, keywords, locations, remote, frequency,
                countries, states, excludeNationwide);
        try {
            alerts.create(user.id(), form.toSavedSearch());
            return "redirect:/alerts";
        } catch (InvalidSavedSearchException e) {
            response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
            return form(model, form, "/alerts", e.getMessage());
        }
    }

    @GetMapping("/alerts/{id}/edit")
    String editForm(@PathVariable long id, SignedInUser user, Model model) {
        return form(model, SearchForm.of(alerts.get(user.id(), id)), "/alerts/" + id, null);
    }

    @PostMapping("/alerts/{id}")
    String update(@PathVariable long id,
                  @RequestParam(name = "role", required = false) Set<RoleFamily> roles,
                  @RequestParam(name = "level", required = false) Set<Seniority> levels,
                  @RequestParam(defaultValue = "false") boolean excludeUnstated,
                  @RequestParam(required = false) String keywords,
                  @RequestParam(required = false) String locations,
                  @RequestParam(defaultValue = "false") boolean remote,
                  @RequestParam(required = false) AlertFrequency frequency,
                  @RequestParam(name = "country", required = false) List<String> countries,
                  @RequestParam(name = "state", required = false) List<String> states,
                  @RequestParam(defaultValue = "false") boolean excludeNationwide,
                  SignedInUser user, Model model, HttpServletResponse response) {
        SearchForm form = new SearchForm(roles, levels, excludeUnstated, keywords, locations, remote, frequency,
                countries, states, excludeNationwide);
        alerts.get(user.id(), id);
        try {
            alerts.update(user.id(), id, form.toSavedSearch());
            return "redirect:/alerts";
        } catch (InvalidSavedSearchException e) {
            response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
            return form(model, form, "/alerts/" + id, e.getMessage());
        }
    }

    @PostMapping("/alerts/{id}/daily")
    String switchToDaily(@PathVariable long id, SignedInUser user) {
        alerts.switchToDaily(user.id(), id);
        return "redirect:/alerts";
    }

    @PostMapping("/alerts/{id}/delete")
    String delete(@PathVariable long id, SignedInUser user) {
        alerts.delete(user.id(), id);
        return "redirect:/alerts";
    }

    private static String form(Model model, SearchForm form, String action, String error) {
        model.addAttribute("form", form);
        model.addAttribute("action", action);
        model.addAttribute("isNew", "/alerts".equals(action));
        model.addAttribute("error", error);
        model.addAttribute("roleOptions", JobFilter.SHOWN_ROLES);
        model.addAttribute("levelOptions", JobFilter.STATED_LEVELS);
        model.addAttribute("frequencyOptions", AlertFrequency.values());
        model.addAttribute("maxTerms", SavedSearch.MAX_TERMS);
        return "alert-form";
    }

    private static Set<RoleFamily> shownRoles(Set<RoleFamily> roles) {
        Set<RoleFamily> shown = EnumSet.copyOf(roles == null || roles.isEmpty() ? JobFilter.SHOWN_ROLES : roles);
        shown.retainAll(JobFilter.SHOWN_ROLES);
        return shown;
    }

    private static Set<Seniority> statedLevels(Set<Seniority> levels) {
        Set<Seniority> stated = levels == null || levels.isEmpty() ? EnumSet.noneOf(Seniority.class) : EnumSet.copyOf(levels);
        stated.retainAll(JobFilter.STATED_LEVELS);
        return stated;
    }
}
