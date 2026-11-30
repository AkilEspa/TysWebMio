package edu.uclm.esi.tysweb.beusu.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CitizenRegistrationRequest(
        @NotBlank @Size(max = 255) String nombre,
        @NotBlank @Size(max = 255) String apellidos,
        @NotBlank @Email @Size(max = 255) String email,
        @NotBlank @Pattern(regexp = PasswordConfirmation.PATTERN) String password,
        @NotBlank String confirmPassword,
        @NotBlank @Size(max = 131072) String firmaPng) implements PasswordConfirmation {
}
