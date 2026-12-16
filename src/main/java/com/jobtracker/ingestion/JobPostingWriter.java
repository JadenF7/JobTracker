package com.jobtracker.ingestion;

import com.jobtracker.jobs.CompanyRepository;
import com.jobtracker.jobs.JobPostingRepository;
import com.jobtracker.labels.Labels;
import com.jobtracker.labels.TitleClassifier;
import com.jobtracker.locations.JobLocationStore;
import com.jobtracker.locations.LocationResolution;
import com.jobtracker.locations.LocationResolver;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// A separate bean so @Transactional applies
// calls within one class skip Spring's proxy
@Component
class JobPostingWriter {

    private final JobPostingRepository postings;
    private final CompanyRepository companies;
    private final TitleClassifier classifier;
    private final JobLocationStore locations;

    JobPostingWriter(JobPostingRepository postings, CompanyRepository companies, TitleClassifier classifier,
                     JobLocationStore locations) {
        this.postings = postings;
        this.companies = companies;
        this.classifier = classifier;
        this.locations = locations;
    }

    @Transactional
    public WriteResult write(Long companyId, List<FetchedJob> jobs, Instant seenAt) {
        int written = 0;
        for (FetchedJob job : jobs) {
            Labels labels = classifier.classify(job.title());
            written += postings.upsert(companyId, job.externalId(), job.title(), job.location(), job.remote(),
                    job.url(), job.postedAt(), labels.roleFamily().name(), labels.seniority().name(),
                    TitleClassifier.CLASSIFIER_VERSION, seenAt);
        }
        writeLocations(companyId, jobs);

        int closed = jobs.isEmpty()
                ? postings.closeAll(companyId)
                : postings.closeMissing(companyId, jobs.stream().map(FetchedJob::externalId).toList());

        companies.markSynced(companyId, seenAt, jobs.size());
        return new WriteResult(written, closed);
    }

    private void writeLocations(Long companyId, List<FetchedJob> jobs) {
        Map<String, JobLocationStore.StoredPosting> stored = locations.storedForCompany(companyId);
        Map<String, FetchedJob> latest = new LinkedHashMap<>();
        jobs.forEach(job -> latest.put(job.externalId(), job));
        List<JobLocationStore.Change> changes = new ArrayList<>();
        for (FetchedJob job : latest.values()) {
            JobLocationStore.StoredPosting posting = stored.get(job.externalId());
            if (posting == null) {
                continue;
            }
            LocationResolution resolution = LocationResolver.resolve(job.location(), job.provider());
            boolean officesMissing = job.provider().officesUnavailable() && resolution.locations().isEmpty()
                    && posting.fingerprint() != null;
            if (!officesMissing && !resolution.fingerprint().equals(posting.fingerprint())) {
                changes.add(new JobLocationStore.Change(posting.id(), resolution));
            }
        }
        locations.replace(changes);
    }

    @Transactional
    public int deactivateCompany(Long companyId) {
        companies.deactivate(companyId);
        return postings.closeAll(companyId);
    }

    record WriteResult(int written, int closed) {
    }
}
