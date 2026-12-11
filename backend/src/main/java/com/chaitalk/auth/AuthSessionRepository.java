package com.chaitalk.auth;

import java.util.List;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface AuthSessionRepository extends MongoRepository<AuthSession, String> {
    List<AuthSession> findByUserIdAndRevokedFalseOrderByLastUsedAtDesc(String userId);

    List<AuthSession> findByUserId(String userId);
}
