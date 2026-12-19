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

package org.apache.fineract.consumer.openbanking.command.service;

import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.consumer.infrastructure.oauth2.service.OAuth2ConsentRecorderPort;
import org.apache.fineract.consumer.openbanking.command.exception.OpenBankingConsentCommandNotFoundException;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class OpenBankingConsentRecorderAdapter implements OAuth2ConsentRecorderPort {

    private final OpenBankingConsentCommandService openBankingConsentCommandService;

    @Override
    public void authorise(UUID consentId, UUID userId) {
        try {
            openBankingConsentCommandService.authorise(consentId, userId);
        } catch (OpenBankingConsentCommandNotFoundException e) {
            throw new IllegalStateException("consent not found", e);
        }
    }

    @Override
    public void reject(UUID consentId, UUID userId) {
        try {
            openBankingConsentCommandService.reject(consentId, userId);
        } catch (OpenBankingConsentCommandNotFoundException e) {
            throw new IllegalStateException("consent not found", e);
        }
    }
}
