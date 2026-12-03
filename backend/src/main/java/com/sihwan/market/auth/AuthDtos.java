package com.sihwan.market.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class AuthDtos {
    private AuthDtos() {}

    public record SignupRequest(
            @NotBlank @Email String email,
            @NotBlank @Size(min = 8, max = 72) String password,
            @NotBlank @Size(max = 50) String name,
            @NotBlank @Pattern(regexp = "BUYER|SELLER", message = "role은 BUYER 또는 SELLER") String role,
            @Size(max = 100) String storeName,
            String businessNumber, String representative, String phone) {} // 뒤의 셋은 판매자만, SellerService에서 확인

    public record LoginRequest(@NotBlank String email, @NotBlank String password) {}

    public record PasswordChangeRequest(@NotBlank String currentPassword,
                                        @NotBlank @Size(min = 8, max = 72) String newPassword) {}

    public record WithdrawRequest(String password) {} // 비밀번호가 없는 소셜 계정은 비워 보낸다

    public record LinkRequest(String password) {}

    public record TokenRequest(@NotBlank String token) {}

    public record ForgotRequest(@NotBlank String email) {}

    public record ResetRequest(@NotBlank String token, @NotBlank @Size(min = 8, max = 72) String newPassword) {}

    public record TokenResponse(String accessToken) {}
}
