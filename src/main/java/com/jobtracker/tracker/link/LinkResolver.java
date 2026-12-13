package com.jobtracker.tracker.link;

import com.jobtracker.ingestion.FetchedJob;
import com.jobtracker.ingestion.JobSource;
import com.jobtracker.jobs.JobListItem;
import com.jobtracker.jobs.JobSearch;
import com.jobtracker.jobs.Source;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;

import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
public class LinkResolver {

    public static final int MAX_URL_LENGTH = 2048;
    private static final Logger log = LoggerFactory.getLogger(LinkResolver.class);
    private static final Pattern HAS_SCHEME = Pattern.compile("^[a-zA-Z][a-zA-Z0-9+-]*:");

    private final JobSearch jobs;
    private final List<JobSource> sources;
    private final PageFetcher pages;

    LinkResolver(JobSearch jobs, List<JobSource> sources, PageFetcher pages) {
        this.jobs = jobs;
        this.sources = sources;
        this.pages = pages;
    }

    public LinkDraft resolve(String pasted) {
        URI url = parse(pasted);
        String link = url.toString();

        Optional<JobListItem> stored = jobs.findByUrl(link);
        if (stored.isPresent()) {
            return fromStored(stored.get());
        }

        Optional<JobBoardLink> boardLink = JobBoardLink.parse(url);
        if (boardLink.isPresent()) {
            JobBoardLink board = boardLink.get();
            stored = jobs.findOnBoard(board.source(), board.board(), board.jobId());
            if (stored.isPresent()) {
                return fromStored(stored.get());
            }
            Optional<LinkDraft> fromBoard = fromJobBoard(board, link);
            if (fromBoard.isPresent()) {
                return fromBoard.get();
            }
        }

        Optional<String> greenhouseId = JobBoardLink.greenhouseJobIdInQuery(url);
        if (greenhouseId.isPresent()) {
            stored = jobs.findBySourceAndExternalId(Source.GREENHOUSE, greenhouseId.get());
            if (stored.isPresent()) {
                return fromStored(stored.get());
            }
        }

        return fromPage(url, link);
    }

    static URI parse(String pasted) {
        String text = pasted == null ? "" : pasted.strip();
        if (text.isEmpty()) {
            throw new InvalidLinkException("Paste a link to a job posting.");
        }
        if (text.length() > MAX_URL_LENGTH) {
            throw new InvalidLinkException("That link is too long.");
        }
        int fragment = text.indexOf('#');
        if (fragment >= 0) {
            text = text.substring(0, fragment);
        }
        if (!text.contains("://") && !HAS_SCHEME.matcher(text).find()) {
            text = "https://" + text;
        }
        URI url;
        try {
            url = URI.create(text);
        } catch (IllegalArgumentException e) {
            throw new InvalidLinkException("That doesn't look like a web link.");
        }
        String scheme = url.getScheme() == null ? "" : url.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) {
            throw new InvalidLinkException("Only http and https links are supported.");
        }
        if (url.getHost() == null || !url.getHost().contains(".") && !url.getHost().startsWith("[")) {
            throw new InvalidLinkException("That doesn't look like a web link.");
        }
        return url;
    }

    private static LinkDraft fromStored(JobListItem job) {
        return new LinkDraft(job.url(), job.companyName(), job.title(), job.id(), LinkDraft.Origin.STORED);
    }

    private Optional<LinkDraft> fromJobBoard(JobBoardLink board, String link) {
        Optional<JobSource> source = sources.stream().filter(s -> s.source() == board.source()).findFirst();
        if (source.isEmpty()) {
            return Optional.empty();
        }
        Optional<FetchedJob> job;
        try {
            job = source.get().fetchJob(board.board(), board.jobId());
        } catch (RestClientException e) {
            log.warn("Could not fetch {} job {} on board {}: {}", board.source(), board.jobId(), board.board(),
                    e.getMessage());
            return Optional.empty();
        }
        String company = jobs.companyName(board.source(), board.board()).orElseGet(() -> humanize(board.board()));
        return job.map(found -> new LinkDraft(link, company, PageReader.clean(found.title()), null,
                LinkDraft.Origin.JOB_BOARD));
    }

    private LinkDraft fromPage(URI url, String link) {
        try {
            PageReader.PageDetails details = PageReader.read(pages.fetch(url));
            if (details.title() == null) {
                return new LinkDraft(link, details.company(), null, null, LinkDraft.Origin.UNREADABLE);
            }
            LinkDraft.Origin origin = details.fromJobPosting() ? LinkDraft.Origin.PAGE_DETAILS : LinkDraft.Origin.PAGE_TITLE;
            return new LinkDraft(link, details.company(), details.title(), null, origin);
        } catch (BlockedAddressException e) {
            return new LinkDraft(link, null, null, null, LinkDraft.Origin.BLOCKED);
        } catch (PageFetchException e) {
            log.info("Could not read pasted page {}: {}", url.getHost(), e.getMessage());
            return new LinkDraft(link, null, null, null, LinkDraft.Origin.UNREADABLE);
        }
    }

    static String humanize(String boardSlug) {
        return Arrays.stream(boardSlug.split("[-_]+"))
                .filter(word -> !word.isBlank())
                .map(word -> word.substring(0, 1).toUpperCase(Locale.ROOT) + word.substring(1))
                .collect(Collectors.joining(" "));
    }
}
