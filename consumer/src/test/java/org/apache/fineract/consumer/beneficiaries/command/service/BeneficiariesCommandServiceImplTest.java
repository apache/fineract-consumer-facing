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

package org.apache.fineract.consumer.beneficiaries.command.service;

import static org.apache.fineract.consumer.testsupport.ExceptionSupplierAnswers.throwsCallerSuppliedException;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import feign.FeignException;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.apache.fineract.consumer.beneficiaries.command.data.BeneficiaryAccountType;
import org.apache.fineract.consumer.beneficiaries.command.data.BeneficiaryChallengeCommandData;
import org.apache.fineract.consumer.beneficiaries.command.data.BeneficiaryCommandData;
import org.apache.fineract.consumer.beneficiaries.command.data.BeneficiaryConstants;
import org.apache.fineract.consumer.beneficiaries.command.data.ConfirmAddBeneficiaryCommand;
import org.apache.fineract.consumer.beneficiaries.command.data.ConfirmUpdateBeneficiaryCommand;
import org.apache.fineract.consumer.beneficiaries.command.data.InitiateAddBeneficiaryCommand;
import org.apache.fineract.consumer.beneficiaries.command.data.InitiateUpdateBeneficiaryCommand;
import org.apache.fineract.consumer.beneficiaries.command.domain.Beneficiary;
import org.apache.fineract.consumer.beneficiaries.command.exception.BeneficiaryAccountInvalidException;
import org.apache.fineract.consumer.beneficiaries.command.exception.BeneficiaryDuplicateAccountException;
import org.apache.fineract.consumer.beneficiaries.command.exception.BeneficiaryDuplicateNameException;
import org.apache.fineract.consumer.beneficiaries.command.exception.BeneficiaryLimitBelowScheduledTransferException;
import org.apache.fineract.consumer.beneficiaries.command.exception.BeneficiaryNotFoundException;
import org.apache.fineract.consumer.beneficiaries.command.exception.BeneficiaryScheduledTransferActiveException;
import org.apache.fineract.consumer.beneficiaries.command.exception.BeneficiarySelfAccountException;
import org.apache.fineract.consumer.beneficiaries.command.exception.BeneficiaryStepUpInvalidException;
import org.apache.fineract.consumer.beneficiaries.command.exception.BeneficiaryUpstreamUnavailableException;
import org.apache.fineract.consumer.beneficiaries.command.repository.BeneficiaryCommandRepository;
import org.apache.fineract.consumer.infrastructure.access.data.ConsumerAction;
import org.apache.fineract.consumer.infrastructure.access.exception.AccessScopeInsufficientException;
import org.apache.fineract.consumer.infrastructure.access.service.AccessPolicyEvaluator;
import org.apache.fineract.consumer.infrastructure.fineractclient.data.FineractDepositTypes;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.EnumOptionData;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.GetClientsClientIdResponse;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.GetSearchResponse;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.SavingsAccountData;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.SavingsAccountStatusEnumData;
import org.apache.fineract.consumer.infrastructure.fineractclient.service.BeneficiariesFineractClient;
import org.apache.fineract.consumer.infrastructure.jwt.data.IssuedJwt;
import org.apache.fineract.consumer.infrastructure.otp.data.OtpConstants;
import org.apache.fineract.consumer.infrastructure.otp.data.OtpDestination;
import org.apache.fineract.consumer.infrastructure.otp.data.OtpPurpose;
import org.apache.fineract.consumer.infrastructure.otp.service.OtpService;
import org.apache.fineract.consumer.infrastructure.stepup.service.StepUpTokenService;
import org.apache.fineract.consumer.user.query.data.UserQueryData;
import org.apache.fineract.consumer.user.query.data.UserStatus;
import org.apache.fineract.consumer.user.query.service.UserQueryService;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.oauth2.jwt.Jwt;

@ExtendWith(MockitoExtension.class)
class BeneficiariesCommandServiceImplTest {

    private static final UUID PUBLIC_ID = UUID.fromString("3f2c8a1e-0000-4000-8000-000000000001");
    private static final UUID BENEFICIARY_PUBLIC_ID = UUID.fromString("3f2c8a1e-0000-4000-8000-000000000002");
    private static final Long USER_ID = 1L;
    private static final String EMAIL = "user@test.com";
    private static final String DEVICE_FINGERPRINT = "device-abc";
    private static final String STEP_UP_TOKEN = "step-up-token";
    private static final String OTP = "123456";
    private static final String ACTION_FINGERPRINT = "action-fingerprint";
    private static final String NAME = "Alice Savings";
    private static final String OLD_NAME = "Old Name";
    private static final String MASKED_EMAIL = "u***@test.com";
    private static final String OFFICE_NAME = "Head Office";
    private static final String OTHER_OFFICE_NAME = "Other Office";
    private static final String ACCOUNT_NUMBER = "000000123";
    private static final String OTHER_ACCOUNT_NUMBER = "999999999";
    private static final BigDecimal TRANSFER_LIMIT = new BigDecimal("500.00");
    private static final BigDecimal CURRENT_LIMIT = BigDecimal.TEN;
    private static final BigDecimal LOWER_LIMIT = new BigDecimal("5.00");
    private static final Long SAVINGS_ID = 66L;
    private static final Long CALLER_CLIENT_ID = 42L;
    private static final Long DEST_CLIENT_ID = 99L;
    private static final Long DEST_OFFICE_ID = 2L;
    private static final Long ACTIVE_STATUS_ID = 300L;
    private static final Long CLOSED_STATUS_ID = 600L;
    private static final Long FIXED_DEPOSIT_TYPE_ID = 200L;
    private static final Long RECURRING_DEPOSIT_TYPE_ID = 300L;
    private static final Long FIXED_DEPOSIT_ID = 67L;

    @Mock
    private AccessPolicyEvaluator accessPolicyEvaluator;

    @Mock
    private UserQueryService userQueryService;

    @Mock
    private OtpService otpService;

    @Mock
    private StepUpTokenService stepUpTokenService;

    @Mock
    private BeneficiaryCommandRepository beneficiaryCommandRepository;

    @Mock
    private BeneficiariesFineractClient beneficiariesFineractClient;

    @Mock
    private BeneficiaryScheduledTransferLookupPort scheduledTransferLookupPort;

    @InjectMocks
    private BeneficiariesCommandServiceImpl service;

    private static Jwt jwt() {
        return Jwt.withTokenValue("token")
                .header("alg", "none")
                .subject(PUBLIC_ID.toString())
                .build();
    }

    private static UserQueryData user() {
        return UserQueryData.builder()
                .id(USER_ID)
                .publicId(PUBLIC_ID)
                .fineractClientId(CALLER_CLIENT_ID)
                .email(EMAIL)
                .status(UserStatus.BOUND)
                .build();
    }

