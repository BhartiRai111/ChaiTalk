package com.chaitalk.auth;

import java.util.Optional;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface OtpRepository extends MongoRepository<Otp, String> {
    Optional<Otp> findByEmailAndPurpose(String email, Otp.Purpose purpose);

    void deleteByEmailAndPurpose(String email, Otp.Purpose purpose);
}
