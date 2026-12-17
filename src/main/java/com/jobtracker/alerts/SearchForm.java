package com.jobtracker.alerts;

import com.jobtracker.labels.RoleFamily;
import com.jobtracker.search.SearchFields;

import java.util.EnumSet;
import java.util.Set;

record SearchForm(SearchFields fields, AlertFrequency frequency) {

    SearchForm {
        fields = fields == null ? SearchFields.none() : fields;
        frequency = frequency == null ? AlertFrequency.INSTANT : frequency;
    }

    static SearchForm blank() {
        return new SearchForm(SearchFields.none().withRoles(EnumSet.of(RoleFamily.SOFTWARE), Set.of()),
                AlertFrequency.INSTANT);
    }

    static SearchForm of(SavedSearch search) {
        return new SearchForm(SearchFields.of(search.criteria()), search.frequency());
    }

    SavedSearch toSavedSearch() {
        return SavedSearch.from(fields, frequency);
    }
}