    private static InitiateAddBeneficiaryCommand initiateAddCommand() {
        return InitiateAddBeneficiaryCommand.builder()
                .name(NAME)
                .officeName(OFFICE_NAME)
                .accountNumber(ACCOUNT_NUMBER)
                .transferLimit(TRANSFER_LIMIT)
                .deviceFingerprint(DEVICE_FINGERPRINT)
                .build();
    }

    private static ConfirmAddBeneficiaryCommand confirmAddCommand() {
        return ConfirmAddBeneficiaryCommand.builder()
                .stepUpToken(STEP_UP_TOKEN)
                .otp(OTP)
                .name(NAME)
                .officeName(OFFICE_NAME)
                .accountNumber(ACCOUNT_NUMBER)
                .transferLimit(TRANSFER_LIMIT)
                .deviceFingerprint(DEVICE_FINGERPRINT)
                .build();
    }

    private static InitiateUpdateBeneficiaryCommand initiateUpdateCommand(String name) {
        return initiateUpdateCommand(name, TRANSFER_LIMIT);
    }

    private static InitiateUpdateBeneficiaryCommand initiateUpdateCommand(String name, BigDecimal transferLimit) {
        return InitiateUpdateBeneficiaryCommand.builder()
                .publicId(BENEFICIARY_PUBLIC_ID)
                .name(name)
                .transferLimit(transferLimit)
                .deviceFingerprint(DEVICE_FINGERPRINT)
                .build();
    }

    private static ConfirmUpdateBeneficiaryCommand confirmUpdateCommand(String name) {
        return confirmUpdateCommand(name, TRANSFER_LIMIT);
    }

    private static ConfirmUpdateBeneficiaryCommand confirmUpdateCommand(String name, BigDecimal transferLimit) {
        return ConfirmUpdateBeneficiaryCommand.builder()
                .stepUpToken(STEP_UP_TOKEN)
                .otp(OTP)
                .publicId(BENEFICIARY_PUBLIC_ID)
                .name(name)
                .transferLimit(transferLimit)
                .deviceFingerprint(DEVICE_FINGERPRINT)
                .build();
    }

    private static Beneficiary existingBeneficiary(String name) {
        return existingBeneficiary(name, CURRENT_LIMIT);
    }

    private static Beneficiary existingBeneficiary(String name, BigDecimal transferLimit) {
        return Beneficiary.register(BENEFICIARY_PUBLIC_ID, USER_ID, name, DEST_OFFICE_ID, DEST_CLIENT_ID,
                SAVINGS_ID, transferLimit);
    }

    private static SavingsAccountData savingsAccount(String accountNo, Long statusId) {
        return savingsAccount(accountNo, statusId, FineractDepositTypes.SAVINGS_DEPOSIT_TYPE_ID);
    }

    private static SavingsAccountData savingsAccount(String accountNo, Long statusId, Long depositTypeId) {
        SavingsAccountData account = new SavingsAccountData()
                .accountNo(accountNo)
                .clientId(DEST_CLIENT_ID)
                .status(new SavingsAccountStatusEnumData().id(statusId));
        if (depositTypeId != null) {
            account.depositType(new EnumOptionData().id(depositTypeId));
        }
        return account;
    }

    private static SavingsAccountData callerOwnedSavingsAccount() {
        return new SavingsAccountData()
                .accountNo(ACCOUNT_NUMBER)
                .clientId(CALLER_CLIENT_ID)
                .depositType(new EnumOptionData().id(FineractDepositTypes.SAVINGS_DEPOSIT_TYPE_ID))
                .status(new SavingsAccountStatusEnumData().id(ACTIVE_STATUS_ID));
    }

    private static GetClientsClientIdResponse destinationClient(String officeName) {
        return new GetClientsClientIdResponse().officeId(DEST_OFFICE_ID).officeName(officeName);
    }

    private static DataIntegrityViolationException uniqueViolation(String constraintName) {
        return new DataIntegrityViolationException(constraintName,
                new ConstraintViolationException(constraintName, new SQLException(), constraintName));
    }

    private void stubAddFingerprint() {
        when(stepUpTokenService.actionFingerprint(BeneficiaryConstants.ADD_ACTION_ID,
                NAME, OFFICE_NAME, ACCOUNT_NUMBER, TRANSFER_LIMIT))
                .thenReturn(ACTION_FINGERPRINT);
    }

    private void stubUpdateFingerprint(String name) {
        stubUpdateFingerprint(name, TRANSFER_LIMIT);
    }

    private void stubUpdateFingerprint(String name, Object transferLimitPart) {
        when(stepUpTokenService.actionFingerprint(BeneficiaryConstants.UPDATE_ACTION_ID,
                BENEFICIARY_PUBLIC_ID.toString(), name, transferLimitPart))
                .thenReturn(ACTION_FINGERPRINT);
    }

    private void stubIssuedToken(Instant expiresAt) {
        when(stepUpTokenService.issue(eq(PUBLIC_ID), eq(DEVICE_FINGERPRINT), eq(ACTION_FINGERPRINT), any()))
                .thenReturn(IssuedJwt.builder().tokenValue(STEP_UP_TOKEN).expiresAt(expiresAt).build());
    }

    private void stubSavingsResolution() {
        when(beneficiariesFineractClient.searchData(ACCOUNT_NUMBER, BeneficiaryConstants.SAVINGS_SEARCH_RESOURCE, true))
                .thenReturn(List.of(new GetSearchResponse().entityId(SAVINGS_ID)));
        when(beneficiariesFineractClient.retrieveSavingsAccount(SAVINGS_ID, null, null, null))
                .thenReturn(savingsAccount(ACCOUNT_NUMBER, ACTIVE_STATUS_ID));
        when(beneficiariesFineractClient.retrieveOneClient(DEST_CLIENT_ID, false))
                .thenReturn(destinationClient(OFFICE_NAME));
    }

    private void stubCallerOwnedSavingsResolution() {
        when(beneficiariesFineractClient.searchData(ACCOUNT_NUMBER, BeneficiaryConstants.SAVINGS_SEARCH_RESOURCE, true))
                .thenReturn(List.of(new GetSearchResponse().entityId(SAVINGS_ID)));
        when(beneficiariesFineractClient.retrieveSavingsAccount(SAVINGS_ID, null, null, null))
                .thenReturn(callerOwnedSavingsAccount());
        when(beneficiariesFineractClient.retrieveOneClient(CALLER_CLIENT_ID, false))
                .thenReturn(destinationClient(OFFICE_NAME));
    }

    private void stubValidConfirmAdd() {
        stubAddFingerprint();
        when(stepUpTokenService.verify(STEP_UP_TOKEN, PUBLIC_ID, DEVICE_FINGERPRINT, ACTION_FINGERPRINT))
                .thenReturn(true);
        when(userQueryService.findByPublicId(PUBLIC_ID)).thenReturn(user());
        when(beneficiaryCommandRepository.existsByUserIdAndNameIgnoreCaseAndActiveTrue(USER_ID, NAME))
                .thenReturn(false);
        stubSavingsResolution();
    }

