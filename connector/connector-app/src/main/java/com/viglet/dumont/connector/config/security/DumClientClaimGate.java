/*
 * Copyright (C) 2016-2026 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 */
package com.viglet.dumont.connector.config.security;

import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;

/**
 * Client Silos isolation gate (Viglet Cloud C051). Enforces, at login time, that
 * the authenticated user belongs to the client this instance is dedicated to (see
 * {@code dumont.required-viglet-client}).
 *
 * <p>Membership is read from the {@code viglet_clients} claim, the list of every
 * client a person belongs to, so someone serving two clients reaches both silos
 * without leaving the shared instances. When that claim is absent the gate falls back
 * to {@code viglet_client} and requires it to equal the key. When the list is present
 * it wins, even if the single claim would have matched.
 *
 * <p>Closes the browser (OAuth2 authorization-code) hole the nginx bearer-token
 * gate cannot cover: browser navigation carries an app session cookie, not a JWT,
 * so a non-member could otherwise complete an interactive login at another
 * client's dedicated host. No-op when the required client is blank/unset.
 *
 * @since 2026.2
 */
public final class DumClientClaimGate {

    public static final String VIGLET_CLIENT_CLAIM = "viglet_client";
    public static final String VIGLET_CLIENTS_CLAIM = "viglet_clients";

    private DumClientClaimGate() {
    }

    /**
     * @param requiredClient the key this instance is dedicated to; blank admits anyone
     * @param clientsClaim   the {@code viglet_clients} claim: a list, an array or a
     *                       single string; {@code null} when the token does not carry it
     * @param clientClaim    the {@code viglet_client} claim, read only when
     *                       {@code clientsClaim} is absent
     */
    public static void enforce(String requiredClient, Object clientsClaim, Object clientClaim) {
        if (requiredClient == null || requiredClient.isBlank()) {
            return;
        }
        if (clientsClaim != null) {
            Collection<String> clients = asList(clientsClaim);
            if (!clients.contains(requiredClient)) {
                throw denied(requiredClient, VIGLET_CLIENTS_CLAIM + " claim " + clients
                        + " does not contain required '" + requiredClient + "'");
            }
            return;
        }
        String actual = clientClaim == null ? null : clientClaim.toString();
        if (!requiredClient.equals(actual)) {
            throw denied(requiredClient, VIGLET_CLIENT_CLAIM + " claim '" + actual
                    + "' does not match required '" + requiredClient + "'");
        }
    }

    private static Collection<String> asList(Object claim) {
        if (claim instanceof Collection<?> collection) {
            return collection.stream().filter(Objects::nonNull).map(Object::toString).toList();
        }
        if (claim instanceof Object[] array) {
            return Arrays.stream(array).filter(Objects::nonNull).map(Object::toString).toList();
        }
        return List.of(claim.toString());
    }

    private static OAuth2AuthenticationException denied(String requiredClient, String detail) {
        return new OAuth2AuthenticationException(
                new OAuth2Error(
                        OAuth2ErrorCodes.ACCESS_DENIED,
                        "This instance is restricted to the '" + requiredClient + "' client.",
                        null),
                detail);
    }
}
