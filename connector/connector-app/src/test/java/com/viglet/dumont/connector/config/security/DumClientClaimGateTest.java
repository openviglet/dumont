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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;

class DumClientClaimGateTest {

    private static final String REQUIRED = "educacao";

    @Test
    void admitsWhenTheListNamesTheRequiredClient() {
        assertThatCode(() -> DumClientClaimGate.enforce(REQUIRED, List.of("noticias", "educacao"), null))
                .doesNotThrowAnyException();
    }

    @Test
    void theListWinsOverTheSingleClaimWhenPresent() {
        assertThatThrownBy(() -> DumClientClaimGate.enforce(REQUIRED, List.of("noticias"), "educacao"))
                .isInstanceOf(OAuth2AuthenticationException.class)
                .satisfies(e -> {
                    OAuth2AuthenticationException ex = (OAuth2AuthenticationException) e;
                    assertThat(ex.getError().getErrorCode()).isEqualTo(OAuth2ErrorCodes.ACCESS_DENIED);
                    assertThat(ex.getMessage()).contains(DumClientClaimGate.VIGLET_CLIENTS_CLAIM);
                });
    }

    @Test
    void fallsBackToTheSingleClaimWithoutTheList() {
        assertThatCode(() -> DumClientClaimGate.enforce(REQUIRED, null, "educacao"))
                .doesNotThrowAnyException();
    }

    @Test
    void deniesASingleClaimNamingAnotherClient() {
        assertThatThrownBy(() -> DumClientClaimGate.enforce(REQUIRED, null, "noticias"))
                .isInstanceOf(OAuth2AuthenticationException.class)
                .hasMessageContaining("viglet_client claim 'noticias'");
    }

    @Test
    void deniesWhenNoClaimIsPresent() {
        assertThatThrownBy(() -> DumClientClaimGate.enforce(REQUIRED, null, null))
                .isInstanceOf(OAuth2AuthenticationException.class);
    }

    @Test
    void acceptsTheListSpelledAsASingleString() {
        assertThatCode(() -> DumClientClaimGate.enforce(REQUIRED, "educacao", null))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> DumClientClaimGate.enforce(REQUIRED, "noticias", null))
                .isInstanceOf(OAuth2AuthenticationException.class);
    }

    @Test
    void acceptsTheListAsAnArray() {
        assertThatCode(() -> DumClientClaimGate.enforce(REQUIRED, new String[] { "educacao" }, null))
                .doesNotThrowAnyException();
    }

    @Test
    void anEmptyListDeniesEvenWhenTheSingleClaimMatches() {
        assertThatThrownBy(() -> DumClientClaimGate.enforce(REQUIRED, List.of(), "educacao"))
                .isInstanceOf(OAuth2AuthenticationException.class);
    }

    @Test
    void aBlankRequiredClientAdmitsAnything() {
        assertThatCode(() -> DumClientClaimGate.enforce(" ", List.of("noticias"), null))
                .doesNotThrowAnyException();
        assertThatCode(() -> DumClientClaimGate.enforce(null, null, null))
                .doesNotThrowAnyException();
    }
}