    @Test
    void initiateAddSendsOtpIssuesTokenAndMasksEmail() {
        Instant expiresAt = Instant.now().plusSeconds(300);
        when(userQueryService.findByPublicId(PUBLIC_ID)).thenReturn(user());
        when(beneficiaryCommandRepository.existsByUserIdAndNameIgnoreCaseAndActiveTrue(USER_ID, NAME))
                .thenReturn(false);
        stubSavingsResolution();
        stubAddFingerprint();
        stubIssuedToken(expiresAt);

        BeneficiaryChallengeCommandData result = service.initiateAdd(jwt(), initiateAddCommand());

        assertThat(result.getStepUpToken()).isEqualTo(STEP_UP_TOKEN);
        assertThat(result.getExpiresAt()).isEqualTo(expiresAt);
        assertThat(result.getSentTo()).isEqualTo(MASKED_EMAIL);

        ArgumentCaptor<OtpDestination> destination = ArgumentCaptor.forClass(OtpDestination.class);
        verify(otpService).createOtp(eq(PUBLIC_ID), eq(OtpPurpose.BENEFICIARY), destination.capture());
        assertThat(destination.getValue().getDeliveryMethod()).isEqualTo(OtpConstants.EMAIL_DELIVERY_METHOD_NAME);
        assertThat(destination.getValue().getTarget()).isEqualTo(EMAIL);
    }

    @Test
    void initiateAddRejectsDuplicateName() {
        when(userQueryService.findByPublicId(PUBLIC_ID)).thenReturn(user());
        when(beneficiaryCommandRepository.existsByUserIdAndNameIgnoreCaseAndActiveTrue(USER_ID, NAME))
                .thenReturn(true);

        assertThatThrownBy(() -> service.initiateAdd(jwt(), initiateAddCommand()))
                .isInstanceOf(BeneficiaryDuplicateNameException.class)
                .hasFieldOrPropertyWithValue("code", BeneficiaryDuplicateNameException.CODE);

        verify(otpService, never()).createOtp(any(), any(), any());
    }

    @Test
    void initiateAddRejectsDuplicateAccount() {
        when(userQueryService.findByPublicId(PUBLIC_ID)).thenReturn(user());
        when(beneficiaryCommandRepository.existsByUserIdAndNameIgnoreCaseAndActiveTrue(USER_ID, NAME))
                .thenReturn(false);
        stubSavingsResolution();
        when(beneficiaryCommandRepository.existsByUserIdAndFineractAccountIdAndActiveTrue(USER_ID, SAVINGS_ID))
                .thenReturn(true);

        assertThatThrownBy(() -> service.initiateAdd(jwt(), initiateAddCommand()))
                .isInstanceOf(BeneficiaryDuplicateAccountException.class)
                .hasFieldOrPropertyWithValue("code", BeneficiaryDuplicateAccountException.CODE);

        verify(otpService, never()).createOtp(any(), any(), any());
    }

    @Test
    void initiateAddRejectsUnresolvableAccount() {
        when(userQueryService.findByPublicId(PUBLIC_ID)).thenReturn(user());
        when(beneficiaryCommandRepository.existsByUserIdAndNameIgnoreCaseAndActiveTrue(USER_ID, NAME))
                .thenReturn(false);
        when(beneficiariesFineractClient.searchData(ACCOUNT_NUMBER, BeneficiaryConstants.SAVINGS_SEARCH_RESOURCE, true))
                .thenReturn(List.of());

        assertThatThrownBy(() -> service.initiateAdd(jwt(), initiateAddCommand()))
                .isInstanceOf(BeneficiaryAccountInvalidException.class)
                .hasFieldOrPropertyWithValue("code", BeneficiaryAccountInvalidException.CODE);

        verify(otpService, never()).createOtp(any(), any(), any());
    }

    @Test
    void initiateAddRejectsClosedAccount() {
        when(userQueryService.findByPublicId(PUBLIC_ID)).thenReturn(user());
        when(beneficiaryCommandRepository.existsByUserIdAndNameIgnoreCaseAndActiveTrue(USER_ID, NAME))
                .thenReturn(false);
        when(beneficiariesFineractClient.searchData(ACCOUNT_NUMBER, BeneficiaryConstants.SAVINGS_SEARCH_RESOURCE, true))
                .thenReturn(List.of(new GetSearchResponse().entityId(SAVINGS_ID)));
        when(beneficiariesFineractClient.retrieveSavingsAccount(SAVINGS_ID, null, null, null))
                .thenReturn(savingsAccount(ACCOUNT_NUMBER, CLOSED_STATUS_ID));

        assertThatThrownBy(() -> service.initiateAdd(jwt(), initiateAddCommand()))
                .isInstanceOf(BeneficiaryAccountInvalidException.class);

        verify(otpService, never()).createOtp(any(), any(), any());
    }

    @Test
    void initiateAddRejectsFixedDepositAccount() {
        when(userQueryService.findByPublicId(PUBLIC_ID)).thenReturn(user());
        when(beneficiaryCommandRepository.existsByUserIdAndNameIgnoreCaseAndActiveTrue(USER_ID, NAME))
                .thenReturn(false);
        when(beneficiariesFineractClient.searchData(ACCOUNT_NUMBER, BeneficiaryConstants.SAVINGS_SEARCH_RESOURCE, true))
                .thenReturn(List.of(new GetSearchResponse().entityId(SAVINGS_ID)));
        when(beneficiariesFineractClient.retrieveSavingsAccount(SAVINGS_ID, null, null, null))
                .thenReturn(savingsAccount(ACCOUNT_NUMBER, ACTIVE_STATUS_ID, FIXED_DEPOSIT_TYPE_ID));

        assertThatThrownBy(() -> service.initiateAdd(jwt(), initiateAddCommand()))
                .isInstanceOf(BeneficiaryAccountInvalidException.class)
                .hasFieldOrPropertyWithValue("code", BeneficiaryAccountInvalidException.CODE);

        verify(beneficiariesFineractClient, never()).retrieveOneClient(anyLong(), eq(false));
        verify(otpService, never()).createOtp(any(), any(), any());
    }

