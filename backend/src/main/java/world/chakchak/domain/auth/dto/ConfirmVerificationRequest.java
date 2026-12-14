package world.chakchak.domain.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import world.chakchak.domain.auth.entity.VerificationPurpose;

public record ConfirmVerificationRequest(
        @NotBlank(message = "이메일을 입력해 주세요.")
                @Email(message = "이메일 형식이 아닙니다.")
                @Size(max = 255, message = "이메일은 255자 이하로 입력해 주세요.")
                String email,
        @NotNull(message = "인증 목적을 지정해 주세요.") VerificationPurpose purpose,
        @NotBlank(message = "인증 코드를 입력해 주세요.")
                @Pattern(regexp = "^\\d{6}$", message = "인증 코드는 6자리 숫자여야 합니다.")
                String code) {}
