package com.chaitalk.auth;

import com.chaitalk.auth.AuthDtos.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class AuthController {
    private final AuthService auth;

    public AuthController(AuthService auth) {
        this.auth = auth;
    }

    @PostMapping("/auth/register")
    @ResponseStatus(HttpStatus.CREATED)
    public MessageResponse register(@Valid @RequestBody RegisterRequest req) {
        return auth.register(req);
    }

    @PostMapping("/auth/verify-otp")
    public TokenResponse verify(@Valid @RequestBody VerifyOtpRequest req, HttpServletRequest http) {
        return auth.verifyEmail(req, http.getHeader("User-Agent"), http.getRemoteAddr());
    }

    @PostMapping("/auth/resend-otp")
    public MessageResponse resend(@Valid @RequestBody ResendOtpRequest req) {
        return auth.resendOtp(req.email());
    }

    @PostMapping("/auth/login")
    public TokenResponse login(@Valid @RequestBody LoginRequest req, HttpServletRequest http) {
        return auth.login(req, http.getHeader("User-Agent"), http.getRemoteAddr());
    }

    @PostMapping("/auth/refresh")
    public TokenResponse refresh(@Valid @RequestBody RefreshRequest req) {
        return auth.refresh(req.refreshToken());
    }

    @PostMapping("/auth/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@Valid @RequestBody RefreshRequest req) {
        auth.logout(req.refreshToken());
    }

    @PostMapping("/auth/forgot-password")
    public MessageResponse forgot(@Valid @RequestBody ForgotPasswordRequest req) {
        return auth.forgotPassword(req.email());
    }

    @PostMapping("/auth/reset-password")
    public MessageResponse reset(@Valid @RequestBody ResetPasswordRequest req) {
        return auth.resetPassword(req);
    }

    @GetMapping("/sessions")
    public java.util.List<SessionDto> sessions(@AuthenticationPrincipal AuthUser me) {
        return auth.listSessions(me.userId(), me.sessionId());
    }

    @DeleteMapping("/sessions/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(@AuthenticationPrincipal AuthUser me, @PathVariable String id) {
        auth.revokeSession(me.userId(), id);
    }
}
