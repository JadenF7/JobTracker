package com.jobtracker.search;

import com.jobtracker.labels.RoleFamily;
import com.jobtracker.labels.Seniority;
import com.jobtracker.locations.WorkplaceType;
import org.springframework.web.bind.annotation.BindParam;

import java.util.List;
import java.util.Set;

/**
 * The search filters as a form sends them. The jobs page and the saved-search form both bind this, so a search saved
 * from the results page carries every filter across.
 */
public record SearchFields(@BindParam("role") Set<RoleFamily> roles,
                           @BindParam("level") Set<Seniority> levels,
                           Boolean excludeUnstated,
                           String keywords,
                           String locations,
                           Boolean remote,
                           @BindParam("country") List<String> countries,
                           @BindParam("state") List<String> states,
                           Boolean excludeNationwide,
                           @BindParam("company") List<Long> companies,
                           @BindParam("workplace") Set<WorkplaceType> workplaces) {

    public SearchFields {
        roles = roles == null ? Set.of() : Set.copyOf(roles);
        excludeUnstated = Boolean.TRUE.equals(excludeUnstated);
        remote = Boolean.TRUE.equals(remote);
        excludeNationwide = Boolean.TRUE.equals(excludeNationwide);
        levels = levels == null ? Set.of() : Set.copyOf(levels);
        keywords = keywords == null ? "" : keywords.strip();
        locations = locations == null ? "" : locations.strip();
        countries = clean(countries);
        states = clean(states);
        companies = companies == null ? List.of() : companies.stream().filter(java.util.Objects::nonNull).toList();
        workplaces = workplaces == null ? Set.of() : Set.copyOf(workplaces);
    }

    public static SearchFields none() {
        return new SearchFields(null, null, false, null, null, false, null, null, false, null, null);
    }

    public static SearchFields of(SearchCriteria criteria) {
        return new SearchFields(criteria.roles(), criteria.levels(), !criteria.includeUnstatedLevel(),
                String.join(", ", criteria.keywords()), String.join(", ", criteria.locationText()),
                criteria.remoteOnly(), List.copyOf(criteria.countries()), List.copyOf(criteria.usStates()),
                !criteria.includeNationwideRemote(), List.copyOf(criteria.companies()),
                criteria.workplaces());
    }

    public SearchFields withRoles(Set<RoleFamily> roles, Set<Seniority> levels) {
        return new SearchFields(roles, levels, excludeUnstated, keywords, locations, remote, countries, states,
                excludeNationwide, companies, workplaces);
    }

    public SearchCriteria toCriteria() {
        return new SearchCriteria(roles, levels, !excludeUnstated, split(keywords), split(locations), remote)
                .withPlaces(countries, states, !excludeNationwide)
                .withCompaniesAndWorkplaces(companies, workplaces);
    }

    public boolean isEmpty() {
        return equals(none());
    }

    public boolean hasCountry(String code) {
        return countries.contains(code);
    }

    public boolean hasState(String code) {
        return states.contains(code);
    }

    public boolean hasCompany(long id) {
        return companies.contains(id);
    }

    public static List<String> split(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        return List.of(text.split(","));
    }

    private static List<String> clean(List<String> codes) {
        return codes == null ? List.of() : codes.stream()
                .filter(code -> code != null && !code.isBlank())
                .map(code -> code.strip().toUpperCase(java.util.Locale.ROOT))
                .distinct()
                .toList();
    }
}
