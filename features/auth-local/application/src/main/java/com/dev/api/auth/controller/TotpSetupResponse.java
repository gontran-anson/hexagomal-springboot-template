package com.dev.api.auth.controller;

import com.dev.api.auth.model.TotpSetup;

/**
 * De quoi enregistrer le compte dans une application d'authentification.
 *
 * @param secret à saisir à la main. Ex. {@code JBSWY3DPEHPK3PXPJBSWY3DPEHPK3PXP}
 * @param uri    à afficher en QR code. Ex. {@code otpauth://totp/API%3Aalice%40example.com?secret=JBSWY3DPEHPK3PXP&issuer=API}
 */
public record TotpSetupResponse(String secret, String uri) {

    static TotpSetupResponse from(TotpSetup setup) {
        return new TotpSetupResponse(setup.secret(), setup.uri());
    }
}
