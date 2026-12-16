package com.jobtracker.tracker;

import com.jobtracker.jobs.JobListItem;
import com.jobtracker.jobs.JobSearch;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
public class ApplicationService {

    static final int MAX_NOTES_LENGTH = 10_000;
    public static final int MAX_TEXT_LENGTH = 300;
    public static final int MAX_URL_LENGTH = 2048;

    private final ApplicationRepository applications;
    private final ApplicationEventRepository events;
    private final JobSearch jobs;

    ApplicationService(ApplicationRepository applications, ApplicationEventRepository events, JobSearch jobs) {
        this.applications = applications;
        this.events = events;
        this.jobs = jobs;
    }

    @Transactional
    public long track(long userId, long jobPostingId) {
        JobListItem job = jobs.find(jobPostingId)
                .orElseThrow(() -> new PostingNotFoundException("No posting " + jobPostingId));
        Optional<Long> created = applications.insertFromPosting(userId, job.id(), job.url(), job.companyName(), job.title());
        if (created.isPresent()) {
            events.save(new ApplicationEvent(created.get(), null, ApplicationStatus.SAVED));
            return created.get();
        }
        return applications.findIdByUserIdAndJobPostingId(userId, jobPostingId).orElseThrow();
    }

    @Transactional(readOnly = true)
    public TrackPreview previewTracking(long userId, long jobPostingId) {
        JobListItem job = jobs.find(jobPostingId)
                .orElseThrow(() -> new PostingNotFoundException("No posting " + jobPostingId));
        return new TrackPreview(job, jobs.isOpen(jobPostingId),
                applications.findIdByUserIdAndJobPostingId(userId, jobPostingId).orElse(null));
    }

    @Transactional
    public long createFromLink(long userId, String url, String company, String title) {
        String link = required(url, "link", MAX_URL_LENGTH);
        String lower = link.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("https://") && !lower.startsWith("http://")) {
            throw new InvalidApplicationChangeException("The link must start with http:// or https://");
        }
        String companyName = required(company, "company", MAX_TEXT_LENGTH);
        String jobTitle = required(title, "job title", MAX_TEXT_LENGTH);
        Optional<Long> created = applications.insertFromLink(userId, link, companyName, jobTitle);
        if (created.isPresent()) {
            events.save(new ApplicationEvent(created.get(), null, ApplicationStatus.SAVED));
            return created.get();
        }
        return applications.findUnlinkedIdByUserIdAndUrl(userId, link).orElseThrow();
    }

    @Transactional(readOnly = true)
    public ApplicationView get(long userId, long applicationId) {
        return applications.findByIdAndUserId(applicationId, userId)
                .map(Application::toView)
                .orElseThrow(() -> notFound(applicationId));
    }

    @Transactional
    public void changeStatus(long userId, long applicationId, ApplicationStatus next) {
        Application application = applications.findByIdAndUserIdForUpdate(applicationId, userId)
                .orElseThrow(() -> notFound(applicationId));
        ApplicationStatus previous = application.getStatus();
        if (previous == next) {
            throw new InvalidApplicationChangeException("The application is already " + next.label());
        }
        application.setStatus(next);
        if (next == ApplicationStatus.APPLIED && application.getAppliedAt() == null) {
            application.setAppliedAt(Instant.now());
        }
        events.save(new ApplicationEvent(applicationId, previous, next));
    }

    @Transactional
    public void updateNotes(long userId, long applicationId, String notes) {
        if (notes != null && notes.length() > MAX_NOTES_LENGTH) {
            throw new InvalidApplicationChangeException("Notes can be at most " + MAX_NOTES_LENGTH + " characters");
        }
        Application application = applications.findByIdAndUserIdForUpdate(applicationId, userId)
                .orElseThrow(() -> notFound(applicationId));
        application.setNotes(StringUtils.hasText(notes) ? notes.strip() : null);
    }

    @Transactional(readOnly = true)
    public List<ApplicationSummary> list(long userId) {
        return applications.findSummariesByUserId(userId);
    }

    @Transactional(readOnly = true)
    public ApplicationDetails details(long userId, long applicationId) {
        ApplicationView application = get(userId, applicationId);
        return new ApplicationDetails(application, events.findHistory(applicationId));
    }

    @Transactional(readOnly = true)
    public Map<Long, Long> trackedPostings(long userId) {
        return applications.findTrackedPostingsByUserId(userId).stream()
                .collect(Collectors.toMap(ApplicationRepository.TrackedPosting::getJobPostingId,
                        ApplicationRepository.TrackedPosting::getApplicationId));
    }

    private static String required(String value, String field, int maxLength) {
        if (!StringUtils.hasText(value)) {
            throw new InvalidApplicationChangeException("Enter the " + field);
        }
        String stripped = value.strip();
        if (stripped.length() > maxLength) {
            throw new InvalidApplicationChangeException("The " + field + " can be at most " + maxLength + " characters");
        }
        return stripped;
    }

    private static ApplicationNotFoundException notFound(long applicationId) {
        return new ApplicationNotFoundException("No application " + applicationId);
    }
}
