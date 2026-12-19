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

package org.apache.fineract.consumer.infrastructure.configs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.ArrayList;
import java.util.List;
import org.apache.fineract.consumer.infrastructure.oauth2.data.OAuth2Constants;
import org.apache.fineract.consumer.infrastructure.oauth2.service.OAuth2AuthorizationCodeConsentValidator;
import org.apache.fineract.consumer.infrastructure.oauth2.service.OAuth2ConsentLookupPort;
import org.apache.fineract.consumer.infrastructure.oauth2.service.OAuth2RefreshTokenConsentValidator;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeAuthenticationProvider;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2ClientCredentialsAuthenticationProvider;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2RefreshTokenAuthenticationProvider;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;

class OAuth2AuthorizationServerConfigTest {

    private static final String ISSUER = "https://bff.example";

    private final OAuth2AuthorizationServerConfig config = new OAuth2AuthorizationServerConfig();

    @Test
    void authorizationServerSettingsUseApiV1PathsAndConfiguredIssuer() {
        AuthorizationServerSettings settings =
                config.authorizationServerSettings(new JwtProperties(null, ISSUER));

        assertThat(settings.getIssuer()).isEqualTo(ISSUER);
        assertThat(settings.getAuthorizationEndpoint())
                .isEqualTo(OAuth2Constants.AUTHORIZATION_ENDPOINT);
        assertThat(settings.getTokenEndpoint()).isEqualTo(OAuth2Constants.TOKEN_ENDPOINT);
        assertThat(settings.getJwkSetEndpoint()).isEqualTo(OAuth2Constants.JWK_SET_ENDPOINT);
        assertThat(settings.getTokenRevocationEndpoint())
                .isEqualTo(OAuth2Constants.TOKEN_REVOCATION_ENDPOINT);
        assertThat(settings.getTokenIntrospectionEndpoint())
                .isEqualTo(OAuth2Constants.TOKEN_INTROSPECTION_ENDPOINT);
    }

    @Test
    void wrapTokenGrantProvidersWrapsAuthorizationCodeAndRefreshTokenProvidersOnly() {
        OAuth2AuthorizationCodeAuthenticationProvider codeProvider =
                mock(OAuth2AuthorizationCodeAuthenticationProvider.class);
        OAuth2RefreshTokenAuthenticationProvider refreshProvider =
                mock(OAuth2RefreshTokenAuthenticationProvider.class);
        OAuth2ClientCredentialsAuthenticationProvider clientCredentialsProvider =
                mock(OAuth2ClientCredentialsAuthenticationProvider.class);
        List<AuthenticationProvider> providers = new ArrayList<>(
                List.of(codeProvider, refreshProvider, clientCredentialsProvider));

        OAuth2AuthorizationServerConfig.wrapTokenGrantProviders(
                providers, mock(OAuth2AuthorizationService.class), mock(OAuth2ConsentLookupPort.class));

        assertThat(providers.get(0)).isInstanceOf(OAuth2AuthorizationCodeConsentValidator.class);
        assertThat(providers.get(1)).isInstanceOf(OAuth2RefreshTokenConsentValidator.class);
        assertThat(providers.get(2)).isSameAs(clientCredentialsProvider);
    }
}
