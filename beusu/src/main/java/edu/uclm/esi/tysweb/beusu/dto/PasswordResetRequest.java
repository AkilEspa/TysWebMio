package edu.uclm.esi.tysweb.beusu.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record PasswordResetRequest(
        @NotBlank @Size(max = 128) String token,
        @NotBlank @Pattern(regexp = PasswordConfirmation.PATTERN) String password,
        @NotBlank String confirmPassword) implements PasswordConfirmation {
}
