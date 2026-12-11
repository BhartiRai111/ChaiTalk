package com.chaitalk.auth;

import com.chaitalk.user.UserDto;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;

public final class AuthDtos {
    private AuthDtos() {}

    public record RegisterRequest(@NotBlank @Email String email, @NotBlank @Size(max = 60) String name,
                                  @NotBlank @Size(min = 8, max = 100) String password) {}

    public record VerifyOtpRequest(@NotBlank @Email String email, @NotBlank @Size(min = 6, max = 6) String otp) {}

    public record ResendOtpRequest(@NotBlank @Email String email) {}

    public record LoginRequest(@NotBlank @Email String email, @NotBlank String password) {}

    public record RefreshRequest(@NotBlank String refreshToken) {}

    public record ForgotPasswordRequest(@NotBlank @Email String email) {}

    public record ResetPasswordRequest(@NotBlank @Email String email, @NotBlank @Size(min = 6, max = 6) String otp,
                                       @NotBlank @Size(min = 8, max = 100) String newPassword) {}

    public record TokenResponse(String accessToken, String refreshToken, long expiresIn, UserDto user) {}

    public record MessageResponse(String message) {}

    public record SessionDto(String id, String device, String ip, Instant createdAt, Instant lastUsedAt,
                             boolean current) {}
}
