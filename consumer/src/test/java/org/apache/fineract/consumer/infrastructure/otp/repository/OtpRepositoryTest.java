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

package org.apache.fineract.consumer.infrastructure.otp.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;
import org.apache.fineract.consumer.infrastructure.otp.data.OtpConstants;
import org.apache.fineract.consumer.infrastructure.otp.data.OtpPurpose;
import org.apache.fineract.consumer.infrastructure.otp.data.OtpValidationOutcome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

@ExtendWith(MockitoExtension.class)
class OtpRepositoryTest {

    private static final UUID PUBLIC_ID = UUID.fromString("3f2c8a1e-0000-4000-8000-000000000001");
    private static final OtpPurpose PURPOSE = OtpPurpose.TRANSFER;
    private static final String EXPECTED_KEY = "otp:pending:" + PURPOSE.getKeySegment() + ":" + PUBLIC_ID;
    private static final String EXPECTED_ATTEMPTS_KEY = "otp:attempts:" + PURPOSE.getKeySegment() + ":" + PUBLIC_ID;
    private static final String TOKEN_HASH = "a1b2c3d4e5f6";
    private static final String TTL_ARG = String.valueOf(OtpConstants.OTP_TTL_SECONDS);
    private static final String MAX_ATTEMPTS_ARG = String.valueOf(OtpConstants.MAX_OTP_VALIDATION_ATTEMPTS);

    @Mock
    private StringRedisTemplate redisTemplate;

    private OtpRepository repository;

    @BeforeEach
    void setUp() {
        repository = new OtpRepository(redisTemplate);
    }

    @Test
    @SuppressWarnings("unchecked")
    void saveAtomicallyClearsAttemptsAndWritesPendingKeyWithTtl() {
        repository.savePendingOtp(PUBLIC_ID, PURPOSE, TOKEN_HASH);

        ArgumentCaptor<RedisScript<Long>> scriptCaptor = ArgumentCaptor.forClass(RedisScript.class);
        verify(redisTemplate).execute(
                scriptCaptor.capture(),
                eq(List.of(EXPECTED_KEY, EXPECTED_ATTEMPTS_KEY)),
                eq(TOKEN_HASH),
                eq(TTL_ARG));
        assertThat(scriptCaptor.getValue().getScriptAsString())
                .contains("DEL", "KEYS[2]", "SET", "KEYS[1]", "EX");
    }

    @Test
    @SuppressWarnings("unchecked")
    void eachPurposeGetsItsOwnSlot() {
        repository.savePendingOtp(PUBLIC_ID, OtpPurpose.PASSWORD_RESET, TOKEN_HASH);

        // The same user, a different ceremony: a code minted for one must not be readable as the
        // code for the other, which is what a shared key would make it.
        String resetKey = "otp:pending:" + OtpPurpose.PASSWORD_RESET.getKeySegment() + ":" + PUBLIC_ID;
        String resetAttemptsKey = "otp:attempts:" + OtpPurpose.PASSWORD_RESET.getKeySegment() + ":" + PUBLIC_ID;
        assertThat(resetKey).isNotEqualTo(EXPECTED_KEY);
        verify(redisTemplate).execute(
                any(RedisScript.class),
                eq(List.of(resetKey, resetAttemptsKey)),
                eq(TOKEN_HASH),
                eq(TTL_ARG));
    }

    @Test
    void purposeKeySegmentsAreUniqueAndKeySafe() {
        // A duplicated or ':'-bearing segment would merge or straddle two ceremonies' slots.
        assertThat(java.util.Arrays.stream(OtpPurpose.values()).map(OtpPurpose::getKeySegment).distinct().count())
                .isEqualTo(OtpPurpose.values().length);
        assertThat(OtpPurpose.values()).allSatisfy(purpose ->
                assertThat(purpose.getKeySegment()).isNotBlank().doesNotContain(":"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void validateAndConsumeMapsValidOutcomeAndPassesExpectedKeysAndArgs() {
        when(redisTemplate.execute(
                any(RedisScript.class),
                eq(List.of(EXPECTED_KEY, EXPECTED_ATTEMPTS_KEY)),
                eq(TOKEN_HASH),
                eq(MAX_ATTEMPTS_ARG),
                eq(TTL_ARG)))
                .thenReturn(1L);

        OtpValidationOutcome outcome = repository.validateAndConsume(
                PUBLIC_ID, PURPOSE, TOKEN_HASH, OtpConstants.MAX_OTP_VALIDATION_ATTEMPTS);

        assertThat(outcome).isEqualTo(OtpValidationOutcome.VALID);
    }

    @Test
    @SuppressWarnings("unchecked")
    void validateAndConsumeMapsMissingInvalidAndAttemptsExceededOutcomes() {
        when(redisTemplate.execute(
                any(RedisScript.class),
                eq(List.of(EXPECTED_KEY, EXPECTED_ATTEMPTS_KEY)),
                eq(TOKEN_HASH),
                eq(MAX_ATTEMPTS_ARG),
                eq(TTL_ARG)))
                .thenReturn(0L, 2L, 3L);

        assertThat(repository.validateAndConsume(PUBLIC_ID, PURPOSE, TOKEN_HASH,
                OtpConstants.MAX_OTP_VALIDATION_ATTEMPTS)).isEqualTo(OtpValidationOutcome.MISSING);
        assertThat(repository.validateAndConsume(PUBLIC_ID, PURPOSE, TOKEN_HASH,
                OtpConstants.MAX_OTP_VALIDATION_ATTEMPTS)).isEqualTo(OtpValidationOutcome.INVALID);
        assertThat(repository.validateAndConsume(PUBLIC_ID, PURPOSE, TOKEN_HASH,
                OtpConstants.MAX_OTP_VALIDATION_ATTEMPTS)).isEqualTo(OtpValidationOutcome.ATTEMPTS_EXCEEDED);
    }

    @Test
    @SuppressWarnings("unchecked")
    void validateAndConsumeRejectsNullScriptOutcome() {
        when(redisTemplate.execute(
                any(RedisScript.class),
                eq(List.of(EXPECTED_KEY, EXPECTED_ATTEMPTS_KEY)),
                eq(TOKEN_HASH),
                eq(MAX_ATTEMPTS_ARG),
                eq(TTL_ARG)))
                .thenReturn(null);

        assertThatThrownBy(() -> repository.validateAndConsume(
                PUBLIC_ID, PURPOSE, TOKEN_HASH, OtpConstants.MAX_OTP_VALIDATION_ATTEMPTS))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void validateAndConsumeRejectsUnexpectedScriptOutcomeCode() {
        when(redisTemplate.execute(
                any(RedisScript.class),
                eq(List.of(EXPECTED_KEY, EXPECTED_ATTEMPTS_KEY)),
                eq(TOKEN_HASH),
                eq(MAX_ATTEMPTS_ARG),
                eq(TTL_ARG)))
                .thenReturn(99L);

        assertThatThrownBy(() -> repository.validateAndConsume(
                PUBLIC_ID, PURPOSE, TOKEN_HASH, OtpConstants.MAX_OTP_VALIDATION_ATTEMPTS))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void validateAndConsumeRejectsNonPositiveMaxAttempts() {
        assertThatThrownBy(() -> repository.validateAndConsume(PUBLIC_ID, PURPOSE, TOKEN_HASH, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
