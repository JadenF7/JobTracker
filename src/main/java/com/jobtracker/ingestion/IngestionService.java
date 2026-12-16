package com.jobtracker.ingestion;

import com.jobtracker.jobs.Company;
import com.jobtracker.jobs.CompanyRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

@Service
public class IngestionService {

    private static final Logger log = LoggerFactory.getLogger(IngestionService.class);

    private final List<JobSource> sources;
    private final CompanyRepository companies;
    private final JobPostingWriter writer;
    private final IngestionProperties properties;
    private final ApplicationEventPublisher events;

    IngestionService(List<JobSource> sources, CompanyRepository companies,
                     JobPostingWriter writer, IngestionProperties properties, ApplicationEventPublisher events) {
        this.sources = sources;
        this.companies = companies;
        this.writer = writer;
        this.properties = properties;
        this.events = events;
    }

    public void syncAll() {
        long start = System.nanoTime();
        int succeeded = 0;
        int failed = 0;
        boolean first = true;

        for (JobSource source : sources) {
            for (Company company : companies.findBySourceAndActiveTrueOrderByNameAsc(source.source())) {
                if (!first && !pause()) {
                    log.info("Sync interrupted; stopping early");
                    return;
                }
                first = false;

                if (syncCompany(company, source)) {
                    succeeded++;
                } else {
                    failed++;
                }
            }
        }
        log.info("Sync run finished: {} companies synced, {} failed in {}s",
                succeeded, failed, Duration.ofNanos(System.nanoTime() - start).toSeconds());
        events.publishEvent(new SyncFinished(succeeded, failed));
    }

    boolean syncCompany(Company company, JobSource source) {
        Instant seenAt = Instant.now();
        long start = System.nanoTime();
        String board = company.getBoardSlug();

        try {
            FetchedBoard fetched = source.fetchBoard(company);
            List<FetchedJob> jobs = fetched.jobs();

            if (fetched.providerSentNothing() && company.getLastJobCount() != null && company.getLastJobCount() > 0) {
                // An empty board after a non-empty run is usually a glitch. wait for a second empty run.
                companies.updateLastJobCount(company.getId(), 0);
                log.warn("{} listed 0 jobs (last run: {}); closing nothing until a second empty run",
                        board, company.getLastJobCount());
                return true;
            }

            JobPostingWriter.WriteResult result = writer.write(company.getId(), jobs, seenAt);
            log.info("Synced {}: {} jobs, {} written, {} closed in {}ms",
                    board, jobs.size(), result.written(), result.closed(), elapsedMillis(start));
            return true;

        } catch (HttpClientErrorException.NotFound e) {
            handleBoardNotFound(company, seenAt);
            return false;
        } catch (RestClientResponseException e) {
            log.warn("Fetch failed for {}: HTTP {}", board, e.getStatusCode().value());
            return false;
        } catch (RestClientException e) {
            log.warn("Fetch failed for {}: {}", board, e.getMessage());
            return false;
        } catch (RuntimeException e) {
            log.error("Sync failed for {}", board, e);
            return false;
        }
    }

    private void handleBoardNotFound(Company company, Instant now) {
        Instant lastGood = company.getLastSuccessAt() != null
                ? company.getLastSuccessAt()
                : company.getCreatedAt();

        if (lastGood.isBefore(now.minus(properties.deactivateAfterNotFound()))) {
            int closed = writer.deactivateCompany(company.getId());
            log.warn("Deactivated {}: board not found and no successful sync since {}; closed {} postings",
                    company.getBoardSlug(), lastGood, closed);
        } else {
            log.warn("Board not found for {}; it will be deactivated if this lasts {}h",
                    company.getBoardSlug(), properties.deactivateAfterNotFound().toHours());
        }
    }

    private boolean pause() {
        try {
            Thread.sleep(properties.pauseBetweenCompanies());
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static long elapsedMillis(long startNanos) {
        return Duration.ofNanos(System.nanoTime() - startNanos).toMillis();
    }
}
