package com.jobtracker.alerts;

import com.jobtracker.labels.RoleFamily;
import com.jobtracker.labels.Seniority;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;

@Entity
@Table(name = "alert_subscriptions")
class AlertSubscription {

    private static final SecureRandom RANDOM = new SecureRandom();

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false)
    private Long userId;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(nullable = false, columnDefinition = "text[]")
    private String[] roleFamilies;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(nullable = false, columnDefinition = "text[]")
    private String[] seniorities;

    @Column(nullable = false)
    private boolean includeUnstatedLevel;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(nullable = false, columnDefinition = "text[]")
    private String[] keywords;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(nullable = false, columnDefinition = "text[]")
    private String[] locations;

    @Column(nullable = false)
    private boolean remoteOnly;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AlertFrequency frequency;

    @Column(nullable = false, updatable = false)
    private String unsubscribeToken;

    @Column(nullable = false, insertable = false, updatable = false)
    private Instant createdAt;

    protected AlertSubscription() {
    }

    AlertSubscription(long userId, SavedSearch search) {
        this.userId = userId;
        this.unsubscribeToken = newToken();
        apply(search);
    }

    void switchToDaily() {
        frequency = AlertFrequency.DAILY;
    }

    void apply(SavedSearch search) {
        roleFamilies = names(search.roles());
        seniorities = names(search.levels());
        includeUnstatedLevel = search.includeUnstatedLevel();
        keywords = search.keywords().toArray(String[]::new);
        locations = search.locations().toArray(String[]::new);
        remoteOnly = search.remoteOnly();
        frequency = search.frequency();
    }

    SavedSearch toSavedSearch() {
        return new SavedSearch(
                Arrays.stream(roleFamilies).map(RoleFamily::valueOf).collect(Collectors.toSet()),
                Arrays.stream(seniorities).map(Seniority::valueOf).collect(Collectors.toSet()),
                includeUnstatedLevel,
                List.of(keywords),
                List.of(locations),
                remoteOnly,
                frequency);
    }

    Long getId() {
        return id;
    }

    String getUnsubscribeToken() {
        return unsubscribeToken;
    }

    private static String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String[] names(Collection<? extends Enum<?>> values) {
        return values.stream().map(Enum::name).toArray(String[]::new);
    }
}
