package com.dev.api.account.controller;

import com.dev.api.account.model.AccountStatus;
import com.dev.api.account.port.api.AccountServicePort;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Nouvelles données d'un compte.
 *
 * @param displayName nom affiché. Ex. {@code Alice Martin}
 * @param status      {@code DISABLED} coupe aussitôt toutes ses sessions. Ex. {@code ACTIVE}
 */
public record AccountUpdateRequest(@Size(max = 255) String displayName, @NotNull AccountStatus status) {

    AccountServicePort.UpdateCommand toCommand() {
        return new AccountServicePort.UpdateCommand(displayName, status);
    }
}
