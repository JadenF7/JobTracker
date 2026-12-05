package com.jobtracker.ingestion;

import com.jobtracker.jobs.CompanyRepository;
import com.jobtracker.jobs.JobPostingRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

// A separate bean so @Transactional applies
// calls within one class skip Spring's proxy
@Component
class JobPostingWriter {

    private final JobPostingRepository postings;
    private final CompanyRepository companies;

    JobPostingWriter(JobPostingRepository postings, CompanyRepository companies) {
        this.postings = postings;
        this.companies = companies;
    }

    @Transactional
    public WriteResult write(Long companyId, List<FetchedJob> jobs, Instant seenAt) {
        int written = 0;
        for (FetchedJob job : jobs) {
            written += postings.upsert(companyId, job.externalId(), job.title(), job.location(),
                    job.remote(), job.url(), seenAt);
        }

        int closed = jobs.isEmpty()
                ? postings.closeAll(companyId)
                : postings.closeMissing(companyId, jobs.stream().map(FetchedJob::externalId).toList());

        companies.markSynced(companyId, seenAt, jobs.size());
        return new WriteResult(written, closed);
    }

    @Transactional
    public int deactivateCompany(Long companyId) {
        companies.deactivate(companyId);
        return postings.closeAll(companyId);
    }

    record WriteResult(int written, int closed) {
    }
}
