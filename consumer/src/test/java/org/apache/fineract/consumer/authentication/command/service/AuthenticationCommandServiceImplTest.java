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
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */

package org.apache.fineract.consumer.authentication.command.service;

import static org.apache.fineract.consumer.testsupport.ExceptionSupplierAnswers.throwsCallerSuppliedException;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.apache.fineract.consumer.infrastructure.access.data.AuthenticationConstants;
import org.apache.fineract.consumer.authentication.command.data.PrincipalUserAuthCredentialsCommandData;
import org.apache.fineract.consumer.authentication.command.data.PrincipalUserAuthCommandData;
import org.apache.fineract.consumer.authentication.command.data.EstablishedSessionCommandData;
import org.apache.fineract.consumer.authentication.command.data.LoginChallengeCommandData;
import org.apache.fineract.consumer.authentication.command.data.LoginCommand;
import org.apache.fineract.consumer.authentication.command.data.LogoutCommand;
import org.apache.fineract.consumer.authentication.command.data.RefreshSessionCommand;
import org.apache.fineract.consumer.authentication.command.data.VerifyTwoFactorCommand;
import org.apache.fineract.consumer.authentication.command.domain.RefreshToken;
import org.apache.fineract.consumer.authentication.command.exception.AuthenticationKycRevokedException;
import org.apache.fineract.consumer.authentication.command.exception.InvalidCredentialsException;
import org.apache.fineract.consumer.authentication.command.exception.RefreshTokenInvalidException;
import org.apache.fineract.consumer.authentication.command.exception.TwoFactorInvalidException;
import org.apache.fineract.consumer.authentication.command.repository.RefreshTokenCommandRepository;
import org.apache.fineract.consumer.infrastructure.access.service.JwtDenylist;
import org.apache.fineract.consumer.infrastructure.audit.data.AuditEventType;
import org.apache.fineract.consumer.infrastructure.audit.data.NonTransactionalAuditEvent;
import org.apache.fineract.consumer.infrastructure.configs.AuthenticationProperties;
import org.apache.fineract.consumer.infrastructure.fineractclient.configs.FineractClientProperties;
import org.apache.fineract.consumer.infrastructure.jwt.data.IssuedJwt;
import org.apache.fineract.consumer.infrastructure.jwt.data.JwtClaims;
import org.apache.fineract.consumer.infrastructure.jwt.service.JwtIssuer;
import org.apache.fineract.consumer.infrastructure.kyc.service.ClientStandingChecker;
import org.apache.fineract.consumer.infrastructure.otp.data.OtpConstants;
import org.apache.fineract.consumer.infrastructure.otp.data.OtpDestination;
import org.apache.fineract.consumer.infrastructure.otp.data.OtpPurpose;
import org.apache.fineract.consumer.infrastructure.otp.service.OtpService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class AuthenticationCommandServiceImplTest {

    private static final Long USER_ID = 7L;
    private static final Long FINERACT_CLIENT_ID = 11L;
    private static final UUID PUBLIC_ID = UUID.fromString("3f2c8a1e-0000-4000-8000-000000000001");
    private static final String EMAIL = "user@test.com";
    private static final String RAW_PASSWORD = "Correct-password1";
    private static final String PASSWORD_HASH = "{bcrypt}$2a$10$hash";
    private static final String DEVICE_FINGERPRINT = "test-device";
    private static final String OTHER_DEVICE_FINGERPRINT = "other-device";
    private static final String TENANT_ID = "default";
    private static final String OTP_TOKEN = "ABC123";
    private static final String CHALLENGE_TOKEN = "challenge-token";
    private static final String PRESENTED_REFRESH_TOKEN = "presented-refresh-token";
    private static final String PRESENTED_TOKEN_HASH = "hash-of-presented-token";
    private static final String OTHER_TOKEN_HASH = "other-hash";
    private static final String ACCESS_TOKEN = "access-token";
    private static final String REISSUED_ACCESS_TOKEN = "reissued-access-token";
    private static final Long NEW_TOKEN_ID = 42L;
    private static final Long SUCCESSOR_ID = 43L;

    private static final AuthenticationProperties PROPERTIES = new AuthenticationProperties(
            Duration.ofMinutes(15), Duration.ofMinutes(5), Duration.ofDays(1), Duration.ofSeconds(30), false);
    private static final FineractClientProperties FINERACT_PROPERTIES = new FineractClientProperties(
            null, null, null, TENANT_ID);

    @Mock
    private PrincipalUserAuthLookupPort principalUserAuthLookup;
    @Mock
    private OtpService otpService;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private JwtIssuer jwtIssuer;
    @Mock
    private JwtDecoder jwtDecoder;
    @Mock
    private JwtDenylist jwtDenylist;
    @Mock
    private RefreshTokenCommandRepository refreshTokenCommandRepository;
    @Mock
    private ClientStandingChecker clientStandingChecker;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    private AuthenticationCommandServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new AuthenticationCommandServiceImpl(principalUserAuthLookup, otpService, passwordEncoder,
                jwtIssuer, jwtDecoder, jwtDenylist, refreshTokenCommandRepository, clientStandingChecker, PROPERTIES,
                FINERACT_PROPERTIES, eventPublisher);
    }

    private static PrincipalUserAuthCredentialsCommandData credentials(boolean bound) {
        return PrincipalUserAuthCredentialsCommandData.builder()
                .publicId(PUBLIC_ID)
                .bound(bound)
                .passwordHash(PASSWORD_HASH)
                .build();
    }

    private static PrincipalUserAuthCommandData boundPrincipal() {
        return PrincipalUserAuthCommandData.builder()
                .id(USER_ID)
                .publicId(PUBLIC_ID)
                .fineractClientId(FINERACT_CLIENT_ID)
                .bound(true)
                .build();
    }

    private static PrincipalUserAuthCommandData unboundPrincipal() {
        return PrincipalUserAuthCommandData.builder()
                .id(USER_ID)
                .publicId(PUBLIC_ID)
                .fineractClientId(FINERACT_CLIENT_ID)
                .bound(false)
                .build();
    }

    private static LoginCommand loginCommand() {
        return LoginCommand.builder()
                .email(EMAIL)
                .password(RAW_PASSWORD)
                .deviceFingerprint(DEVICE_FINGERPRINT)
                .build();
    }

    private static IssuedJwt issuedJwt(String tokenValue, Duration ttl) {
        return IssuedJwt.builder()
                .tokenValue(tokenValue)
                .expiresAt(Instant.now().plus(ttl))
                .build();
    }

    @Nested
    class Login {

        @Test
        void successSendsOtpAndIssuesDeviceBoundChallenge() {
            when(principalUserAuthLookup.findCredentialsByEmail(EMAIL)).thenReturn(Optional.of(credentials(true)));
            when(passwordEncoder.matches(RAW_PASSWORD, PASSWORD_HASH)).thenReturn(true);
            when(jwtIssuer.issue(eq(PUBLIC_ID.toString()), anyMap(), eq(PROPERTIES.getChallengeTokenTtl())))
                    .thenReturn(issuedJwt(CHALLENGE_TOKEN, PROPERTIES.getChallengeTokenTtl()));

            LoginChallengeCommandData challenge = service.login(loginCommand());

            verify(otpService).createOtp(PUBLIC_ID, OtpPurpose.LOGIN_TWO_FACTOR, OtpDestination.builder()
                    .deliveryMethod(OtpConstants.EMAIL_DELIVERY_METHOD_NAME)
                    .target(EMAIL)
                    .build());
            @SuppressWarnings("unchecked")
            ArgumentCaptor<Map<String, Object>> claims = ArgumentCaptor.forClass(Map.class);
            verify(jwtIssuer).issue(eq(PUBLIC_ID.toString()), claims.capture(),
                    eq(PROPERTIES.getChallengeTokenTtl()));
            assertThat(claims.getValue())
                    .containsEntry(JwtClaims.PURPOSE, AuthenticationConstants.CHALLENGE_PURPOSE_VALUE)
                    .containsEntry(JwtClaims.DEVICE_FINGERPRINT, DEVICE_FINGERPRINT);
            assertThat(challenge.getChallengeToken()).isEqualTo(CHALLENGE_TOKEN);
            assertThat(challenge.getSentTo()).isEqualTo("u***@test.com");
        }

        @Test
        void unknownEmailIsRejectedWithoutSendingOtp() {
            when(principalUserAuthLookup.findCredentialsByEmail(EMAIL)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.login(loginCommand()))
                    .isInstanceOf(InvalidCredentialsException.class);
            verify(otpService, never()).createOtp(any(), any(), any());
        }

        @Test
        void wrongPasswordIsRejectedWithoutSendingOtp() {
            when(principalUserAuthLookup.findCredentialsByEmail(EMAIL)).thenReturn(Optional.of(credentials(true)));
            when(passwordEncoder.matches(RAW_PASSWORD, PASSWORD_HASH)).thenReturn(false);

            assertThatThrownBy(() -> service.login(loginCommand()))
                    .isInstanceOf(InvalidCredentialsException.class);
            verify(otpService, never()).createOtp(any(), any(), any());
        }

        @Test
        void notBoundUserIsRejectedBeforePasswordCheck() {
            when(principalUserAuthLookup.findCredentialsByEmail(EMAIL))
                    .thenReturn(Optional.of(credentials(false)));

            assertThatThrownBy(() -> service.login(loginCommand()))
                    .isInstanceOf(InvalidCredentialsException.class);
            verify(passwordEncoder, never()).matches(anyString(), anyString());
        }
    }

    @Nested
    class VerifyTwoFactor {

        private VerifyTwoFactorCommand command() {
            return VerifyTwoFactorCommand.builder()
                    .challengeToken(CHALLENGE_TOKEN)
                    .token(OTP_TOKEN)
                    .deviceFingerprint(DEVICE_FINGERPRINT)
                    .build();
        }

        private Jwt challengeJwt(String purpose, String deviceFingerprint) {
            return Jwt.withTokenValue(CHALLENGE_TOKEN)
                    .header("alg", "ES256")
                    .subject(PUBLIC_ID.toString())
                    .claim(JwtClaims.PURPOSE, purpose)
                    .claim(JwtClaims.DEVICE_FINGERPRINT, deviceFingerprint)
                    .build();
        }

        @Test
        void successEstablishesSessionWithHashedPersistedRefreshToken() {
            when(jwtDecoder.decode(CHALLENGE_TOKEN))
                    .thenReturn(challengeJwt(AuthenticationConstants.CHALLENGE_PURPOSE_VALUE, DEVICE_FINGERPRINT));
            when(principalUserAuthLookup.findByPublicId(PUBLIC_ID)).thenReturn(boundPrincipal());
            when(clientStandingChecker.isActive(FINERACT_CLIENT_ID)).thenReturn(true);
            when(jwtIssuer.issue(eq(PUBLIC_ID.toString()), anyMap(), eq(PROPERTIES.getAccessTokenTtl())))
                    .thenReturn(issuedJwt(ACCESS_TOKEN, PROPERTIES.getAccessTokenTtl()));
            when(refreshTokenCommandRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

            EstablishedSessionCommandData session = service.verifyTwoFactor(command());

            verify(otpService).validateOtp(eq(PUBLIC_ID), eq(OtpPurpose.LOGIN_TWO_FACTOR), eq(OTP_TOKEN), any());
            assertThat(session.getAccessToken()).isEqualTo(ACCESS_TOKEN);
            assertThat(session.getRefreshToken()).isNotBlank();

            @SuppressWarnings("unchecked")
            ArgumentCaptor<Map<String, Object>> accessClaims = ArgumentCaptor.forClass(Map.class);
            verify(jwtIssuer).issue(eq(PUBLIC_ID.toString()), accessClaims.capture(),
                    eq(PROPERTIES.getAccessTokenTtl()));
            assertThat(accessClaims.getValue())
                    .containsEntry(JwtClaims.TENANT, TENANT_ID)
                    .containsEntry(JwtClaims.KYC_VERIFIED, true)
                    .containsEntry(JwtClaims.SCOPE, AuthenticationConstants.SCOPE_CONSUMER_FULL)
                    .containsEntry(JwtClaims.DEVICE_FINGERPRINT, DEVICE_FINGERPRINT);

            ArgumentCaptor<RefreshToken> saved = ArgumentCaptor.forClass(RefreshToken.class);
            verify(refreshTokenCommandRepository).save(saved.capture());
            assertThat(saved.getValue().getUserId()).isEqualTo(USER_ID);
            assertThat(saved.getValue().getDeviceFingerprint()).isEqualTo(DEVICE_FINGERPRINT);
            assertThat(saved.getValue().getTokenHash())
                    .isNotEqualTo(session.getRefreshToken())
                    .hasSize(64)
                    .matches("[0-9a-f]+");
        }

        @Test
        void boundUserFailingStandingCheckIsDenied() {
            when(jwtDecoder.decode(CHALLENGE_TOKEN))
                    .thenReturn(challengeJwt(AuthenticationConstants.CHALLENGE_PURPOSE_VALUE, DEVICE_FINGERPRINT));
            when(principalUserAuthLookup.findByPublicId(PUBLIC_ID)).thenReturn(boundPrincipal());
            when(clientStandingChecker.isActive(FINERACT_CLIENT_ID)).thenReturn(false);

            assertThatThrownBy(() -> service.verifyTwoFactor(command()))
                    .isInstanceOf(AuthenticationKycRevokedException.class)
                    .hasFieldOrPropertyWithValue("code", AuthenticationKycRevokedException.CODE);
            verify(jwtIssuer, never()).issue(anyString(), anyMap(), any());
            verify(refreshTokenCommandRepository, never()).save(any());
        }

        @Test
        void unboundUserSkipsStandingCheck() {
            when(jwtDecoder.decode(CHALLENGE_TOKEN))
                    .thenReturn(challengeJwt(AuthenticationConstants.CHALLENGE_PURPOSE_VALUE, DEVICE_FINGERPRINT));
            when(principalUserAuthLookup.findByPublicId(PUBLIC_ID)).thenReturn(unboundPrincipal());
            when(jwtIssuer.issue(eq(PUBLIC_ID.toString()), anyMap(), eq(PROPERTIES.getAccessTokenTtl())))
                    .thenReturn(issuedJwt(ACCESS_TOKEN, PROPERTIES.getAccessTokenTtl()));
            when(refreshTokenCommandRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

            service.verifyTwoFactor(command());

            verify(clientStandingChecker, never()).isActive(any());
            @SuppressWarnings("unchecked")
            ArgumentCaptor<Map<String, Object>> accessClaims = ArgumentCaptor.forClass(Map.class);
            verify(jwtIssuer).issue(eq(PUBLIC_ID.toString()), accessClaims.capture(),
                    eq(PROPERTIES.getAccessTokenTtl()));
            assertThat(accessClaims.getValue()).containsEntry(JwtClaims.KYC_VERIFIED, false);
        }

        @Test
        void missingChallengePurposeIsRejected() {
            when(jwtDecoder.decode(CHALLENGE_TOKEN)).thenReturn(challengeJwt("other-purpose", DEVICE_FINGERPRINT));

            assertThatThrownBy(() -> service.verifyTwoFactor(command()))
                    .isInstanceOf(TwoFactorInvalidException.class);
            verify(otpService, never()).validateOtp(any(), any(), any(), any());
        }

        @Test
        void deviceFingerprintMismatchIsRejected() {
            when(jwtDecoder.decode(CHALLENGE_TOKEN)).thenReturn(
                    challengeJwt(AuthenticationConstants.CHALLENGE_PURPOSE_VALUE, OTHER_DEVICE_FINGERPRINT));

            assertThatThrownBy(() -> service.verifyTwoFactor(command()))
                    .isInstanceOf(TwoFactorInvalidException.class);
            verify(otpService, never()).validateOtp(any(), any(), any(), any());
        }

        @Test
        void invalidChallengeTokenIsRejected() {
            when(jwtDecoder.decode(CHALLENGE_TOKEN)).thenThrow(new JwtException("bad token"));

            assertThatThrownBy(() -> service.verifyTwoFactor(command()))
                    .isInstanceOf(TwoFactorInvalidException.class);
        }

        @Test
        void wrongOtpIsWrappedAsTwoFactorFailure() {
            when(jwtDecoder.decode(CHALLENGE_TOKEN))
                    .thenReturn(challengeJwt(AuthenticationConstants.CHALLENGE_PURPOSE_VALUE, DEVICE_FINGERPRINT));
            doAnswer(throwsCallerSuppliedException(3))
                    .when(otpService).validateOtp(eq(PUBLIC_ID), eq(OtpPurpose.LOGIN_TWO_FACTOR), eq(OTP_TOKEN), any());

            assertThatThrownBy(() -> service.verifyTwoFactor(command()))
                    .isInstanceOf(TwoFactorInvalidException.class)
                    .hasFieldOrPropertyWithValue("code", TwoFactorInvalidException.CODE);
            verify(refreshTokenCommandRepository, never()).save(any());
        }
    }

    @Nested
    class Refresh {

        private RefreshSessionCommand command(String deviceFingerprint) {
            return RefreshSessionCommand.builder()
                    .refreshToken(PRESENTED_REFRESH_TOKEN)
                    .deviceFingerprint(deviceFingerprint)
                    .build();
        }

        private RefreshToken activeToken() {
            return RefreshToken.issue(USER_ID, PRESENTED_TOKEN_HASH, DEVICE_FINGERPRINT,
                    Instant.now().plusSeconds(3600));
        }

        @Test
        void successRotatesAndRevokesPredecessor() {
            RefreshToken predecessor = activeToken();
            when(refreshTokenCommandRepository.findByTokenHash(anyString())).thenReturn(Optional.of(predecessor));
            when(principalUserAuthLookup.findById(USER_ID)).thenReturn(boundPrincipal());
            when(clientStandingChecker.isActive(FINERACT_CLIENT_ID)).thenReturn(true);
            when(jwtIssuer.issue(eq(PUBLIC_ID.toString()), anyMap(), eq(PROPERTIES.getAccessTokenTtl())))
                    .thenReturn(issuedJwt("new-access-token", PROPERTIES.getAccessTokenTtl()));
            when(refreshTokenCommandRepository.save(any())).thenAnswer(invocation -> {
                RefreshToken saved = invocation.getArgument(0);
                if (saved.getId() == null) {
                    ReflectionTestUtils.setField(saved, "id", NEW_TOKEN_ID);
                }
                return saved;
            });

            EstablishedSessionCommandData session = service.refresh(command(DEVICE_FINGERPRINT));

            assertThat(session.getAccessToken()).isEqualTo("new-access-token");
            assertThat(session.getRefreshToken()).isNotEqualTo(PRESENTED_REFRESH_TOKEN);
            assertThat(predecessor.getRotatedTo()).isEqualTo(NEW_TOKEN_ID);
            assertThat(predecessor.getRevokedAt()).isNotNull();

            @SuppressWarnings("unchecked")
            ArgumentCaptor<Map<String, Object>> accessClaims = ArgumentCaptor.forClass(Map.class);
            verify(jwtIssuer).issue(eq(PUBLIC_ID.toString()), accessClaims.capture(),
                    eq(PROPERTIES.getAccessTokenTtl()));
            assertThat(accessClaims.getValue())
                    .containsEntry(JwtClaims.TENANT, TENANT_ID)
                    .containsEntry(JwtClaims.KYC_VERIFIED, true)
                    .containsEntry(JwtClaims.SCOPE, AuthenticationConstants.SCOPE_CONSUMER_FULL)
                    .containsEntry(JwtClaims.DEVICE_FINGERPRINT, DEVICE_FINGERPRINT);
        }

        @Test
        void replayedTokenWithinGraceEstablishesForkedSession() {
            RefreshToken replayed = activeToken();
            replayed.rotateTo(SUCCESSOR_ID);
            RefreshToken activeSuccessor = activeToken();
            when(refreshTokenCommandRepository.findByTokenHash(anyString())).thenReturn(Optional.of(replayed));
            when(refreshTokenCommandRepository.findById(SUCCESSOR_ID)).thenReturn(Optional.of(activeSuccessor));
            when(principalUserAuthLookup.findById(USER_ID)).thenReturn(boundPrincipal());
            when(clientStandingChecker.isActive(FINERACT_CLIENT_ID)).thenReturn(true);
            when(jwtIssuer.issue(eq(PUBLIC_ID.toString()), anyMap(), eq(PROPERTIES.getAccessTokenTtl())))
                    .thenReturn(issuedJwt("forked-access-token", PROPERTIES.getAccessTokenTtl()));
            when(refreshTokenCommandRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

            EstablishedSessionCommandData session = service.refresh(command(DEVICE_FINGERPRINT));

            assertThat(session.getAccessToken()).isEqualTo("forked-access-token");
            assertThat(session.getRefreshToken()).isNotEqualTo(PRESENTED_REFRESH_TOKEN);
            assertThat(replayed.getRotatedTo()).isEqualTo(SUCCESSOR_ID);
        }

        @Test
        void replayedTokenWithinGraceIsRejectedWhenSuccessorWasRevoked() {
            RefreshToken replayed = activeToken();
            replayed.rotateTo(SUCCESSOR_ID);
            RefreshToken revokedSuccessor = activeToken();
            revokedSuccessor.revoke();
            when(refreshTokenCommandRepository.findByTokenHash(anyString())).thenReturn(Optional.of(replayed));
            when(refreshTokenCommandRepository.findById(SUCCESSOR_ID)).thenReturn(Optional.of(revokedSuccessor));

            assertThatThrownBy(() -> service.refresh(command(DEVICE_FINGERPRINT)))
                    .isInstanceOf(RefreshTokenInvalidException.class);
            verify(refreshTokenCommandRepository, never()).findByUserId(any());
            verify(jwtIssuer, never()).issue(anyString(), anyMap(), any());
            ArgumentCaptor<NonTransactionalAuditEvent> auditCaptor =
                    ArgumentCaptor.forClass(NonTransactionalAuditEvent.class);
            verify(eventPublisher).publishEvent(auditCaptor.capture());
            assertThat(auditCaptor.getValue().getEventType()).isEqualTo(AuditEventType.REFRESH_TOKEN_REJECTED);
            assertThat(auditCaptor.getValue().getDetails()).containsEntry("reason", "revoked");
        }

        @Test
        void replayedTokenWithinGraceFollowsMultiHopActiveSuccessorChain() {
            long secondSuccessorId = SUCCESSOR_ID + 1;
            RefreshToken replayed = activeToken();
            replayed.rotateTo(SUCCESSOR_ID);
            RefreshToken intermediate = activeToken();
            intermediate.rotateTo(secondSuccessorId);
            RefreshToken activeHead = activeToken();
            when(refreshTokenCommandRepository.findByTokenHash(anyString())).thenReturn(Optional.of(replayed));
            when(refreshTokenCommandRepository.findById(SUCCESSOR_ID)).thenReturn(Optional.of(intermediate));
            when(refreshTokenCommandRepository.findById(secondSuccessorId)).thenReturn(Optional.of(activeHead));
            when(principalUserAuthLookup.findById(USER_ID)).thenReturn(boundPrincipal());
            when(clientStandingChecker.isActive(FINERACT_CLIENT_ID)).thenReturn(true);
            when(jwtIssuer.issue(eq(PUBLIC_ID.toString()), anyMap(), eq(PROPERTIES.getAccessTokenTtl())))
                    .thenReturn(issuedJwt("forked-access-token", PROPERTIES.getAccessTokenTtl()));
            when(refreshTokenCommandRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

            EstablishedSessionCommandData session = service.refresh(command(DEVICE_FINGERPRINT));

            assertThat(session.getAccessToken()).isEqualTo("forked-access-token");
        }

        @Test
        void replayedTokenWithinGraceIsRejectedWhenMultiHopSuccessorHeadWasRevoked() {
            long secondSuccessorId = SUCCESSOR_ID + 1;
            RefreshToken replayed = activeToken();
            replayed.rotateTo(SUCCESSOR_ID);
            RefreshToken intermediate = activeToken();
            intermediate.rotateTo(secondSuccessorId);
            RefreshToken revokedHead = activeToken();
            revokedHead.revoke();
            when(refreshTokenCommandRepository.findByTokenHash(anyString())).thenReturn(Optional.of(replayed));
            when(refreshTokenCommandRepository.findById(SUCCESSOR_ID)).thenReturn(Optional.of(intermediate));
            when(refreshTokenCommandRepository.findById(secondSuccessorId)).thenReturn(Optional.of(revokedHead));

            assertThatThrownBy(() -> service.refresh(command(DEVICE_FINGERPRINT)))
                    .isInstanceOf(RefreshTokenInvalidException.class);
            verify(jwtIssuer, never()).issue(anyString(), anyMap(), any());
        }

        @Test
        void replayedTokenWithinGraceIsRejectedWhenSuccessorIsMissing() {
            RefreshToken replayed = activeToken();
            replayed.rotateTo(SUCCESSOR_ID);
            when(refreshTokenCommandRepository.findByTokenHash(anyString())).thenReturn(Optional.of(replayed));
            when(refreshTokenCommandRepository.findById(SUCCESSOR_ID)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.refresh(command(DEVICE_FINGERPRINT)))
                    .isInstanceOf(RefreshTokenInvalidException.class);
            verify(jwtIssuer, never()).issue(anyString(), anyMap(), any());
        }

        @Test
        void replayedTokenWithinGraceIsRejectedWhenSuccessorIsExpired() {
            RefreshToken replayed = activeToken();
            replayed.rotateTo(SUCCESSOR_ID);
            RefreshToken expiredSuccessor = RefreshToken.issue(USER_ID, OTHER_TOKEN_HASH, DEVICE_FINGERPRINT,
                    Instant.now().minusSeconds(1));
            when(refreshTokenCommandRepository.findByTokenHash(anyString())).thenReturn(Optional.of(replayed));
            when(refreshTokenCommandRepository.findById(SUCCESSOR_ID)).thenReturn(Optional.of(expiredSuccessor));

            assertThatThrownBy(() -> service.refresh(command(DEVICE_FINGERPRINT)))
                    .isInstanceOf(RefreshTokenInvalidException.class);
            verify(jwtIssuer, never()).issue(anyString(), anyMap(), any());
        }

        @Test
        void replayedTokenAfterGraceRevokesAllUserTokens() {
            RefreshToken replayed = activeToken();
            replayed.rotateTo(SUCCESSOR_ID);
            ReflectionTestUtils.setField(replayed, "revokedAt",
                    Instant.now().minus(PROPERTIES.getRotationGraceTtl()).minusSeconds(1));
            RefreshToken otherActive = activeToken();
            when(refreshTokenCommandRepository.findByTokenHash(anyString())).thenReturn(Optional.of(replayed));
            when(refreshTokenCommandRepository.findByUserId(USER_ID)).thenReturn(List.of(replayed, otherActive));
            when(refreshTokenCommandRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

            assertThatThrownBy(() -> service.refresh(command(DEVICE_FINGERPRINT)))
                    .isInstanceOf(RefreshTokenInvalidException.class);
            assertThat(otherActive.getRevokedAt()).isNotNull();
            verify(jwtIssuer, never()).issue(anyString(), anyMap(), any());
        }

        @Test
        void boundUserFailingStandingCheckIsDenied() {
            when(refreshTokenCommandRepository.findByTokenHash(anyString())).thenReturn(Optional.of(activeToken()));
            when(principalUserAuthLookup.findById(USER_ID)).thenReturn(boundPrincipal());
            when(clientStandingChecker.isActive(FINERACT_CLIENT_ID)).thenReturn(false);

            assertThatThrownBy(() -> service.refresh(command(DEVICE_FINGERPRINT)))
                    .isInstanceOf(AuthenticationKycRevokedException.class)
                    .hasFieldOrPropertyWithValue("code", AuthenticationKycRevokedException.CODE);
            verify(jwtIssuer, never()).issue(anyString(), anyMap(), any());
        }

        @Test
        void unknownTokenIsRejected() {
            when(refreshTokenCommandRepository.findByTokenHash(anyString())).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.refresh(command(DEVICE_FINGERPRINT)))
                    .isInstanceOf(RefreshTokenInvalidException.class);
        }

        @Test
        void revokedTokenIsRejected() {
            RefreshToken revoked = activeToken();
            revoked.revoke();
            when(refreshTokenCommandRepository.findByTokenHash(anyString())).thenReturn(Optional.of(revoked));

            assertThatThrownBy(() -> service.refresh(command(DEVICE_FINGERPRINT)))
                    .isInstanceOf(RefreshTokenInvalidException.class);
        }

        @Test
        void expiredTokenIsRejected() {
            RefreshToken expired = RefreshToken.issue(USER_ID, PRESENTED_TOKEN_HASH, DEVICE_FINGERPRINT,
                    Instant.now().minusSeconds(1));
            when(refreshTokenCommandRepository.findByTokenHash(anyString())).thenReturn(Optional.of(expired));

            assertThatThrownBy(() -> service.refresh(command(DEVICE_FINGERPRINT)))
                    .isInstanceOf(RefreshTokenInvalidException.class);
        }

        @Test
        void deviceFingerprintMismatchIsRejected() {
            when(refreshTokenCommandRepository.findByTokenHash(anyString())).thenReturn(Optional.of(activeToken()));

            assertThatThrownBy(() -> service.refresh(command(OTHER_DEVICE_FINGERPRINT)))
                    .isInstanceOf(RefreshTokenInvalidException.class);
        }
    }

    @Nested
    class Logout {

        private static final String ACCESS_TOKEN_ID = "access-token-jti";
        private static final Instant ACCESS_TOKEN_EXPIRES_AT = Instant.now().plusSeconds(900);

        @Test
        void knownTokenIsRevoked() {
            RefreshToken token = RefreshToken.issue(USER_ID, PRESENTED_TOKEN_HASH, DEVICE_FINGERPRINT,
                    Instant.now().plusSeconds(3600));
            when(refreshTokenCommandRepository.findByTokenHash(anyString())).thenReturn(Optional.of(token));
            when(refreshTokenCommandRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

            service.logout(LogoutCommand.builder().refreshToken(PRESENTED_REFRESH_TOKEN).build());

            assertThat(token.getRevokedAt()).isNotNull();
            verify(refreshTokenCommandRepository).save(token);
        }

        @Test
        void unknownTokenIsIgnored() {
            when(refreshTokenCommandRepository.findByTokenHash(anyString())).thenReturn(Optional.empty());

            service.logout(LogoutCommand.builder().refreshToken(PRESENTED_REFRESH_TOKEN).build());

            verify(refreshTokenCommandRepository, never()).save(any());
        }

        @Test
        void accessTokenIsDenylistedUntilItsExpiry() {
            when(refreshTokenCommandRepository.findByTokenHash(anyString())).thenReturn(Optional.empty());

            service.logout(LogoutCommand.builder()
                    .refreshToken(PRESENTED_REFRESH_TOKEN)
                    .accessTokenId(ACCESS_TOKEN_ID)
                    .accessTokenExpiresAt(ACCESS_TOKEN_EXPIRES_AT)
                    .build());

            verify(jwtDenylist).deny(ACCESS_TOKEN_ID, ACCESS_TOKEN_EXPIRES_AT);
        }

        @Test
        void accessTokenWithoutIdSkipsDenylist() {
            when(refreshTokenCommandRepository.findByTokenHash(anyString())).thenReturn(Optional.empty());

            service.logout(LogoutCommand.builder()
                    .refreshToken(PRESENTED_REFRESH_TOKEN)
                    .accessTokenExpiresAt(ACCESS_TOKEN_EXPIRES_AT)
                    .build());

            verify(jwtDenylist, never()).deny(anyString(), any());
        }

        @Test
        void missingRefreshTokenStillDenylistsAccessToken() {
            service.logout(LogoutCommand.builder()
                    .accessTokenId(ACCESS_TOKEN_ID)
                    .accessTokenExpiresAt(ACCESS_TOKEN_EXPIRES_AT)
                    .build());

            verify(jwtDenylist).deny(ACCESS_TOKEN_ID, ACCESS_TOKEN_EXPIRES_AT);
            verify(refreshTokenCommandRepository, never()).findByTokenHash(anyString());
        }
    }

    @Nested
    class RevokeAllSessions {

        @Test
        void revokesEveryRefreshTokenAndDenylistsSubject() {
            RefreshToken first = RefreshToken.issue(USER_ID, PRESENTED_TOKEN_HASH, DEVICE_FINGERPRINT,
                    Instant.now().plusSeconds(3600));
            RefreshToken second = RefreshToken.issue(USER_ID, OTHER_TOKEN_HASH, OTHER_DEVICE_FINGERPRINT,
                    Instant.now().plusSeconds(3600));
            when(refreshTokenCommandRepository.findByUserId(USER_ID)).thenReturn(List.of(first, second));
            when(refreshTokenCommandRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

            Instant before = Instant.now();
            service.revokeAllSessions(USER_ID, PUBLIC_ID);

            assertThat(first.getRevokedAt()).isNotNull();
            assertThat(second.getRevokedAt()).isNotNull();
            verify(refreshTokenCommandRepository).save(first);
            verify(refreshTokenCommandRepository).save(second);

            ArgumentCaptor<Instant> cutoff = ArgumentCaptor.forClass(Instant.class);
            verify(jwtDenylist).denyAllIssuedUpTo(eq(PUBLIC_ID.toString()), cutoff.capture());
            assertThat(cutoff.getValue()).isBetween(before, Instant.now());
        }

        @Test
        void userWithoutTokensStillDenylistsSubject() {
            when(refreshTokenCommandRepository.findByUserId(USER_ID)).thenReturn(List.of());

            service.revokeAllSessions(USER_ID, PUBLIC_ID);

            verify(refreshTokenCommandRepository, never()).save(any());
            verify(jwtDenylist).denyAllIssuedUpTo(eq(PUBLIC_ID.toString()), any(Instant.class));
        }
    }

    @Nested
    class RevokeAllSessionsAndReissue {

        private void stubSessionEstablishment() {
            when(principalUserAuthLookup.findById(USER_ID)).thenReturn(boundPrincipal());
            when(clientStandingChecker.isActive(FINERACT_CLIENT_ID)).thenReturn(true);
            when(jwtIssuer.issue(eq(PUBLIC_ID.toString()), anyMap(), eq(PROPERTIES.getAccessTokenTtl())))
                    .thenReturn(issuedJwt(REISSUED_ACCESS_TOKEN, PROPERTIES.getAccessTokenTtl()));
        }

        @Test
        void revokesEveryRefreshTokenBeforeReissuing() {
            RefreshToken first = RefreshToken.issue(USER_ID, PRESENTED_TOKEN_HASH, DEVICE_FINGERPRINT,
                    Instant.now().plusSeconds(3600));
            RefreshToken second = RefreshToken.issue(USER_ID, OTHER_TOKEN_HASH, OTHER_DEVICE_FINGERPRINT,
                    Instant.now().plusSeconds(3600));
            when(refreshTokenCommandRepository.findByUserId(USER_ID)).thenReturn(List.of(first, second));
            when(refreshTokenCommandRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
            stubSessionEstablishment();

            service.revokeAllSessionsAndReissue(USER_ID, PUBLIC_ID, DEVICE_FINGERPRINT);

            assertThat(first.getRevokedAt()).isNotNull();
            assertThat(second.getRevokedAt()).isNotNull();
            verify(refreshTokenCommandRepository).save(first);
            verify(refreshTokenCommandRepository).save(second);
        }

        @Test
        void denylistCutoffIsStrictlyBeforeTheCurrentSecond() {
            when(refreshTokenCommandRepository.findByUserId(USER_ID)).thenReturn(List.of());
            when(refreshTokenCommandRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
            stubSessionEstablishment();

            Instant before = Instant.now();
            service.revokeAllSessionsAndReissue(USER_ID, PUBLIC_ID, DEVICE_FINGERPRINT);

            ArgumentCaptor<Instant> cutoff = ArgumentCaptor.forClass(Instant.class);
            verify(jwtDenylist).denyAllIssuedUpTo(eq(PUBLIC_ID.toString()), cutoff.capture());
            assertThat(cutoff.getValue())
                    .isBefore(Instant.now().truncatedTo(ChronoUnit.SECONDS))
                    .isAfterOrEqualTo(before.truncatedTo(ChronoUnit.SECONDS).minusMillis(1));
        }

        @Test
        void establishesAndReturnsFreshDeviceBoundSession() {
            when(refreshTokenCommandRepository.findByUserId(USER_ID)).thenReturn(List.of());
            when(refreshTokenCommandRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
            stubSessionEstablishment();

            EstablishedSessionCommandData session =
                    service.revokeAllSessionsAndReissue(USER_ID, PUBLIC_ID, DEVICE_FINGERPRINT);

            assertThat(session.getAccessToken()).isEqualTo(REISSUED_ACCESS_TOKEN);
            assertThat(session.getRefreshToken()).isNotBlank();

            ArgumentCaptor<RefreshToken> saved = ArgumentCaptor.forClass(RefreshToken.class);
            verify(refreshTokenCommandRepository).save(saved.capture());
            assertThat(saved.getValue().getUserId()).isEqualTo(USER_ID);
            assertThat(saved.getValue().getDeviceFingerprint()).isEqualTo(DEVICE_FINGERPRINT);
        }
    }
}
