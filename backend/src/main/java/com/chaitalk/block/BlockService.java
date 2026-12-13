package com.chaitalk.block;

import com.chaitalk.common.AppException;
import com.chaitalk.common.ErrorCode;
import com.chaitalk.user.UserDto;
import com.chaitalk.user.UserRepository;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

/**
 * Blocking is one-directional to set but two-directional in effect for DMs: neither side can message the other.
 * The blocked person only ever sees a generic "you can't message this user" (they are not told who blocked whom).
 */
@Service
public class BlockService {
    private final BlockRepository blocks;
    private final UserRepository users;

    public BlockService(BlockRepository blocks, UserRepository users) {
        this.blocks = blocks;
        this.users = users;
    }

    public boolean eitherWay(String a, String b) {
        return blocks.existsByBlockerIdAndBlockedId(a, b) || blocks.existsByBlockerIdAndBlockedId(b, a);
    }

    public boolean hasBlocked(String blocker, String blocked) {
        return blocks.existsByBlockerIdAndBlockedId(blocker, blocked);
    }

    public Set<String> blockedBy(String me) {
        return blocks.findByBlockerId(me).stream().map(b -> b.blockedId).collect(Collectors.toSet());
    }

    public void block(String me, String target) {
        if (me.equals(target)) throw new AppException(ErrorCode.BAD_REQUEST, "You cannot block yourself");
        if (!users.existsById(target)) throw new AppException(ErrorCode.NOT_FOUND, "User not found");
        Block b = new Block();
        b.blockerId = me;
        b.blockedId = target;
        try {
            blocks.save(b);
        } catch (DuplicateKeyException already) {
            // blocking twice is a no-op
        }
    }

    public void unblock(String me, String target) {
        blocks.deleteByBlockerIdAndBlockedId(me, target);
    }

    public List<UserDto> list(String me) {
        return users.findAllById(blockedBy(me)).stream().map(UserDto::of).toList();
    }
}
