package com.dev.api.auth.controller;

import java.util.List;

/**
 * Codes de secours, à usage unique, montrés une seule fois : à garder hors du téléphone.
 *
 * @param codes un code remplace le code TOTP à la connexion. Ex. <code>["k7mqa-2xhpe", "w9tdn-c4rbz"]</code>
 */
public record RecoveryCodesResponse(List<String> codes) {}
