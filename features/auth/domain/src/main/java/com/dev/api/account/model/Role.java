package com.dev.api.account.model;

/**
 * Un rôle : un droit élémentaire, {@code <ressource>:<action>} ({@code post:read}, {@code post:update}…).
 * Fixés par les migrations (un module verrouillé par rôle ajoute les siens) : l'API les liste, ne les crée pas.
 */
public record Role(String code, String description) {}