    @Test
    void initiateAddRejectsRecurringDepositAccount() {
        when(userQueryService.findByPublicId(PUBLIC_ID)).thenReturn(user());
        when(beneficiaryCommandRepository.existsByUserIdAndNameIgnoreCaseAndActiveTrue(USER_ID, NAME))
                .thenReturn(false);
        when(beneficiariesFineractClient.searchData(ACCOUNT_NUMBER, BeneficiaryConstants.SAVINGS_SEARCH_RESOURCE, true))
                .thenReturn(List.of(new GetSearchResponse().entityId(SAVINGS_ID)));
        when(beneficiariesFineractClient.retrieveSavingsAccount(SAVINGS_ID, null, null, null))
                .thenReturn(savingsAccount(ACCOUNT_NUMBER, ACTIVE_STATUS_ID, RECURRING_DEPOSIT_TYPE_ID));

        assertThatThrownBy(() -> service.initiateAdd(jwt(), initiateAddCommand()))
                .isInstanceOf(BeneficiaryAccountInvalidException.class)
                .hasFieldOrPropertyWithValue("code", BeneficiaryAccountInvalidException.CODE);

        verify(beneficiariesFineractClient, never()).retrieveOneClient(anyLong(), eq(false));
        verify(otpService, never()).createOtp(any(), any(), any());
    }

    @Test
    void initiateAddRejectsAccountWithMissingDepositType() {
        when(userQueryService.findByPublicId(PUBLIC_ID)).thenReturn(user());
        when(beneficiaryCommandRepository.existsByUserIdAndNameIgnoreCaseAndActiveTrue(USER_ID, NAME))
                .thenReturn(false);
        when(beneficiariesFineractClient.searchData(ACCOUNT_NUMBER, BeneficiaryConstants.SAVINGS_SEARCH_RESOURCE, true))
                .thenReturn(List.of(new GetSearchResponse().entityId(SAVINGS_ID)));
        when(beneficiariesFineractClient.retrieveSavingsAccount(SAVINGS_ID, null, null, null))
                .thenReturn(savingsAccount(ACCOUNT_NUMBER, ACTIVE_STATUS_ID, null));

        assertThatThrownBy(() -> service.initiateAdd(jwt(), initiateAddCommand()))
                .isInstanceOf(BeneficiaryAccountInvalidException.class)
                .hasFieldOrPropertyWithValue("code", BeneficiaryAccountInvalidException.CODE);

        verify(beneficiariesFineractClient, never()).retrieveOneClient(anyLong(), eq(false));
        verify(otpService, never()).createOtp(any(), any(), any());
    }

    @Test
    void initiateAddSkipsFixedDepositSearchHitAndResolvesPlainSavings() {
        Instant expiresAt = Instant.now().plusSeconds(300);
        when(userQueryService.findByPublicId(PUBLIC_ID)).thenReturn(user());
        when(beneficiaryCommandRepository.existsByUserIdAndNameIgnoreCaseAndActiveTrue(USER_ID, NAME))
                .thenReturn(false);
        when(beneficiariesFineractClient.searchData(ACCOUNT_NUMBER, BeneficiaryConstants.SAVINGS_SEARCH_RESOURCE, true))
                .thenReturn(List.of(
                        new GetSearchResponse().entityId(FIXED_DEPOSIT_ID),
                        new GetSearchResponse().entityId(SAVINGS_ID)));
        when(beneficiariesFineractClient.retrieveSavingsAccount(FIXED_DEPOSIT_ID, null, null, null))
                .thenReturn(savingsAccount(ACCOUNT_NUMBER, ACTIVE_STATUS_ID, FIXED_DEPOSIT_TYPE_ID));
        when(beneficiariesFineractClient.retrieveSavingsAccount(SAVINGS_ID, null, null, null))
                .thenReturn(savingsAccount(ACCOUNT_NUMBER, ACTIVE_STATUS_ID));
        when(beneficiariesFineractClient.retrieveOneClient(DEST_CLIENT_ID, false))
                .thenReturn(destinationClient(OFFICE_NAME));
        stubAddFingerprint();
        stubIssuedToken(expiresAt);

        BeneficiaryChallengeCommandData result = service.initiateAdd(jwt(), initiateAddCommand());

        assertThat(result.getStepUpToken()).isEqualTo(STEP_UP_TOKEN);
        verify(otpService).createOtp(eq(PUBLIC_ID), eq(OtpPurpose.BENEFICIARY), any());
    }

    @Test
    void initiateAddRejectsOfficeNameMismatch() {
        when(userQueryService.findByPublicId(PUBLIC_ID)).thenReturn(user());
        when(beneficiaryCommandRepository.existsByUserIdAndNameIgnoreCaseAndActiveTrue(USER_ID, NAME))
                .thenReturn(false);
        when(beneficiariesFineractClient.searchData(ACCOUNT_NUMBER, BeneficiaryConstants.SAVINGS_SEARCH_RESOURCE, true))
                .thenReturn(List.of(new GetSearchResponse().entityId(SAVINGS_ID)));
        when(beneficiariesFineractClient.retrieveSavingsAccount(SAVINGS_ID, null, null, null))
                .thenReturn(savingsAccount(ACCOUNT_NUMBER, ACTIVE_STATUS_ID));
        when(beneficiariesFineractClient.retrieveOneClient(DEST_CLIENT_ID, false))
                .thenReturn(destinationClient(OTHER_OFFICE_NAME));

        assertThatThrownBy(() -> service.initiateAdd(jwt(), initiateAddCommand()))
                .isInstanceOf(BeneficiaryAccountInvalidException.class);

        verify(otpService, never()).createOtp(any(), any(), any());
    }

    @Test
    void initiateAddRejectsCallersOwnAccount() {
        when(userQueryService.findByPublicId(PUBLIC_ID)).thenReturn(user());
        when(beneficiaryCommandRepository.existsByUserIdAndNameIgnoreCaseAndActiveTrue(USER_ID, NAME))
                .thenReturn(false);
        stubCallerOwnedSavingsResolution();

        assertThatThrownBy(() -> service.initiateAdd(jwt(), initiateAddCommand()))
                .isInstanceOf(BeneficiarySelfAccountException.class)
                .hasFieldOrPropertyWithValue("code", BeneficiarySelfAccountException.CODE);

        verify(otpService, never()).createOtp(any(), any(), any());
    }

    @Test
    void initiateAddMapsFeignNotFoundToAccountInvalid() {
        when(userQueryService.findByPublicId(PUBLIC_ID)).thenReturn(user());
        when(beneficiaryCommandRepository.existsByUserIdAndNameIgnoreCaseAndActiveTrue(USER_ID, NAME))
                .thenReturn(false);
        when(beneficiariesFineractClient.searchData(ACCOUNT_NUMBER, BeneficiaryConstants.SAVINGS_SEARCH_RESOURCE, true))
                .thenThrow(mock(FeignException.NotFound.class));

        assertThatThrownBy(() -> service.initiateAdd(jwt(), initiateAddCommand()))
                .isInstanceOf(BeneficiaryAccountInvalidException.class);
    }

