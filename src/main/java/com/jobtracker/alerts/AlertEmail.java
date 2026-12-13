package com.jobtracker.alerts;

import com.jobtracker.email.EmailMessage;
import com.jobtracker.labels.Seniority;
import org.springframework.stereotype.Component;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.nio.charset.StandardCharsets;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Component
class AlertEmail {

    private static final DateTimeFormatter POSTED = DateTimeFormatter.ofPattern("MMM d", Locale.US).withZone(ZoneOffset.UTC);

    private final SpringTemplateEngine templates = new SpringTemplateEngine();

    AlertEmail() {
        templates.addTemplateResolver(resolver(TemplateMode.HTML, ".html", 1));
        templates.addTemplateResolver(resolver(TemplateMode.TEXT, ".txt", 2));
    }

    EmailMessage render(DueAlerts due) {
        List<Item> items = due.alerts().stream().map(AlertEmail::item).toList();
        String subject = subject(items);

        Context context = new Context(Locale.US, Map.of(
                "name", due.name() == null ? "" : due.name(),
                "headline", headline(items.size()),
                "jobs", items));
        String html = templates.process("alert.html", context);
        String text = templates.process("alert.txt", context);

        return new EmailMessage(due.email(), subject, html, text, idempotencyKey(due));
    }

    static String idempotencyKey(DueAlerts due) {
        String ids = due.notificationIds().stream().sorted().map(String::valueOf).collect(Collectors.joining(","));
        return "alerts/" + due.userId() + "/" + UUID.nameUUIDFromBytes(ids.getBytes(StandardCharsets.UTF_8));
    }

    private static String subject(List<Item> items) {
        Item first = items.getFirst();
        if (items.size() == 1) {
            return "New job: " + first.title() + " at " + first.company();
        }
        return items.size() + " new jobs, including " + first.title() + " at " + first.company();
    }

    private static String headline(int count) {
        return count == 1 ? "A new job matches your saved search." : count + " new jobs match your saved searches.";
    }

    private static Item item(DueAlert alert) {
        List<String> details = new ArrayList<>();
        if (alert.level() != Seniority.NOT_STATED) {
            details.add(alert.level().label());
        }
        boolean hasLocation = alert.location() != null && !alert.location().isBlank();
        if (hasLocation) {
            details.add(alert.location());
        }
        if (alert.remote() && !(hasLocation && alert.location().toLowerCase(Locale.ROOT).contains("remote"))) {
            details.add("Remote");
        }
        details.add("Posted " + POSTED.format(alert.postedAt()));
        return new Item(alert.title(), alert.company(), String.join(" · ", details), alert.url());
    }

    private static ClassLoaderTemplateResolver resolver(TemplateMode mode, String suffix, int order) {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/email/");
        resolver.setTemplateMode(mode);
        resolver.setResolvablePatterns(Set.of("*" + suffix));
        resolver.setCharacterEncoding(StandardCharsets.UTF_8.name());
        resolver.setCheckExistence(true);
        resolver.setOrder(order);
        return resolver;
    }

    record Item(String title, String company, String details, String url) {
    }
}
