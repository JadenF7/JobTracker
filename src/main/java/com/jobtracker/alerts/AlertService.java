package com.jobtracker.alerts;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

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

    private AlertSubscription owned(long userId, long id) {
        return subscriptions.findByIdAndUserId(id, userId).orElseThrow(() -> new SavedSearchNotFoundException(id));
    }
}
