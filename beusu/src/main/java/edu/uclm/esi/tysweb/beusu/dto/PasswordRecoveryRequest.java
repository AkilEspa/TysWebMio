package edu.uclm.esi.tysweb.beusu.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record PasswordRecoveryRequest(@NotBlank @Email @Size(max = 255) String email) {
}
