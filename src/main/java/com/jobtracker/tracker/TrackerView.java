package com.jobtracker.tracker;

import org.springframework.web.util.UriUtils;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * The search and status a user is looking at on My applications. Details pages carry these two values instead of a
 * return URL, so every way back leads to /applications.
 */
public record TrackerView(String search, ApplicationStatus status) {

    static final int MAX_SEARCH_LENGTH = 200;

    public TrackerView {
        String stripped = search == null ? "" : search.strip();
        search = stripped.length() > MAX_SEARCH_LENGTH ? stripped.substring(0, MAX_SEARCH_LENGTH) : stripped;
    }

    public boolean filtered() {
        return !search.isEmpty() || status != null;
    }

    public String listUrl() {
        return withStatus(status);
    }

    public String withStatus(ApplicationStatus shown) {
        return "/applications" + query("status", shown);
    }

    public String detailsUrl(long id) {
        return "/applications/" + id + query("listStatus", status);
    }

    private String query(String statusParam, ApplicationStatus shown) {
        List<String> pairs = new ArrayList<>();
        if (!search.isEmpty()) {
            pairs.add("search=" + UriUtils.encode(search, StandardCharsets.UTF_8));
        }
        if (shown != null) {
            pairs.add(statusParam + "=" + shown.name());
        }
        return pairs.isEmpty() ? "" : "?" + String.join("&", pairs);
    }
}
