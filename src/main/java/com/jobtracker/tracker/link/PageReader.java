package com.jobtracker.tracker.link;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.parser.Parser;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Optional;

final class PageReader {

    static final int MAX_FIELD_LENGTH = 300;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    record PageDetails(String company, String title, boolean fromJobPosting) {
    }

    private PageReader() {
    }

    static PageDetails read(FetchedPage page) {
        Document document = parse(page);
        for (Element script : document.select("script[type=application/ld+json]")) {
            Optional<JsonNode> posting = jobPosting(script.data());
            if (posting.isPresent()) {
                String title = clean(text(posting.get().get("title")));
                if (title != null) {
                    return new PageDetails(clean(organization(posting.get().get("hiringOrganization"))), title, true);
                }
            }
        }
        String title = clean(meta(document, "og:title"));
        if (title == null) {
            title = clean(document.title());
        }
        return new PageDetails(clean(meta(document, "og:site_name")), title, false);
    }

    private static Document parse(FetchedPage page) {
        try {
            return Jsoup.parse(new ByteArrayInputStream(page.body()), null, page.url().toString());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Optional<JsonNode> jobPosting(String json) {
        try {
            return find(JSON.readTree(json));
        } catch (JacksonException e) {
            return Optional.empty();
        }
    }

    private static Optional<JsonNode> find(JsonNode node) {
        if (node == null) {
            return Optional.empty();
        }
        if (node.isArray()) {
            for (JsonNode item : node) {
                Optional<JsonNode> found = find(item);
                if (found.isPresent()) {
                    return found;
                }
            }
            return Optional.empty();
        }
        if (!node.isObject()) {
            return Optional.empty();
        }
        if (isJobPosting(node.get("@type"))) {
            return Optional.of(node);
        }
        return find(node.get("@graph"));
    }

    private static boolean isJobPosting(JsonNode type) {
        if (type == null) {
            return false;
        }
        if (type.isArray()) {
            for (JsonNode item : type) {
                if ("JobPosting".equals(item.asString())) {
                    return true;
                }
            }
            return false;
        }
        return "JobPosting".equals(type.asString());
    }

    private static String organization(JsonNode node) {
        if (node == null) {
            return null;
        }
        if (node.isArray()) {
            return node.isEmpty() ? null : organization(node.get(0));
        }
        return node.isObject() ? text(node.get("name")) : text(node);
    }

    private static String text(JsonNode node) {
        return node != null && node.isString() ? Parser.unescapeEntities(node.asString(), false) : null;
    }

    private static String meta(Document document, String property) {
        Element element = document.selectFirst("meta[property=" + property + "]");
        return element == null ? null : element.attr("content");
    }

    static String clean(String value) {
        if (value == null) {
            return null;
        }
        String cleaned = value.replaceAll("\\s+", " ").strip();
        if (cleaned.isEmpty()) {
            return null;
        }
        return cleaned.length() > MAX_FIELD_LENGTH ? cleaned.substring(0, MAX_FIELD_LENGTH).strip() : cleaned;
    }
}
