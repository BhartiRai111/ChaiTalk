package com.chaitalk.notify;

import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;

public final class NotifyRepos {
    private NotifyRepos() {}

    public interface NotificationRepository extends MongoRepository<Notification, String> {
        List<Notification> findByUserIdOrderByCreatedAtDesc(String userId, Pageable page);

        long countByUserIdAndReadFalse(String userId);

        List<Notification> findByUserIdAndReadFalse(String userId);
    }

    public interface SettingsRepository extends MongoRepository<UserSettings, String> {}
}
