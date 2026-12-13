package com.chaitalk.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import com.chaitalk.auth.AuthDtos.*;
import com.chaitalk.common.AppException;
import com.chaitalk.common.ErrorCode;
import com.chaitalk.config.AppProps;
import com.chaitalk.user.User;
import com.chaitalk.user.UserRepository;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/** In-memory fakes for the three repositories so the real auth rules run without MongoDB. */
class AuthServiceTest {
    UserRepository users = mock(UserRepository.class);
    OtpRepository otps = mock(OtpRepository.class);
    AuthSessionRepository sessions = mock(AuthSessionRepository.class);
    OtpMailer mailer = mock(OtpMailer.class);
    Map<String, User> userStore = new HashMap<>();
    Map<String, Otp> otpStore = new HashMap<>();
    Map<String, AuthSession> sessionStore = new HashMap<>();
    AuthService auth;
    AppProps props = new AppProps(new AppProps.Jwt("test-secret-test-secret-test-secret-123", 15, 30),
            new AppProps.Otp(10, 3, 0), "x@y.z", "http://localhost", new AppProps.RateLimit(100), null, new AppProps.Realtime("local", "t"));

    @BeforeEach
    void setUp() {
        when(users.findByEmail(anyString())).thenAnswer(i -> Optional.ofNullable(userStore.get(i.getArgument(0))));
        when(users.findById(anyString())).thenAnswer(i -> userStore.values().stream().filter(u -> u.id.equals(i.getArgument(0))).findFirst());
        when(users.save(any(User.class))).thenAnswer(i -> {
            User u = i.getArgument(0);
            if (u.id == null) u.id = "u" + (userStore.size() + 1);
            userStore.put(u.email, u);
            return u;
        });
        when(otps.findByEmailAndPurpose(anyString(), any())).thenAnswer(i -> Optional.ofNullable(otpStore.get(i.getArgument(0))));
        when(otps.save(any(Otp.class))).thenAnswer(i -> {
            Otp o = i.getArgument(0);
            otpStore.put(o.email, o);
            return o;
        });
        doAnswer(i -> otpStore.remove(((Otp) i.getArgument(0)).email)).when(otps).delete(any(Otp.class));
        doAnswer(i -> otpStore.remove(i.getArgument(0))).when(otps).deleteByEmailAndPurpose(anyString(), any());
        when(sessions.save(any(AuthSession.class))).thenAnswer(i -> {
            AuthSession s = i.getArgument(0);
            if (s.id == null) s.id = "s" + (sessionStore.size() + 1);
            sessionStore.put(s.id, s);
            return s;
        });
        when(sessions.findById(anyString())).thenAnswer(i -> Optional.ofNullable(sessionStore.get(i.getArgument(0))));
        auth = new AuthService(users, otps, sessions, new JwtService(props), new BCryptPasswordEncoder(4), mailer, props);
    }

    private String registerAndGetOtp() {
        auth.register(new RegisterRequest("Bharti@Example.com", "Bharti", "password123"));
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(mailer, atLeastOnce()).send(eq("bharti@example.com"), anyString(), code.capture());
        return code.getValue();
    }

    @Test
    void registerThenVerifyGivesTokens() {
        String code = registerAndGetOtp();
        TokenResponse t = auth.verifyEmail(new VerifyOtpRequest("bharti@example.com", code), "Chrome", "1.2.3.4");
        assertThat(t.accessToken()).isNotBlank();
        assertThat(t.refreshToken()).contains(".");
        assertThat(userStore.get("bharti@example.com").emailVerified).isTrue();
        assertThat(otpStore).isEmpty();
    }

    @Test
    void loginBlockedUntilVerified() {
        registerAndGetOtp();
        assertThatThrownBy(() -> auth.login(new LoginRequest("bharti@example.com", "password123"), "d", "ip"))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.EMAIL_NOT_VERIFIED));
    }

    @Test
    void wrongOtpIsRejectedAndBurnsAfterMaxAttempts() {
        String code = registerAndGetOtp();
        String wrong = code.equals("000000") ? "111111" : "000000";
        for (int i = 0; i < 3; i++) {
            assertThatThrownBy(() -> auth.verifyEmail(new VerifyOtpRequest("bharti@example.com", wrong), "d", "ip"))
                    .isInstanceOf(AppException.class);
        }
        // third failure deleted the OTP, so even the right code no longer works
        assertThatThrownBy(() -> auth.verifyEmail(new VerifyOtpRequest("bharti@example.com", code), "d", "ip"))
                .isInstanceOf(AppException.class);
    }

    @Test
    void wrongPasswordAndUnknownEmailLookIdentical() {
        String code = registerAndGetOtp();
        auth.verifyEmail(new VerifyOtpRequest("bharti@example.com", code), "d", "ip");
        String m1 = catchMessage(() -> auth.login(new LoginRequest("bharti@example.com", "nope-nope"), "d", "ip"));
        String m2 = catchMessage(() -> auth.login(new LoginRequest("ghost@example.com", "nope-nope"), "d", "ip"));
        assertThat(m1).isEqualTo(m2);
    }

    @Test
    void refreshRotatesAndReuseRevokesSession() {
        String code = registerAndGetOtp();
        TokenResponse first = auth.verifyEmail(new VerifyOtpRequest("bharti@example.com", code), "d", "ip");
        TokenResponse second = auth.refresh(first.refreshToken());
        assertThat(second.refreshToken()).isNotEqualTo(first.refreshToken());

        // replaying the old token = theft signal: it fails AND kills the session, so the new token dies too
        assertThatThrownBy(() -> auth.refresh(first.refreshToken())).isInstanceOf(AppException.class);
        assertThatThrownBy(() -> auth.refresh(second.refreshToken())).isInstanceOf(AppException.class);
    }

    @Test
    void logoutRevokesRefreshToken() {
        String code = registerAndGetOtp();
        TokenResponse t = auth.verifyEmail(new VerifyOtpRequest("bharti@example.com", code), "d", "ip");
        auth.logout(t.refreshToken());
        assertThatThrownBy(() -> auth.refresh(t.refreshToken())).isInstanceOf(AppException.class);
    }

    @Test
    void passwordResetRevokesAllSessions() {
        String code = registerAndGetOtp();
        TokenResponse t = auth.verifyEmail(new VerifyOtpRequest("bharti@example.com", code), "d", "ip");
        when(sessions.findByUserId(anyString())).thenAnswer(i -> sessionStore.values().stream().toList());
        auth.forgotPassword("bharti@example.com");
        ArgumentCaptor<String> c = ArgumentCaptor.forClass(String.class);
        verify(mailer, atLeast(2)).send(eq("bharti@example.com"), anyString(), c.capture());
        auth.resetPassword(new ResetPasswordRequest("bharti@example.com", c.getValue(), "brandNewPass1"));
        assertThatThrownBy(() -> auth.refresh(t.refreshToken())).isInstanceOf(AppException.class);
        assertThat(auth.login(new LoginRequest("bharti@example.com", "brandNewPass1"), "d", "ip").accessToken()).isNotBlank();
    }

    private String catchMessage(Runnable r) {
        try {
            r.run();
            return "no error";
        } catch (AppException e) {
            return e.getMessage();
        }
    }

    private static String eq(String s) {
        return org.mockito.ArgumentMatchers.eq(s);
    }
}
