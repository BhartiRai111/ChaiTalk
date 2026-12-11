package com.chaitalk.auth;

import com.chaitalk.auth.AuthDtos.*;
import com.chaitalk.common.AppException;
import com.chaitalk.common.ErrorCode;
import com.chaitalk.config.AppProps;
import com.chaitalk.user.User;
import com.chaitalk.user.UserDto;
import com.chaitalk.user.UserRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class AuthService {
    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository users;
    private final OtpRepository otps;
    private final AuthSessionRepository sessions;
    private final JwtService jwt;
    private final PasswordEncoder encoder;
    private final OtpMailer mailer;
    private final AppProps props;

    public AuthService(UserRepository users, OtpRepository otps, AuthSessionRepository sessions, JwtService jwt,
                       PasswordEncoder encoder, OtpMailer mailer, AppProps props) {
        this.users = users;
        this.otps = otps;
        this.sessions = sessions;
        this.jwt = jwt;
        this.encoder = encoder;
        this.mailer = mailer;
        this.props = props;
    }

    // ---------- registration / email OTP ----------

    public MessageResponse register(RegisterRequest req) {
        String email = normalize(req.email());
        User user = users.findByEmail(email).orElseGet(User::new);
        if (user.emailVerified) throw new AppException(ErrorCode.CONFLICT, "Email already registered");
        user.email = email;
        user.name = req.name().trim();
        user.passwordHash = encoder.encode(req.password());
        users.save(user);
        issueOtp(email, Otp.Purpose.VERIFY_EMAIL);
        return new MessageResponse("OTP sent to " + email);
    }

    public MessageResponse resendOtp(String rawEmail) {
        String email = normalize(rawEmail);
        users.findByEmail(email).filter(u -> !u.emailVerified)
                .ifPresent(u -> issueOtp(email, Otp.Purpose.VERIFY_EMAIL));
        return new MessageResponse("If the account needs verification, a new OTP was sent");
    }

    public TokenResponse verifyEmail(VerifyOtpRequest req, String device, String ip) {
        String email = normalize(req.email());
        checkOtp(email, Otp.Purpose.VERIFY_EMAIL, req.otp());
        User user = users.findByEmail(email)
                .orElseThrow(() -> new AppException(ErrorCode.BAD_REQUEST, "Invalid or expired OTP"));
        user.emailVerified = true;
        users.save(user);
        return startSession(user, device, ip);
    }

    // ---------- login / refresh / logout ----------

    public TokenResponse login(LoginRequest req, String device, String ip) {
        String email = normalize(req.email());
        User user = users.findByEmail(email).orElse(null);
        // Same message for unknown email and wrong password: do not reveal which accounts exist.
        if (user == null || !encoder.matches(req.password(), user.passwordHash)) {
            throw new AppException(ErrorCode.UNAUTHORIZED, "Invalid email or password");
        }
        if (!user.emailVerified) {
            try {
                issueOtp(email, Otp.Purpose.VERIFY_EMAIL);
            } catch (AppException tooSoon) {
                // an OTP was just sent: still tell the client to go to the verify screen
            }
            throw new AppException(ErrorCode.EMAIL_NOT_VERIFIED, "Email not verified. Enter the OTP we sent you");
        }
        return startSession(user, device, ip);
    }

    /** Rotates the refresh token. Presenting an already-used token revokes the whole session. */
    public TokenResponse refresh(String refreshToken) {
        String[] parts = split(refreshToken);
        AuthSession s = sessions.findById(parts[0]).orElseThrow(this::invalidRefresh);
        if (s.revoked || s.expiresAt.isBefore(Instant.now())) throw invalidRefresh();
        String hash = sha256(parts[1]);
        if (hash.equals(s.prevTokenHash)) {
            s.revoked = true;
            sessions.save(s);
            throw invalidRefresh();
        }
        if (!hash.equals(s.tokenHash)) throw invalidRefresh();
        User user = users.findById(s.userId).orElseThrow(this::invalidRefresh);
        String secret = newSecret();
        s.prevTokenHash = s.tokenHash;
        s.tokenHash = sha256(secret);
        s.lastUsedAt = Instant.now();
        sessions.save(s);
        return tokens(user, s, s.id + "." + secret);
    }

    public void logout(String refreshToken) {
        try {
            String[] parts = split(refreshToken);
            sessions.findById(parts[0]).ifPresent(s -> {
                if (sha256(parts[1]).equals(s.tokenHash)) {
                    s.revoked = true;
                    sessions.save(s);
                }
            });
        } catch (AppException ignored) {
            // logging out with a garbage token is a no-op
        }
    }

    // ---------- password reset ----------

    public MessageResponse forgotPassword(String rawEmail) {
        String email = normalize(rawEmail);
        users.findByEmail(email).filter(u -> u.emailVerified)
                .ifPresent(u -> issueOtp(email, Otp.Purpose.RESET_PASSWORD));
        return new MessageResponse("If that email exists, an OTP was sent");
    }

    public MessageResponse resetPassword(ResetPasswordRequest req) {
        String email = normalize(req.email());
        checkOtp(email, Otp.Purpose.RESET_PASSWORD, req.otp());
        User user = users.findByEmail(email)
                .orElseThrow(() -> new AppException(ErrorCode.BAD_REQUEST, "Invalid or expired OTP"));
        user.passwordHash = encoder.encode(req.newPassword());
        users.save(user);
        List<AuthSession> all = sessions.findByUserId(user.id);
        all.forEach(s -> s.revoked = true);
        sessions.saveAll(all);
        return new MessageResponse("Password updated. Please log in again");
    }

    // ---------- sessions page ----------

    public List<SessionDto> listSessions(String userId, String currentSessionId) {
        return sessions.findByUserIdAndRevokedFalseOrderByLastUsedAtDesc(userId).stream()
                .filter(s -> s.expiresAt.isAfter(Instant.now()))
                .map(s -> new SessionDto(s.id, s.device, s.ip, s.createdAt, s.lastUsedAt, s.id.equals(currentSessionId)))
                .toList();
    }

    public void revokeSession(String userId, String sessionId) {
        AuthSession s = sessions.findById(sessionId).filter(x -> x.userId.equals(userId))
                .orElseThrow(() -> new AppException(ErrorCode.NOT_FOUND, "Session not found"));
        s.revoked = true;
        sessions.save(s);
    }

    // ---------- internals ----------

    private TokenResponse startSession(User user, String device, String ip) {
        AuthSession s = new AuthSession();
        s.userId = user.id;
        s.device = device == null ? "Unknown device" : abbreviate(device, 120);
        s.ip = ip;
        s.expiresAt = Instant.now().plus(Duration.ofDays(props.jwt().refreshTtlDays()));
        String secret = newSecret();
        s.tokenHash = sha256(secret);
        s = sessions.save(s);
        return tokens(user, s, s.id + "." + secret);
    }

    private TokenResponse tokens(User user, AuthSession s, String refreshToken) {
        return new TokenResponse(jwt.createAccessToken(user.id, s.id), refreshToken, jwt.accessTtlSeconds(), UserDto.of(user));
    }

    void issueOtp(String email, Otp.Purpose purpose) {
        var existing = otps.findByEmailAndPurpose(email, purpose);
        if (existing.isPresent() && existing.get().createdAt
                .plusSeconds(props.otp().resendSeconds()).isAfter(Instant.now())) {
            throw new AppException(ErrorCode.RATE_LIMITED, "Please wait a few seconds before requesting another OTP");
        }
        otps.deleteByEmailAndPurpose(email, purpose);
        String code = String.format("%06d", RANDOM.nextInt(1_000_000));
        Otp otp = new Otp();
        otp.email = email;
        otp.purpose = purpose;
        otp.codeHash = hashOtp(email, code);
        otp.expiresAt = Instant.now().plus(Duration.ofMinutes(props.otp().ttlMinutes()));
        otps.save(otp);
        mailer.send(email, purpose == Otp.Purpose.VERIFY_EMAIL ? "Verify your ChaiTalk email" : "Reset your ChaiTalk password", code);
    }

    private void checkOtp(String email, Otp.Purpose purpose, String code) {
        AppException bad = new AppException(ErrorCode.BAD_REQUEST, "Invalid or expired OTP");
        Otp otp = otps.findByEmailAndPurpose(email, purpose).orElseThrow(() -> bad);
        if (otp.expiresAt.isBefore(Instant.now())) {
            otps.delete(otp);
            throw bad;
        }
        if (!MessageDigest.isEqual(otp.codeHash.getBytes(StandardCharsets.UTF_8),
                hashOtp(email, code).getBytes(StandardCharsets.UTF_8))) {
            otp.attempts++;
            if (otp.attempts >= props.otp().maxAttempts()) otps.delete(otp);
            else otps.save(otp);
            throw bad;
        }
        otps.delete(otp);
    }

    private String hashOtp(String email, String code) {
        return sha256(code + ":" + email + ":" + props.jwt().secret());
    }

    private String[] split(String refreshToken) {
        int dot = refreshToken == null ? -1 : refreshToken.indexOf('.');
        if (dot <= 0) throw invalidRefresh();
        return new String[]{refreshToken.substring(0, dot), refreshToken.substring(dot + 1)};
    }

    private AppException invalidRefresh() {
        return new AppException(ErrorCode.UNAUTHORIZED, "Invalid refresh token");
    }

    private static String newSecret() {
        byte[] b = new byte[32];
        RANDOM.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase();
    }

    private static String abbreviate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }
}
