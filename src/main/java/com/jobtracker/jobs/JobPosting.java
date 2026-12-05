package com.jobtracker.jobs;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "job_postings")
public class JobPosting {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "company_id", nullable = false)
    private Company company;

    @Column(nullable = false)
    private String externalId;

    @Column(nullable = false)
    private String title;

    private String location;

    @Column(nullable = false)
    private boolean remote;

    @Column(nullable = false)
    private String url;

    @Column(nullable = false, updatable = false)
    private Instant firstSeenAt;

    @Column(nullable = false)
    private boolean active;

    protected JobPosting() {
    }

    public JobPosting(Company company, String externalId, String title, String location,
                      boolean remote, String url, Instant seenAt) {
        this.company = company;
        this.externalId = externalId;
        this.title = title;
        this.location = location;
        this.remote = remote;
        this.url = url;
        this.firstSeenAt = seenAt;
        this.active = true;
    }

    public Long getId() {
        return id;
    }

    public Company getCompany() {
        return company;
    }

    public String getExternalId() {
        return externalId;
    }

    public String getTitle() {
        return title;
    }

    public String getLocation() {
        return location;
    }

    public boolean isRemote() {
        return remote;
    }

    public String getUrl() {
        return url;
    }

    public Instant getFirstSeenAt() {
        return firstSeenAt;
    }

    public boolean isActive() {
        return active;
    }
}
