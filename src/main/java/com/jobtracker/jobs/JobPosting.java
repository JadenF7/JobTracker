package com.jobtracker.jobs;

import com.jobtracker.labels.RoleFamily;
import com.jobtracker.labels.Seniority;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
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

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private RoleFamily roleFamily;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Seniority seniority;

    @Column(nullable = false)
    private int classifierVersion;

    private Instant postedAt;

    protected JobPosting() {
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

    public RoleFamily getRoleFamily() {
        return roleFamily;
    }

    public Seniority getSeniority() {
        return seniority;
    }

    public int getClassifierVersion() {
        return classifierVersion;
    }

    public Instant getPostedAt() {
        return postedAt;
    }
}