    @Test
    void initiateAddMapsOtherFeignFailureToUpstreamUnavailable() {
        when(userQueryService.findByPublicId(PUBLIC_ID)).thenReturn(user());
        when(beneficiaryCommandRepository.existsByUserIdAndNameIgnoreCaseAndActiveTrue(USER_ID, NAME))
                .thenReturn(false);
        when(beneficiariesFineractClient.searchData(ACCOUNT_NUMBER, BeneficiaryConstants.SAVINGS_SEARCH_RESOURCE, true))
                .thenThrow(mock(FeignException.InternalServerError.class));

        assertThatThrownBy(() -> service.initiateAdd(jwt(), initiateAddCommand()))
                .isInstanceOf(BeneficiaryUpstreamUnavailableException.class)
                .hasFieldOrPropertyWithValue("code", BeneficiaryUpstreamUnavailableException.CODE);
    }

    @Test
    void confirmAddPersistsBeneficiary() {
        stubValidConfirmAdd();

        BeneficiaryCommandData result = service.confirmAdd(jwt(), confirmAddCommand());

        ArgumentCaptor<Beneficiary> saved = ArgumentCaptor.forClass(Beneficiary.class);
        verify(beneficiaryCommandRepository).saveAndFlush(saved.capture());
        Beneficiary beneficiary = saved.getValue();
        assertThat(beneficiary.getUserId()).isEqualTo(USER_ID);
        assertThat(beneficiary.getName()).isEqualTo(NAME);
        assertThat(beneficiary.getFineractOfficeId()).isEqualTo(DEST_OFFICE_ID);
        assertThat(beneficiary.getFineractClientId()).isEqualTo(DEST_CLIENT_ID);
        assertThat(beneficiary.getFineractAccountId()).isEqualTo(SAVINGS_ID);
        assertThat(beneficiary.getAccountType()).isEqualTo(BeneficiaryAccountType.SAVINGS);
        assertThat(beneficiary.getTransferLimit()).isEqualTo(TRANSFER_LIMIT);
        assertThat(beneficiary.isActive()).isTrue();

        assertThat(result.getPublicId()).isEqualTo(beneficiary.getPublicId());
        assertThat(result.getName()).isEqualTo(NAME);
        assertThat(result.getTransferLimit()).isEqualTo(TRANSFER_LIMIT);
    }

    @Test
    void confirmAddRejectsInvalidStepUp() {
        stubAddFingerprint();
        when(stepUpTokenService.verify(STEP_UP_TOKEN, PUBLIC_ID, DEVICE_FINGERPRINT, ACTION_FINGERPRINT))
                .thenReturn(false);

        assertThatThrownBy(() -> service.confirmAdd(jwt(), confirmAddCommand()))
                .isInstanceOf(BeneficiaryStepUpInvalidException.class)
                .hasFieldOrPropertyWithValue("code", BeneficiaryStepUpInvalidException.CODE);

        verify(beneficiaryCommandRepository, never()).saveAndFlush(any());
    }

    @Test
    void confirmAddRejectsInvalidOtp() {
        stubAddFingerprint();
        when(stepUpTokenService.verify(STEP_UP_TOKEN, PUBLIC_ID, DEVICE_FINGERPRINT, ACTION_FINGERPRINT))
                .thenReturn(true);
        doAnswer(throwsCallerSuppliedException(3))
                .when(otpService).validateOtp(eq(PUBLIC_ID), eq(OtpPurpose.BENEFICIARY), eq(OTP), any());

        assertThatThrownBy(() -> service.confirmAdd(jwt(), confirmAddCommand()))
                .isInstanceOf(BeneficiaryStepUpInvalidException.class)
                .hasFieldOrPropertyWithValue("code", BeneficiaryStepUpInvalidException.CODE);

        verify(beneficiaryCommandRepository, never()).saveAndFlush(any());
    }

    @Test
    void confirmAddSkipsSearchHitWhoseAccountNumberDiffers() {
        stubAddFingerprint();
        when(stepUpTokenService.verify(STEP_UP_TOKEN, PUBLIC_ID, DEVICE_FINGERPRINT, ACTION_FINGERPRINT))
                .thenReturn(true);
        when(userQueryService.findByPublicId(PUBLIC_ID)).thenReturn(user());
        when(beneficiaryCommandRepository.existsByUserIdAndNameIgnoreCaseAndActiveTrue(USER_ID, NAME))
                .thenReturn(false);
        when(beneficiariesFineractClient.searchData(ACCOUNT_NUMBER, BeneficiaryConstants.SAVINGS_SEARCH_RESOURCE, true))
                .thenReturn(List.of(new GetSearchResponse().entityId(SAVINGS_ID)));
        when(beneficiariesFineractClient.retrieveSavingsAccount(SAVINGS_ID, null, null, null))
                .thenReturn(savingsAccount(OTHER_ACCOUNT_NUMBER, ACTIVE_STATUS_ID));

        assertThatThrownBy(() -> service.confirmAdd(jwt(), confirmAddCommand()))
                .isInstanceOf(BeneficiaryAccountInvalidException.class);

        verify(beneficiaryCommandRepository, never()).saveAndFlush(any());
    }

    @Test
    void confirmAddRejectsFixedDepositAccount() {
        stubAddFingerprint();
        when(stepUpTokenService.verify(STEP_UP_TOKEN, PUBLIC_ID, DEVICE_FINGERPRINT, ACTION_FINGERPRINT))
                .thenReturn(true);
        when(userQueryService.findByPublicId(PUBLIC_ID)).thenReturn(user());
        when(beneficiaryCommandRepository.existsByUserIdAndNameIgnoreCaseAndActiveTrue(USER_ID, NAME))
                .thenReturn(false);
        when(beneficiariesFineractClient.searchData(ACCOUNT_NUMBER, BeneficiaryConstants.SAVINGS_SEARCH_RESOURCE, true))
                .thenReturn(List.of(new GetSearchResponse().entityId(SAVINGS_ID)));
        when(beneficiariesFineractClient.retrieveSavingsAccount(SAVINGS_ID, null, null, null))
                .thenReturn(savingsAccount(ACCOUNT_NUMBER, ACTIVE_STATUS_ID, FIXED_DEPOSIT_TYPE_ID));

        assertThatThrownBy(() -> service.confirmAdd(jwt(), confirmAddCommand()))
                .isInstanceOf(BeneficiaryAccountInvalidException.class)
                .hasFieldOrPropertyWithValue("code", BeneficiaryAccountInvalidException.CODE);

        verify(beneficiaryCommandRepository, never()).saveAndFlush(any());
    }

