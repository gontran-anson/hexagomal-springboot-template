package com.dev.api.auth.controller;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Un changement de mot de passe.
 *
 * @param currentPassword le mot de passe actuel. Ex. {@code correct horse battery}
 * @param newPassword     le nouveau. Ex. {@code a brand new password}
 */
public record PasswordChangeRequest(@NotBlank @Size(max = 128) String currentPassword, @NotBlank @Size(max = 128) String newPassword) {}
