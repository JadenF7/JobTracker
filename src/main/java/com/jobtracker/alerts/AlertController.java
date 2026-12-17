package com.jobtracker.alerts;

import com.jobtracker.accounts.SignedInUser;
import com.jobtracker.jobs.JobFilter;
import com.jobtracker.labels.RoleFamily;
import com.jobtracker.labels.Seniority;
import com.jobtracker.search.SearchCriteria;
import com.jobtracker.search.SearchFields;
import com.jobtracker.search.SearchOptions;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.EnumSet;
import java.util.Set;

@Controller
class AlertController {

    private final AlertService alerts;
    private final AlertMatchingProperties matching;
    private final SearchOptions options;

    AlertController(AlertService alerts, AlertMatchingProperties matching, SearchOptions options) {
        this.alerts = alerts;
        this.matching = matching;
        this.options = options;
    }

    @GetMapping("/alerts")
    String list(SignedInUser user, Model model) {
        model.addAttribute("searches", alerts.list(user.id()));
        model.addAttribute("companyNames", options.companyNames());
        model.addAttribute("instantPerDay", matching.instantEmailsPerDay());
        model.addAttribute("digestTime", matching.digestTimeUtc());
        return "alerts";
    }

    @GetMapping("/alerts/new")
    String newForm(@ModelAttribute("query") SearchFields fields,
                   @RequestParam(defaultValue = "false") boolean fromResults,
                   SignedInUser user, Model model) {
        SearchForm form = fields.isEmpty() && !fromResults
                ? SearchForm.blank()
                : new SearchForm(fields.withRoles(shownRoles(fields.roles()), statedLevels(fields.levels())), null);
        model.addAttribute("fromResults", fromResults);
        return form(model, form, "/alerts", null);
    }

    @PostMapping("/alerts")
    String create(@ModelAttribute("query") SearchFields fields,
                  @RequestParam(required = false) AlertFrequency frequency,
                  SignedInUser user, Model model, HttpServletResponse response) {
        SearchForm form = new SearchForm(fields, frequency);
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
                  @ModelAttribute("query") SearchFields fields,
                  @RequestParam(required = false) AlertFrequency frequency,
                  SignedInUser user, Model model, HttpServletResponse response) {
        SearchForm form = new SearchForm(fields, frequency);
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

    private String form(Model model, SearchForm form, String action, String error) {
        model.addAttribute("form", form);
        model.addAttribute("fields", form.fields());
        model.addAttribute("choices", options.choicesFor(form.fields()));
        model.addAttribute("action", action);
        model.addAttribute("isNew", "/alerts".equals(action));
        model.addAttribute("error", error);
        model.addAttribute("roleOptions", JobFilter.SHOWN_ROLES);
        model.addAttribute("levelOptions", JobFilter.STATED_LEVELS);
        model.addAttribute("workplaceOptions", SearchCriteria.WORKPLACE_CHOICES);
        model.addAttribute("frequencyOptions", AlertFrequency.values());
        return "alert-form";
    }

    private static Set<RoleFamily> shownRoles(Set<RoleFamily> roles) {
        Set<RoleFamily> shown = EnumSet.copyOf(roles.isEmpty() ? JobFilter.SHOWN_ROLES : roles);
        shown.retainAll(JobFilter.SHOWN_ROLES);
        return shown;
    }

    private static Set<Seniority> statedLevels(Set<Seniority> levels) {
        Set<Seniority> stated = levels.isEmpty() ? EnumSet.noneOf(Seniority.class) : EnumSet.copyOf(levels);
        stated.retainAll(JobFilter.STATED_LEVELS);
        return stated;
    }
}