    @Test
    void confirmAddRejectsCallersOwnAccount() {
        stubAddFingerprint();
        when(stepUpTokenService.verify(STEP_UP_TOKEN, PUBLIC_ID, DEVICE_FINGERPRINT, ACTION_FINGERPRINT))
                .thenReturn(true);
        when(userQueryService.findByPublicId(PUBLIC_ID)).thenReturn(user());
        when(beneficiaryCommandRepository.existsByUserIdAndNameIgnoreCaseAndActiveTrue(USER_ID, NAME))
                .thenReturn(false);
        stubCallerOwnedSavingsResolution();

        assertThatThrownBy(() -> service.confirmAdd(jwt(), confirmAddCommand()))
                .isInstanceOf(BeneficiarySelfAccountException.class)
                .hasFieldOrPropertyWithValue("code", BeneficiarySelfAccountException.CODE);

        verify(beneficiaryCommandRepository, never()).saveAndFlush(any());
    }

    @Test
    void confirmAddRejectsDuplicateAccount() {
        stubValidConfirmAdd();
        when(beneficiaryCommandRepository.existsByUserIdAndFineractAccountIdAndActiveTrue(USER_ID, SAVINGS_ID))
                .thenReturn(true);

        assertThatThrownBy(() -> service.confirmAdd(jwt(), confirmAddCommand()))
                .isInstanceOf(BeneficiaryDuplicateAccountException.class)
                .hasFieldOrPropertyWithValue("code", BeneficiaryDuplicateAccountException.CODE);

        verify(beneficiaryCommandRepository, never()).saveAndFlush(any());
    }

    @Test
    void confirmAddMapsNameConstraintViolationToDuplicateName() {
        stubValidConfirmAdd();
        when(beneficiaryCommandRepository.saveAndFlush(any()))
                .thenThrow(uniqueViolation(BeneficiariesCommandServiceImpl.NAME_UNIQUE_CONSTRAINT));

        assertThatThrownBy(() -> service.confirmAdd(jwt(), confirmAddCommand()))
                .isInstanceOf(BeneficiaryDuplicateNameException.class);
    }

    @Test
    void confirmAddMapsAccountConstraintViolationToDuplicateAccount() {
        stubValidConfirmAdd();
        when(beneficiaryCommandRepository.saveAndFlush(any()))
                .thenThrow(uniqueViolation(BeneficiariesCommandServiceImpl.ACCOUNT_UNIQUE_CONSTRAINT));

        assertThatThrownBy(() -> service.confirmAdd(jwt(), confirmAddCommand()))
                .isInstanceOf(BeneficiaryDuplicateAccountException.class);
    }

    @Test
    void confirmAddRethrowsUnrecognisedIntegrityViolation() {
        stubValidConfirmAdd();
        DataIntegrityViolationException violation = uniqueViolation("beneficiaries_public_id_key");
        when(beneficiaryCommandRepository.saveAndFlush(any())).thenThrow(violation);

        assertThatThrownBy(() -> service.confirmAdd(jwt(), confirmAddCommand()))
                .isSameAs(violation);
    }

    @Test
    void initiateUpdateSendsOtpAndIssuesToken() {
        Instant expiresAt = Instant.now().plusSeconds(300);
        when(userQueryService.findByPublicId(PUBLIC_ID)).thenReturn(user());
        when(beneficiaryCommandRepository.findByPublicIdAndUserIdAndActiveTrue(BENEFICIARY_PUBLIC_ID, USER_ID))
                .thenReturn(Optional.of(existingBeneficiary(OLD_NAME)));
        when(beneficiaryCommandRepository.existsByUserIdAndNameIgnoreCaseAndActiveTrue(USER_ID, NAME))
                .thenReturn(false);
        stubUpdateFingerprint(NAME);
        stubIssuedToken(expiresAt);

        BeneficiaryChallengeCommandData result = service.initiateUpdate(jwt(), initiateUpdateCommand(NAME));

        assertThat(result.getStepUpToken()).isEqualTo(STEP_UP_TOKEN);
        assertThat(result.getExpiresAt()).isEqualTo(expiresAt);
        assertThat(result.getSentTo()).isEqualTo(MASKED_EMAIL);
        verify(otpService).createOtp(eq(PUBLIC_ID), eq(OtpPurpose.BENEFICIARY), any());
    }

    @Test
    void initiateUpdateRejectsUnknownBeneficiary() {
        when(userQueryService.findByPublicId(PUBLIC_ID)).thenReturn(user());
        when(beneficiaryCommandRepository.findByPublicIdAndUserIdAndActiveTrue(BENEFICIARY_PUBLIC_ID, USER_ID))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.initiateUpdate(jwt(), initiateUpdateCommand(NAME)))
                .isInstanceOf(BeneficiaryNotFoundException.class)
                .hasFieldOrPropertyWithValue("code", BeneficiaryNotFoundException.CODE);

