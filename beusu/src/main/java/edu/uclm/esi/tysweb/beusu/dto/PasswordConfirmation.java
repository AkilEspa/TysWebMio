package edu.uclm.esi.tysweb.beusu.dto;

import java.nio.charset.StandardCharsets;

import jakarta.validation.constraints.AssertTrue;

public interface PasswordConfirmation {
    String PATTERN = "^(?=.*[a-z])(?=.*[A-Z])(?=.*\\d)(?=.*[^A-Za-z0-9]).{8,}$";

    String password();

    String confirmPassword();

    @AssertTrue(message = "Las contraseñas deben coincidir")
    default boolean isPasswordMatch() {
        return password() == null || confirmPassword() == null || password().equals(confirmPassword());
    }

    @AssertTrue(message = "La contraseña no puede superar los 72 bytes")
    default boolean isPasswordLengthValid() {
        return password() == null || fitsBcrypt(password());
    }

    static boolean fitsBcrypt(String password) {
        return password.getBytes(StandardCharsets.UTF_8).length <= 72;
    }
}
