package com.chaitalk.block;

import com.chaitalk.auth.AuthUser;
import com.chaitalk.user.UserDto;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/blocks")
public class BlockController {
    private final BlockService blocks;

    public BlockController(BlockService blocks) {
        this.blocks = blocks;
    }

    @GetMapping
    public List<UserDto> list(@AuthenticationPrincipal AuthUser me) {
        return blocks.list(me.userId());
    }

    @PutMapping("/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void block(@AuthenticationPrincipal AuthUser me, @PathVariable String userId) {
        blocks.block(me.userId(), userId);
    }

    @DeleteMapping("/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unblock(@AuthenticationPrincipal AuthUser me, @PathVariable String userId) {
        blocks.unblock(me.userId(), userId);
    }
}
