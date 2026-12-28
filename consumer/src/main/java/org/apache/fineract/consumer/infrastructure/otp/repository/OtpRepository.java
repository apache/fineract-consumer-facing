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

import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.consumer.infrastructure.otp.data.OtpConstants;
import org.apache.fineract.consumer.infrastructure.otp.data.OtpPurpose;
import org.apache.fineract.consumer.infrastructure.otp.data.OtpValidationOutcome;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Repository;
import org.springframework.util.Assert;

/**
 * The pending-code slots in Valkey.
 *
 * <p>Both keys are namespaced by {@link OtpPurpose}: one slot per user per purpose, so a code for
 * one flow neither satisfies nor destroys the code for another. Save and validate-and-consume run
 * as server-side Lua scripts so concurrent requests cannot replay a single-use code, exceed the
 * failed-attempt cap, or pollute a freshly issued code.
 */
@Repository
@RequiredArgsConstructor
public class OtpRepository {

    private static final String KEY_PREFIX = "otp:pending:";
    private static final String ATTEMPTS_KEY_PREFIX = "otp:attempts:";
    private static final String PUBLIC_ID_NULL = "publicId must not be null";
    private static final String TOKEN_HASH_NULL = "tokenHash must not be null";
    private static final String PURPOSE_NULL = "purpose must not be null";
    private static final String MAX_ATTEMPTS_POSITIVE = "maxAttempts must be positive";

    private static final long OUTCOME_MISSING = 0L;
    private static final long OUTCOME_VALID = 1L;
    private static final long OUTCOME_INVALID = 2L;
    private static final long OUTCOME_ATTEMPTS_EXCEEDED = 3L;

    private static final String SAVE_PENDING_OTP_LUA = """
            redis.call('DEL', KEYS[2])
            redis.call('SET', KEYS[1], ARGV[1], 'EX', tonumber(ARGV[2]))
            return 1
            """;

    private static final String VALIDATE_AND_CONSUME_LUA = """
            local stored = redis.call('GET', KEYS[1])
            if not stored then
                return 0
            end
            if stored == ARGV[1] then
                redis.call('DEL', KEYS[1], KEYS[2])
                return 1
            end
            local attempts = redis.call('INCR', KEYS[2])
            if attempts == 1 or redis.call('TTL', KEYS[2]) < 0 then
                local pendingTtl = redis.call('TTL', KEYS[1])
                local ttl = pendingTtl > 0 and pendingTtl or tonumber(ARGV[3])
                redis.call('EXPIRE', KEYS[2], ttl)
            end
            if attempts >= tonumber(ARGV[2]) then
                redis.call('DEL', KEYS[1], KEYS[2])
                return 3
            end
            return 2
            """;

    private static final RedisScript<Long> SAVE_PENDING_OTP_SCRIPT =
            RedisScript.of(SAVE_PENDING_OTP_LUA, Long.class);
    private static final RedisScript<Long> VALIDATE_AND_CONSUME_SCRIPT =
            RedisScript.of(VALIDATE_AND_CONSUME_LUA, Long.class);

    private final StringRedisTemplate redisTemplate;

    public void savePendingOtp(UUID publicId, OtpPurpose purpose, String tokenHash) {
        Assert.notNull(publicId, PUBLIC_ID_NULL);
        Assert.notNull(purpose, PURPOSE_NULL);
        Assert.notNull(tokenHash, TOKEN_HASH_NULL);
        redisTemplate.execute(
                SAVE_PENDING_OTP_SCRIPT,
                List.of(key(publicId, purpose), attemptsKey(publicId, purpose)),
                tokenHash,
                String.valueOf(OtpConstants.OTP_TTL_SECONDS));
    }

    public OtpValidationOutcome validateAndConsume(UUID publicId, OtpPurpose purpose, String submittedHash,
            int maxAttempts) {
        Assert.notNull(publicId, PUBLIC_ID_NULL);
        Assert.notNull(purpose, PURPOSE_NULL);
        Assert.notNull(submittedHash, TOKEN_HASH_NULL);
        Assert.isTrue(maxAttempts > 0, MAX_ATTEMPTS_POSITIVE);
        Long outcome = redisTemplate.execute(
                VALIDATE_AND_CONSUME_SCRIPT,
                List.of(key(publicId, purpose), attemptsKey(publicId, purpose)),
                submittedHash,
                String.valueOf(maxAttempts),
                String.valueOf(OtpConstants.OTP_TTL_SECONDS));
        if (outcome == null) {
            throw new IllegalStateException("Valkey OTP validation script returned null");
        }
        if (outcome == OUTCOME_VALID) {
            return OtpValidationOutcome.VALID;
        }
        if (outcome == OUTCOME_MISSING) {
            return OtpValidationOutcome.MISSING;
        }
        if (outcome == OUTCOME_INVALID) {
            return OtpValidationOutcome.INVALID;
        }
        if (outcome == OUTCOME_ATTEMPTS_EXCEEDED) {
            return OtpValidationOutcome.ATTEMPTS_EXCEEDED;
        }
        throw new IllegalStateException("Unexpected Valkey OTP validation outcome code: " + outcome);
    }

    private static String key(UUID publicId, OtpPurpose purpose) {
        return KEY_PREFIX + purpose.getKeySegment() + ':' + publicId;
    }

    private static String attemptsKey(UUID publicId, OtpPurpose purpose) {
        return ATTEMPTS_KEY_PREFIX + purpose.getKeySegment() + ':' + publicId;
    }
}
