/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied. See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */

package org.apache.fineract.consumer.infrastructure.oauth2.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.apache.fineract.consumer.infrastructure.oauth2.data.OAuth2ConsentData;
import org.apache.fineract.consumer.infrastructure.oauth2.data.OAuth2Constants;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;

@ExtendWith(MockitoExtension.class)
class OAuth2AuthorizationCodeConsentValidatorTest {

    private static final String TPP_CLIENT_ID = "demo-tpp";
    private static final String REDIRECT_URI = "https://tpp.example/callback";
    private static final String CODE_VALUE = "authorization-code-value";
    private static final OAuth2TokenType CODE_TOKEN_TYPE = new OAuth2TokenType(OAuth2ParameterNames.CODE);
    private static final UUID CONSENT_ID = UUID.fromString("3f2c8a1e-0000-4000-8000-000000000001");
    private static final Instant FUTURE = Instant.now().plus(1, ChronoUnit.DAYS);
    private static final Instant PAST = Instant.now().minus(1, ChronoUnit.MINUTES);

    @Mock
    private AuthenticationProvider delegate;

    @Mock
    private OAuth2AuthorizationService authorizationService;

    @Mock
    private OAuth2ConsentLookupPort consentLookup;

    private OAuth2AuthorizationCodeConsentValidator provider;

    @BeforeEach
    void setUp() {
        provider = new OAuth2AuthorizationCodeConsentValidator(delegate, authorizationService, consentLookup);
    }

    @Test
    void authorisedUnexpiredConsentDelegatesToWrappedProvider() {
        OAuth2AuthorizationCodeAuthenticationToken codeAuthentication = codeAuthentication();
        Authentication delegateResult = new TestingAuthenticationToken("result", "n/a");
        when(authorizationService.findByToken(CODE_VALUE, CODE_TOKEN_TYPE))
                .thenReturn(authorizationCarryingConsentId());
        when(consentLookup.findConsent(CONSENT_ID)).thenReturn(Optional.of(consent(true, FUTURE)));
        when(delegate.authenticate(codeAuthentication)).thenReturn(delegateResult);

        assertThat(provider.authenticate(codeAuthentication)).isSameAs(delegateResult);
    }

    @Test
    void revokedOrRejectedConsentFailsWithInvalidGrant() {
        when(authorizationService.findByToken(CODE_VALUE, CODE_TOKEN_TYPE))
                .thenReturn(authorizationCarryingConsentId());
        when(consentLookup.findConsent(CONSENT_ID)).thenReturn(Optional.of(consent(false, FUTURE)));

        assertInvalidGrant(() -> provider.authenticate(codeAuthentication()));
    }

    @Test
    void expiredConsentFailsWithInvalidGrant() {
        when(authorizationService.findByToken(CODE_VALUE, CODE_TOKEN_TYPE))
                .thenReturn(authorizationCarryingConsentId());
        when(consentLookup.findConsent(CONSENT_ID)).thenReturn(Optional.of(consent(true, PAST)));

        assertInvalidGrant(() -> provider.authenticate(codeAuthentication()));
    }

    @Test
    void missingConsentRecordFailsWithInvalidGrant() {
        when(authorizationService.findByToken(CODE_VALUE, CODE_TOKEN_TYPE))
                .thenReturn(authorizationCarryingConsentId());
        when(consentLookup.findConsent(CONSENT_ID)).thenReturn(Optional.empty());

        assertInvalidGrant(() -> provider.authenticate(codeAuthentication()));
    }

    @Test
    void authorizationWithoutConsentIdFailsWithInvalidGrant() {
        OAuth2Authorization authorizationWithoutConsent = OAuth2Authorization
                .withRegisteredClient(registeredClient())
                .principalName("user")
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .build();
        when(authorizationService.findByToken(CODE_VALUE, CODE_TOKEN_TYPE))
                .thenReturn(authorizationWithoutConsent);

        assertInvalidGrant(() -> provider.authenticate(codeAuthentication()));
        verify(consentLookup, never()).findConsent(any());
    }

    @Test
    void unknownAuthorizationCodeDelegatesForStandardInvalidGrant() {
        OAuth2AuthorizationCodeAuthenticationToken codeAuthentication = codeAuthentication();
        when(authorizationService.findByToken(CODE_VALUE, CODE_TOKEN_TYPE)).thenReturn(null);

        provider.authenticate(codeAuthentication);

        verify(delegate).authenticate(codeAuthentication);
        verify(consentLookup, never()).findConsent(any());
    }

    @Test
    void supportsMirrorsDelegate() {
        when(delegate.supports(OAuth2AuthorizationCodeAuthenticationToken.class)).thenReturn(true);

        assertThat(provider.supports(OAuth2AuthorizationCodeAuthenticationToken.class)).isTrue();
    }

    private void assertInvalidGrant(ThrowingCallable callable) {
        assertThatThrownBy(callable)
                .isInstanceOfSatisfying(OAuth2AuthenticationException.class, exception ->
                        assertThat(exception.getError().getErrorCode()).isEqualTo(OAuth2ErrorCodes.INVALID_GRANT));
        verify(delegate, never()).authenticate(any());
    }

    private static OAuth2AuthorizationCodeAuthenticationToken codeAuthentication() {
        return new OAuth2AuthorizationCodeAuthenticationToken(CODE_VALUE,
                new TestingAuthenticationToken(TPP_CLIENT_ID, "n/a"), REDIRECT_URI, Map.of());
    }

    private static OAuth2ConsentData consent(boolean authorised, Instant expiresAt) {
        return OAuth2ConsentData.builder()
                .tppClientId(TPP_CLIENT_ID)
                .expiresAt(expiresAt)
                .awaitingAuthorisation(false)
                .authorised(authorised)
                .build();
    }

    private static OAuth2Authorization authorizationCarryingConsentId() {
        OAuth2AuthorizationRequest authorizationRequest = OAuth2AuthorizationRequest.authorizationCode()
                .authorizationUri("https://bff.example" + OAuth2Constants.AUTHORIZATION_ENDPOINT)
                .clientId(TPP_CLIENT_ID)
                .redirectUri(REDIRECT_URI)
                .additionalParameters(parameters ->
                        parameters.put(OAuth2Constants.CONSENT_ID, CONSENT_ID.toString()))
                .build();
        return OAuth2Authorization.withRegisteredClient(registeredClient())
                .principalName("user")
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .attribute(OAuth2AuthorizationRequest.class.getName(), authorizationRequest)
                .build();
    }

    private static RegisteredClient registeredClient() {
        return RegisteredClient.withId("registered-client-id")
                .clientId(TPP_CLIENT_ID)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri(REDIRECT_URI)
                .build();
    }
}
