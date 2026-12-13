package com.chaitalk.block;

import java.util.List;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface BlockRepository extends MongoRepository<Block, String> {
    boolean existsByBlockerIdAndBlockedId(String blockerId, String blockedId);

    List<Block> findByBlockerId(String blockerId);

    void deleteByBlockerIdAndBlockedId(String blockerId, String blockedId);
}
