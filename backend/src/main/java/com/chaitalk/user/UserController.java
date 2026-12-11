package com.chaitalk.user;

import com.chaitalk.auth.AuthUser;
import com.chaitalk.common.AppException;
import com.chaitalk.common.ErrorCode;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/users")
public class UserController {
    private final UserRepository users;

    public UserController(UserRepository users) {
        this.users = users;
    }

    @GetMapping("/me")
    public UserDto me(@AuthenticationPrincipal AuthUser me) {
        return UserDto.of(users.findById(me.userId()).orElseThrow(() -> new AppException(ErrorCode.UNAUTHORIZED, "User not found")));
    }

    @GetMapping("/search")
    public List<UserDto> search(@AuthenticationPrincipal AuthUser me, @RequestParam String q) {
        String term = q.trim();
        if (term.length() < 2) return List.of();
        return users.search(Pattern.quote(term), PageRequest.of(0, 20)).stream()
                .filter(u -> !u.id.equals(me.userId()))
                .map(UserDto::of).toList();
    }
}
