package edu.uclm.esi.tysweb.beusu.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * RegistroRequest
 */
public record RegistroRequest(
	@NotBlank @Size(max = 255) String nombre,
	@NotBlank @Size(max = 255) String apellidos,
	@NotBlank @Email @Size(max = 255) String email,
	@NotBlank @Size(max = 255) String municipio,
	@NotNull @DecimalMin("-90") @DecimalMax("90") Double latitud,
	@NotNull @DecimalMin("-180") @DecimalMax("180") Double longitud,
	@NotBlank @Pattern(regexp = PasswordConfirmation.PATTERN) String password,
	@NotBlank String confirmPassword) implements PasswordConfirmation {
}
