package com.jobtracker.tracker;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "applications")
class Application {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false)
    private Long userId;

    @Column(updatable = false)
    private Long jobPostingId;

    @Column(nullable = false)
    private String url;

    @Column(nullable = false)
    private String company;

    @Column(nullable = false)
    private String title;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ApplicationStatus status;

    private Instant appliedAt;

    private String notes;

    @Column(nullable = false, insertable = false, updatable = false)
    private Instant createdAt;

    protected Application() {
    }

    Long getId() {
        return id;
    }

    ApplicationStatus getStatus() {
        return status;
    }

    void setStatus(ApplicationStatus status) {
        this.status = status;
    }

    Instant getAppliedAt() {
        return appliedAt;
    }

    void setAppliedAt(Instant appliedAt) {
        this.appliedAt = appliedAt;
    }

    void setNotes(String notes) {
        this.notes = notes;
    }

    ApplicationView toView() {
        return new ApplicationView(id, jobPostingId, url, company, title, status, appliedAt, notes, createdAt);
    }
}
