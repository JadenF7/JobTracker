package com.jobtracker.tracker.link;

import com.jobtracker.jobs.Source;

import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

record JobBoardLink(Source source, String board, String jobId) {

    private static final Pattern DIGITS = Pattern.compile("\\d+");
    private static final Pattern UUID = Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

    static Optional<JobBoardLink> parse(URI url) {
        String host = url.getHost() == null ? "" : url.getHost().toLowerCase(Locale.ROOT);
        List<String> path = segments(url);
        return switch (host) {
            case "boards.greenhouse.io", "job-boards.greenhouse.io" -> greenhouse(url, path);
            case "jobs.lever.co" -> boardAndId(Source.LEVER, path);
            case "jobs.ashbyhq.com" -> boardAndId(Source.ASHBY, path);
            default -> Optional.empty();
        };
    }

    static Optional<String> greenhouseJobIdInQuery(URI url) {
        return queryParameter(url, "gh_jid").filter(id -> DIGITS.matcher(id).matches());
    }

    private static Optional<JobBoardLink> greenhouse(URI url, List<String> path) {
        if (path.size() >= 3 && path.get(1).equals("jobs") && DIGITS.matcher(path.get(2)).matches()) {
            return Optional.of(new JobBoardLink(Source.GREENHOUSE, path.get(0), path.get(2)));
        }
        if (path.equals(List.of("embed", "job_app"))) {
            Optional<String> board = queryParameter(url, "for");
            Optional<String> id = queryParameter(url, "token").filter(token -> DIGITS.matcher(token).matches());
            if (board.isPresent() && id.isPresent()) {
                return Optional.of(new JobBoardLink(Source.GREENHOUSE, board.get(), id.get()));
            }
        }
        return Optional.empty();
    }

    private static Optional<JobBoardLink> boardAndId(Source source, List<String> path) {
        if (path.size() >= 2 && UUID.matcher(path.get(1)).matches()) {
            return Optional.of(new JobBoardLink(source, path.get(0), path.get(1).toLowerCase(Locale.ROOT)));
        }
        return Optional.empty();
    }

    private static List<String> segments(URI url) {
        String path = url.getPath() == null ? "" : url.getPath();
        return Arrays.stream(path.split("/")).filter(segment -> !segment.isBlank()).toList();
    }

    private static Optional<String> queryParameter(URI url, String name) {
        String query = url.getQuery();
        if (query == null) {
            return Optional.empty();
        }
        return Arrays.stream(query.split("&"))
                .map(pair -> pair.split("=", 2))
                .filter(pair -> pair.length == 2 && pair[0].equals(name) && !pair[1].isBlank())
                .map(pair -> pair[1])
                .findFirst();
    }
}
