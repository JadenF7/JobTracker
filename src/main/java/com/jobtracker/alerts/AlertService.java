package com.jobtracker.alerts;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Service
public class AlertService {

    private final AlertSubscriptionRepository subscriptions;

    AlertService(AlertSubscriptionRepository subscriptions) {
        this.subscriptions = subscriptions;
    }

    @Transactional(readOnly = true)
    public List<SavedSearchView> list(long userId) {
        return subscriptions.findByUserIdOrderByCreatedAtAscIdAsc(userId).stream()
                .map(s -> new SavedSearchView(s.getId(), s.toSavedSearch()))
                .toList();
    }

    @Transactional(readOnly = true)
    public SavedSearch get(long userId, long id) {
        return owned(userId, id).toSavedSearch();
    }

    @Transactional
    public long create(long userId, SavedSearch search) {
        return subscriptions.save(new AlertSubscription(userId, search)).getId();
    }

    @Transactional
    public void update(long userId, long id, SavedSearch search) {
        owned(userId, id).apply(search);
    }

    @Transactional
    public void switchToDaily(long userId, long id) {
        owned(userId, id).switchToDaily();
    }

    @Transactional
    public void delete(long userId, long id) {
        if (subscriptions.deleteByIdAndUserId(id, userId) == 0) {
            throw new SavedSearchNotFoundException(id);
        }
    }

    @Transactional(readOnly = true)
    public List<SavedSearch> findByUnsubscribeTokens(Collection<String> tokens) {
        if (tokens.isEmpty()) {
            return List.of();
        }
        return subscriptions.findByUnsubscribeTokenInOrderByCreatedAtAscIdAsc(tokens).stream()
                .map(AlertSubscription::toSavedSearch)
                .toList();
    }

    @Transactional
    public int unsubscribe(Collection<String> tokens) {
        if (tokens.isEmpty()) {
            return 0;
        }
        return subscriptions.deleteByUnsubscribeTokenIn(tokens);
    }

    @Transactional(readOnly = true)
    public Optional<Long> countSearchesForUnsubscribeAll(String token) {
        return subscriptions.findUserIdByUnsubscribeToken(token).map(subscriptions::countByUserId);
    }

    @Transactional
    public Optional<Integer> unsubscribeAll(String token) {
        return subscriptions.findUserIdByUnsubscribeToken(token).map(subscriptions::deleteByUserId);
    }

    private AlertSubscription owned(long userId, long id) {
        return subscriptions.findByIdAndUserId(id, userId).orElseThrow(() -> new SavedSearchNotFoundException(id));
    }
}
