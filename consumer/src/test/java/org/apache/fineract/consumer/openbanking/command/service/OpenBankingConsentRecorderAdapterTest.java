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

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;

import java.util.UUID;
import org.apache.fineract.consumer.openbanking.command.exception.OpenBankingConsentCommandNotFoundException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class OpenBankingConsentRecorderAdapterTest {

    private static final UUID CONSENT_ID = UUID.fromString("3f2c8a1e-0000-4000-8000-000000000001");
    private static final UUID USER_ID = UUID.fromString("3f2c8a1e-0000-4000-8000-000000000002");

    @Mock
    private OpenBankingConsentCommandService commandService;

    @Test
    void authoriseTranslatesMissingConsentToIllegalState() {
        doThrow(new OpenBankingConsentCommandNotFoundException())
                .when(commandService).authorise(CONSENT_ID, USER_ID);

        assertThatThrownBy(() -> new OpenBankingConsentRecorderAdapter(commandService).authorise(CONSENT_ID, USER_ID))
                .isInstanceOf(IllegalStateException.class)
                .hasCauseInstanceOf(OpenBankingConsentCommandNotFoundException.class);
    }

    @Test
    void rejectTranslatesMissingConsentToIllegalState() {
        doThrow(new OpenBankingConsentCommandNotFoundException())
                .when(commandService).reject(CONSENT_ID, USER_ID);

        assertThatThrownBy(() -> new OpenBankingConsentRecorderAdapter(commandService).reject(CONSENT_ID, USER_ID))
                .isInstanceOf(IllegalStateException.class)
                .hasCauseInstanceOf(OpenBankingConsentCommandNotFoundException.class);
    }
}