        verify(otpService, never()).createOtp(any(), any(), any());
    }

    @Test
    void initiateUpdateRejectsDuplicateName() {
        when(userQueryService.findByPublicId(PUBLIC_ID)).thenReturn(user());
        when(beneficiaryCommandRepository.findByPublicIdAndUserIdAndActiveTrue(BENEFICIARY_PUBLIC_ID, USER_ID))
                .thenReturn(Optional.of(existingBeneficiary(OLD_NAME)));
        when(beneficiaryCommandRepository.existsByUserIdAndNameIgnoreCaseAndActiveTrue(USER_ID, NAME))
                .thenReturn(true);

        assertThatThrownBy(() -> service.initiateUpdate(jwt(), initiateUpdateCommand(NAME)))
                .isInstanceOf(BeneficiaryDuplicateNameException.class);

        verify(otpService, never()).createOtp(any(), any(), any());
    }

    @Test
    void initiateUpdateAllowsCaseOnlyRename() {
        Instant expiresAt = Instant.now().plusSeconds(300);
        String renamed = NAME.toUpperCase(java.util.Locale.ROOT);
        when(userQueryService.findByPublicId(PUBLIC_ID)).thenReturn(user());
        when(beneficiaryCommandRepository.findByPublicIdAndUserIdAndActiveTrue(BENEFICIARY_PUBLIC_ID, USER_ID))
                .thenReturn(Optional.of(existingBeneficiary(NAME)));
        stubUpdateFingerprint(renamed);
        stubIssuedToken(expiresAt);

        service.initiateUpdate(jwt(), initiateUpdateCommand(renamed));

        verify(beneficiaryCommandRepository, never())
                .existsByUserIdAndNameIgnoreCaseAndActiveTrue(anyLong(), anyString());
        verify(otpService).createOtp(eq(PUBLIC_ID), eq(OtpPurpose.BENEFICIARY), any());
    }

    @Test
    void confirmUpdateUpdatesBeneficiary() {
        stubUpdateFingerprint(NAME);
        when(stepUpTokenService.verify(STEP_UP_TOKEN, PUBLIC_ID, DEVICE_FINGERPRINT, ACTION_FINGERPRINT))
                .thenReturn(true);
        when(userQueryService.findByPublicId(PUBLIC_ID)).thenReturn(user());
        Beneficiary beneficiary = existingBeneficiary(OLD_NAME);
        when(beneficiaryCommandRepository.findLockedByPublicIdAndUserIdAndActiveTrue(BENEFICIARY_PUBLIC_ID, USER_ID))
                .thenReturn(Optional.of(beneficiary));
        when(beneficiaryCommandRepository.existsByUserIdAndNameIgnoreCaseAndActiveTrue(USER_ID, NAME))
                .thenReturn(false);

        BeneficiaryCommandData result = service.confirmUpdate(jwt(), confirmUpdateCommand(NAME));

        verify(beneficiaryCommandRepository).saveAndFlush(beneficiary);
        assertThat(beneficiary.getName()).isEqualTo(NAME);
        assertThat(beneficiary.getTransferLimit()).isEqualTo(TRANSFER_LIMIT);
        assertThat(result.getPublicId()).isEqualTo(BENEFICIARY_PUBLIC_ID);
        assertThat(result.getName()).isEqualTo(NAME);
        assertThat(result.getTransferLimit()).isEqualTo(TRANSFER_LIMIT);
    }

    @Test
    void confirmUpdateRejectsInvalidStepUp() {
        stubUpdateFingerprint(NAME);
        when(stepUpTokenService.verify(STEP_UP_TOKEN, PUBLIC_ID, DEVICE_FINGERPRINT, ACTION_FINGERPRINT))
                .thenReturn(false);

        assertThatThrownBy(() -> service.confirmUpdate(jwt(), confirmUpdateCommand(NAME)))
                .isInstanceOf(BeneficiaryStepUpInvalidException.class);

        verify(beneficiaryCommandRepository, never()).saveAndFlush(any());
    }

    @Test
    void deleteDeactivatesBeneficiary() {
        when(userQueryService.findByPublicId(PUBLIC_ID)).thenReturn(user());
        Beneficiary beneficiary = existingBeneficiary(NAME);
        when(beneficiaryCommandRepository.findLockedByPublicIdAndUserIdAndActiveTrue(BENEFICIARY_PUBLIC_ID, USER_ID))
                .thenReturn(Optional.of(beneficiary));

        service.delete(jwt(), BENEFICIARY_PUBLIC_ID);

        verify(scheduledTransferLookupPort).hasActiveTransfersTo(USER_ID, CALLER_CLIENT_ID, SAVINGS_ID);
        verify(beneficiaryCommandRepository).save(beneficiary);
        assertThat(beneficiary.isActive()).isFalse();
    }

    @Test
    void deleteRejectsABeneficiaryWithAnActiveScheduledTransfer() {
        when(userQueryService.findByPublicId(PUBLIC_ID)).thenReturn(user());
        Beneficiary beneficiary = existingBeneficiary(NAME);
        when(beneficiaryCommandRepository.findLockedByPublicIdAndUserIdAndActiveTrue(BENEFICIARY_PUBLIC_ID, USER_ID))
                .thenReturn(Optional.of(beneficiary));
        when(scheduledTransferLookupPort.hasActiveTransfersTo(USER_ID, CALLER_CLIENT_ID, SAVINGS_ID)).thenReturn(true);

        assertThatThrownBy(() -> service.delete(jwt(), BENEFICIARY_PUBLIC_ID))
                .isInstanceOf(BeneficiaryScheduledTransferActiveException.class)
                .hasFieldOrPropertyWithValue("code", BeneficiaryScheduledTransferActiveException.CODE);

        verify(beneficiaryCommandRepository, never()).save(any());
        assertThat(beneficiary.isActive()).isTrue();
    }

    @Test
    void deleteFailsClosedWhenFineractCannotSayWhetherAScheduledTransferIsActive() {
        when(userQueryService.findByPublicId(PUBLIC_ID)).thenReturn(user());
        Beneficiary beneficiary = existingBeneficiary(NAME);
        when(beneficiaryCommandRepository.findLockedByPublicIdAndUserIdAndActiveTrue(BENEFICIARY_PUBLIC_ID, USER_ID))
                .thenReturn(Optional.of(beneficiary));
        when(scheduledTransferLookupPort.hasActiveTransfersTo(USER_ID, CALLER_CLIENT_ID, SAVINGS_ID))
                .thenThrow(mock(FeignException.InternalServerError.class));

        assertThatThrownBy(() -> service.delete(jwt(), BENEFICIARY_PUBLIC_ID))
                .isInstanceOf(BeneficiaryUpstreamUnavailableException.class);

        verify(beneficiaryCommandRepository, never()).save(any());
        assertThat(beneficiary.isActive()).isTrue();
    }

    @Test
    void initiateUpdateRejectsALimitBelowAnActiveScheduledTransferAndSendsNoOtp() {
        when(userQueryService.findByPublicId(PUBLIC_ID)).thenReturn(user());
        when(beneficiaryCommandRepository.findByPublicIdAndUserIdAndActiveTrue(BENEFICIARY_PUBLIC_ID, USER_ID))
                .thenReturn(Optional.of(existingBeneficiary(NAME)));
        when(scheduledTransferLookupPort.hasActiveTransfersAbove(USER_ID, CALLER_CLIENT_ID, SAVINGS_ID, LOWER_LIMIT))
                .thenReturn(true);

        assertThatThrownBy(() -> service.initiateUpdate(jwt(), initiateUpdateCommand(NAME, LOWER_LIMIT)))
                .isInstanceOf(BeneficiaryLimitBelowScheduledTransferException.class)
                .hasFieldOrPropertyWithValue("code", BeneficiaryLimitBelowScheduledTransferException.CODE);

        verify(otpService, never()).createOtp(any(), any(), any());
    }

    @Test
    void initiateUpdateLowersALimitThatStillCoversEveryScheduledTransfer() {
        when(userQueryService.findByPublicId(PUBLIC_ID)).thenReturn(user());
        when(beneficiaryCommandRepository.findByPublicIdAndUserIdAndActiveTrue(BENEFICIARY_PUBLIC_ID, USER_ID))
                .thenReturn(Optional.of(existingBeneficiary(NAME)));
        stubUpdateFingerprint(NAME, LOWER_LIMIT);
        stubIssuedToken(Instant.now().plusSeconds(300));

        service.initiateUpdate(jwt(), initiateUpdateCommand(NAME, LOWER_LIMIT));

        verify(scheduledTransferLookupPort).hasActiveTransfersAbove(USER_ID, CALLER_CLIENT_ID, SAVINGS_ID, LOWER_LIMIT);
        verify(otpService).createOtp(eq(PUBLIC_ID), eq(OtpPurpose.BENEFICIARY), any());
    }

    @Test
    void initiateUpdateChecksScheduledTransfersWhenALimitIsSetWhereThereWasNone() {
        when(userQueryService.findByPublicId(PUBLIC_ID)).thenReturn(user());
        when(beneficiaryCommandRepository.findByPublicIdAndUserIdAndActiveTrue(BENEFICIARY_PUBLIC_ID, USER_ID))
                .thenReturn(Optional.of(existingBeneficiary(NAME, null)));
        when(scheduledTransferLookupPort.hasActiveTransfersAbove(USER_ID, CALLER_CLIENT_ID, SAVINGS_ID, LOWER_LIMIT))
                .thenReturn(true);

        assertThatThrownBy(() -> service.initiateUpdate(jwt(), initiateUpdateCommand(NAME, LOWER_LIMIT)))
                .isInstanceOf(BeneficiaryLimitBelowScheduledTransferException.class);
    }

    @Test
    void initiateUpdateDoesNotCheckScheduledTransfersWhenTheLimitStaysOrRises() {
        when(userQueryService.findByPublicId(PUBLIC_ID)).thenReturn(user());
        when(beneficiaryCommandRepository.findByPublicIdAndUserIdAndActiveTrue(BENEFICIARY_PUBLIC_ID, USER_ID))
                .thenReturn(Optional.of(existingBeneficiary(NAME)));
        stubUpdateFingerprint(NAME, CURRENT_LIMIT);
        stubUpdateFingerprint(NAME, TRANSFER_LIMIT);
        stubIssuedToken(Instant.now().plusSeconds(300));

        service.initiateUpdate(jwt(), initiateUpdateCommand(NAME, CURRENT_LIMIT));
        service.initiateUpdate(jwt(), initiateUpdateCommand(NAME, TRANSFER_LIMIT));

        verifyNoInteractions(scheduledTransferLookupPort);
    }

    @Test
    void initiateUpdateDoesNotCheckScheduledTransfersWhenTheLimitIsRemoved() {
        when(userQueryService.findByPublicId(PUBLIC_ID)).thenReturn(user());
        when(beneficiaryCommandRepository.findByPublicIdAndUserIdAndActiveTrue(BENEFICIARY_PUBLIC_ID, USER_ID))
                .thenReturn(Optional.of(existingBeneficiary(NAME)));
        stubUpdateFingerprint(NAME, "");
        stubIssuedToken(Instant.now().plusSeconds(300));

        service.initiateUpdate(jwt(), initiateUpdateCommand(NAME, null));

        verifyNoInteractions(scheduledTransferLookupPort);
    }

    @Test
    void confirmUpdateRechecksTheLimitUnderALockAndKeepsTheOldOneWhenAScheduledTransferIsAbove() {
        stubUpdateFingerprint(NAME, LOWER_LIMIT);
        when(stepUpTokenService.verify(STEP_UP_TOKEN, PUBLIC_ID, DEVICE_FINGERPRINT, ACTION_FINGERPRINT))
                .thenReturn(true);
        when(userQueryService.findByPublicId(PUBLIC_ID)).thenReturn(user());
        Beneficiary beneficiary = existingBeneficiary(NAME);
        when(beneficiaryCommandRepository.findLockedByPublicIdAndUserIdAndActiveTrue(BENEFICIARY_PUBLIC_ID, USER_ID))
                .thenReturn(Optional.of(beneficiary));
        when(scheduledTransferLookupPort.hasActiveTransfersAbove(USER_ID, CALLER_CLIENT_ID, SAVINGS_ID, LOWER_LIMIT))
                .thenReturn(true);

        assertThatThrownBy(() -> service.confirmUpdate(jwt(), confirmUpdateCommand(NAME, LOWER_LIMIT)))
                .isInstanceOf(BeneficiaryLimitBelowScheduledTransferException.class);

        verify(beneficiaryCommandRepository, never()).saveAndFlush(any());
        assertThat(beneficiary.getTransferLimit()).isEqualByComparingTo(CURRENT_LIMIT);
    }

    @Test
    void initiateAddDeniedByPolicyPropagatesAndSendsNoOtp() {
        doThrow(new AccessScopeInsufficientException())
                .when(accessPolicyEvaluator).authorize(any(Jwt.class), eq(ConsumerAction.BENEFICIARY_ADD));

        assertThatThrownBy(() -> service.initiateAdd(jwt(), initiateAddCommand()))
                .isInstanceOf(AccessScopeInsufficientException.class);

        verify(otpService, never()).createOtp(any(), any(), any());
    }

    @Test
    void confirmAddDeniedByPolicyPropagatesAndPersistsNothing() {
        doThrow(new AccessScopeInsufficientException())
                .when(accessPolicyEvaluator).authorize(any(Jwt.class), eq(ConsumerAction.BENEFICIARY_ADD));

        assertThatThrownBy(() -> service.confirmAdd(jwt(), confirmAddCommand()))
                .isInstanceOf(AccessScopeInsufficientException.class);

        verify(beneficiaryCommandRepository, never()).saveAndFlush(any());
    }

    @Test
    void initiateUpdateDeniedByPolicyPropagatesAndSendsNoOtp() {
        doThrow(new AccessScopeInsufficientException())
                .when(accessPolicyEvaluator).authorize(any(Jwt.class), eq(ConsumerAction.BENEFICIARY_MODIFY));

        assertThatThrownBy(() -> service.initiateUpdate(jwt(), initiateUpdateCommand(NAME)))
                .isInstanceOf(AccessScopeInsufficientException.class);

        verify(otpService, never()).createOtp(any(), any(), any());
    }

    @Test
    void confirmUpdateDeniedByPolicyPropagatesAndPersistsNothing() {
        doThrow(new AccessScopeInsufficientException())
                .when(accessPolicyEvaluator).authorize(any(Jwt.class), eq(ConsumerAction.BENEFICIARY_MODIFY));

        assertThatThrownBy(() -> service.confirmUpdate(jwt(), confirmUpdateCommand(NAME)))
                .isInstanceOf(AccessScopeInsufficientException.class);

        verify(beneficiaryCommandRepository, never()).saveAndFlush(any());
    }

    @Test
    void deleteDeniedByPolicyPropagatesAndPersistsNothing() {
        doThrow(new AccessScopeInsufficientException())
                .when(accessPolicyEvaluator).authorize(any(Jwt.class), eq(ConsumerAction.BENEFICIARY_DELETE));

        assertThatThrownBy(() -> service.delete(jwt(), BENEFICIARY_PUBLIC_ID))
                .isInstanceOf(AccessScopeInsufficientException.class);

        verify(beneficiaryCommandRepository, never()).save(any());
    }

    @Test
    void deleteRejectsUnknownBeneficiary() {
        when(userQueryService.findByPublicId(PUBLIC_ID)).thenReturn(user());
        when(beneficiaryCommandRepository.findLockedByPublicIdAndUserIdAndActiveTrue(BENEFICIARY_PUBLIC_ID, USER_ID))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.delete(jwt(), BENEFICIARY_PUBLIC_ID))
                .isInstanceOf(BeneficiaryNotFoundException.class);

        verify(beneficiaryCommandRepository, never()).save(any());
    }
}