package com.jobtracker.common;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.boot.context.event.ApplicationEnvironmentPreparedEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.util.StringUtils;

public class StartupConfigurationCheck implements ApplicationListener<ApplicationEnvironmentPreparedEvent> {

    private static final Set<String> LOCAL_HOSTS = Set.of("localhost", "127.0.0.1", "[::1]", "0.0.0.0");
    private static final List<String> GOOGLE = List.of("GOOGLE_CLIENT_ID", "GOOGLE_CLIENT_SECRET");
    private static final Pattern SENDER = Pattern.compile("^(?:[^<>@]*<([^<>\\s]+)>|([^<>\\s]+))$");
    private static final Pattern ADDRESS = Pattern.compile("^[^@\\s]+@[^@\\s.]+(?:\\.[^@\\s.]+)+$");
    private static final List<Required> DATABASE = List.of(
            new Required("spring.datasource.url", "SPRING_DATASOURCE_URL"),
            new Required("spring.datasource.username", "SPRING_DATASOURCE_USERNAME"),
            new Required("spring.datasource.password", "SPRING_DATASOURCE_PASSWORD"));

    @Override
    public void onApplicationEvent(ApplicationEnvironmentPreparedEvent event) {
        check(event.getEnvironment());
    }

    static void check(Environment environment) {
        List<String> problems = problems(environment);
        if (!problems.isEmpty()) {
            throw new IllegalStateException("JobTracker is not configured to start:\n- " + String.join("\n- ", problems));
        }
    }

    static List<String> problems(Environment environment) {
        List<String> problems = new ArrayList<>();
        boolean production = environment.acceptsProfiles(Profiles.of("prod"));

        List<String> missingGoogle = GOOGLE.stream()
                .filter(name -> !StringUtils.hasText(environment.getProperty(name)))
                .toList();
        if (!missingGoogle.isEmpty()) {
            problems.add("Google sign-in is not configured. Set " + String.join(" and ", missingGoogle) + ".");
        }

        checkBaseUrl(environment.getProperty("jobtracker.base-url", "").strip(), production, problems);
        checkSender(environment.getProperty("jobtracker.email.from", "").strip(), production, problems);

        String delivery = environment.getProperty("jobtracker.email.delivery", "RESEND").strip().toUpperCase(Locale.ROOT);
        if (!delivery.equals("LOG") && !delivery.equals("RESEND")) {
            problems.add("jobtracker.email.delivery must be LOG or RESEND.");
        } else if (delivery.equals("RESEND")
                && !StringUtils.hasText(environment.getProperty("jobtracker.email.resend-api-key"))) {
            problems.add("Set RESEND_API_KEY so alert emails can be sent, or use the local profile to log them instead.");
        } else if (delivery.equals("LOG") && production) {
            problems.add("Email delivery is LOG. Production must send emails, not log them.");
        }

        if (production) {
            for (Required setting : DATABASE) {
                if (!StringUtils.hasText(environment.getProperty(setting.property()))) {
                    problems.add("Set " + setting.variable() + " for the production database.");
                }
            }
        }
        return problems;
    }

    private static void checkBaseUrl(String baseUrl, boolean production, List<String> problems) {
        if (baseUrl.isEmpty()) {
            problems.add("Set JOBTRACKER_BASE_URL to the address users open, such as https://jobtracker.example.com. "
                    + "Run with the local profile to use http://localhost:8080.");
            return;
        }
        Optional<URI> parsed = parse(baseUrl);
        if (parsed.isEmpty() || parsed.get().getHost() == null
                || !Set.of("http", "https").contains(parsed.get().getScheme())) {
            problems.add("JOBTRACKER_BASE_URL is not a valid http or https address.");
            return;
        }
        URI uri = parsed.get();
        if (uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                || !(uri.getRawPath() == null || uri.getRawPath().isEmpty() || uri.getRawPath().equals("/"))) {
            problems.add("JOBTRACKER_BASE_URL must be only a scheme and host, such as https://jobtracker.example.com, "
                    + "with no user name, path, query or fragment.");
        }
        if (!production) {
            return;
        }
        if (!"https".equals(uri.getScheme())) {
            problems.add("JOBTRACKER_BASE_URL must use https in production.");
        }
        if (LOCAL_HOSTS.contains(uri.getHost().toLowerCase(Locale.ROOT))) {
            problems.add("JOBTRACKER_BASE_URL points at this machine, so links in emails would not work for users.");
        }
    }

    private static void checkSender(String from, boolean production, List<String> problems) {
        if (from.isEmpty()) {
            problems.add("Set JOBTRACKER_EMAIL_FROM to the sender of alert emails, such as "
                    + "\"JobTracker <alerts@example.com>\".");
            return;
        }
        Matcher sender = SENDER.matcher(from);
        String address = sender.matches() ? (sender.group(1) != null ? sender.group(1) : sender.group(2)) : "";
        if (!ADDRESS.matcher(address).matches()) {
            problems.add("JOBTRACKER_EMAIL_FROM must be an email address, alone or as \"Name <address>\".");
            return;
        }
        if (production && address.toLowerCase(Locale.ROOT).endsWith("@resend.dev")) {
            problems.add("JOBTRACKER_EMAIL_FROM uses Resend's test address. Use an address on a domain verified in Resend.");
        }
    }

    private static Optional<URI> parse(String url) {
        try {
            return Optional.of(URI.create(url));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private record Required(String property, String variable) {
    }
}
