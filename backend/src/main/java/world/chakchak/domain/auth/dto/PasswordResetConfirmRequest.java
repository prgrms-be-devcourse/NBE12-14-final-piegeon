package world.chakchak.domain.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record PasswordResetConfirmRequest(
        @NotBlank(message = "이메일을 입력해 주세요.")
                @Email(message = "이메일 형식이 아닙니다.")
                @Size(max = 255, message = "이메일은 255자 이하로 입력해 주세요.")
                String email,
        @NotBlank(message = "인증 코드를 입력해 주세요.")
                @Pattern(regexp = "^\\d{6}$", message = "인증 코드는 6자리 숫자여야 합니다.")
                String code,
        @NotBlank(message = "새 비밀번호를 입력해 주세요.")
                @Size(min = 8, max = 64, message = "비밀번호는 8자 이상 64자 이하로 입력해 주세요.")
                @Pattern(regexp = "^[\\x21-\\x7E]*$", message = "비밀번호는 영문, 숫자, 특수문자만 쓸 수 있습니다.")
                @Pattern(
                        regexp =
                                "^(?=.*[A-Za-z])(?=.*[0-9])(?=.*[\\x21-\\x2F\\x3A-\\x40\\x5B-\\x60\\x7B-\\x7E]).*$",
                        message = "비밀번호는 영문, 숫자, 특수문자를 모두 포함해야 합니다.")
                String newPassword) {}
