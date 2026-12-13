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

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.consumer.beneficiaries.command.data.BeneficiaryChallengeCommandData;
import org.apache.fineract.consumer.beneficiaries.command.data.BeneficiaryCommandData;
import org.apache.fineract.consumer.beneficiaries.command.data.BeneficiaryConstants;
import org.apache.fineract.consumer.beneficiaries.command.data.ConfirmAddBeneficiaryCommand;
import org.apache.fineract.consumer.beneficiaries.command.data.ConfirmUpdateBeneficiaryCommand;
import org.apache.fineract.consumer.beneficiaries.command.data.InitiateAddBeneficiaryCommand;
import org.apache.fineract.consumer.beneficiaries.command.data.InitiateUpdateBeneficiaryCommand;
import org.apache.fineract.consumer.beneficiaries.command.data.ResolvedBeneficiaryAccountCommandData;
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
import org.apache.fineract.consumer.infrastructure.access.service.AccessPolicyEvaluator;
import org.apache.fineract.consumer.infrastructure.fineractclient.data.FineractDepositTypes;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.GetClientsClientIdResponse;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.GetSearchResponse;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.SavingsAccountData;
import org.apache.fineract.consumer.infrastructure.fineractclient.service.BeneficiariesFineractClient;
import org.apache.fineract.consumer.infrastructure.fineractclient.service.FineractCaller;
import org.apache.fineract.consumer.infrastructure.jwt.data.IssuedJwt;
import org.apache.fineract.consumer.infrastructure.otp.data.OtpConstants;
import org.apache.fineract.consumer.infrastructure.otp.data.OtpDestination;
import org.apache.fineract.consumer.infrastructure.otp.data.OtpPurpose;
import org.apache.fineract.consumer.infrastructure.otp.service.OtpService;
import org.apache.fineract.consumer.infrastructure.stepup.data.StepUpConstants;
import org.apache.fineract.consumer.infrastructure.stepup.service.StepUpTokenService;
import org.apache.fineract.consumer.infrastructure.web.service.EmailMaskingService;
import org.apache.fineract.consumer.user.query.data.UserQueryData;
import org.apache.fineract.consumer.user.query.service.UserQueryService;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class BeneficiariesCommandServiceImpl implements BeneficiariesCommandService {

    // Upstream SavingsAccountStatusType:
    // 100=SUBMITTED_AND_PENDING_APPROVAL,
    // 200=APPROVED,
    // 300=ACTIVE,
    // 303=TRANSFER_IN_PROGRESS,
    // 304=TRANSFER_ON_HOLD
    private static final Set<Long> NON_CLOSED_STATUS_IDS = Set.of(100L, 200L, 300L, 303L, 304L);

    static final String NAME_UNIQUE_CONSTRAINT = "uq_beneficiaries_user_name";
    static final String ACCOUNT_UNIQUE_CONSTRAINT = "uq_beneficiaries_user_account";

    private final AccessPolicyEvaluator accessPolicyEvaluator;
    private final UserQueryService userQueryService;
    private final OtpService otpService;
    private final StepUpTokenService stepUpTokenService;
    private final BeneficiaryCommandRepository beneficiaryCommandRepository;
    private final BeneficiariesFineractClient beneficiariesFineractClient;
    private final BeneficiaryScheduledTransferLookupPort scheduledTransferLookupPort;

    @Override
    @Transactional(readOnly = true)
    public BeneficiaryChallengeCommandData initiateAdd(Jwt jwt, InitiateAddBeneficiaryCommand command) {
        accessPolicyEvaluator.authorize(jwt, ConsumerAction.BENEFICIARY_ADD);
        UUID publicId = publicId(jwt);
        UserQueryData user = userQueryService.findByPublicId(publicId);
        requireNameAvailable(user.getId(), command.getName());
        ResolvedBeneficiaryAccountCommandData resolved =
                resolveSavingsAccount(command.getAccountNumber(), command.getOfficeName());
        requireNotOwnAccount(resolved, user);
        requireAccountAvailable(user.getId(), resolved.getAccountId());

        sendOtp(publicId, user);
        IssuedJwt issued = stepUpTokenService.issue(publicId, command.getDeviceFingerprint(),
                addActionFingerprint(command.getName(), command.getOfficeName(), command.getAccountNumber(),
                        command.getTransferLimit()),
                StepUpConstants.STEPUP_TTL);

        return challenge(issued, user.getEmail());
    }

    @Override
    @Transactional
    public BeneficiaryCommandData confirmAdd(Jwt jwt, ConfirmAddBeneficiaryCommand command) {
        accessPolicyEvaluator.authorize(jwt, ConsumerAction.BENEFICIARY_ADD);
        UUID publicId = publicId(jwt);
        String actionFingerprint = addActionFingerprint(command.getName(), command.getOfficeName(),
                command.getAccountNumber(), command.getTransferLimit());
        if (!stepUpTokenService.verify(
                command.getStepUpToken(), publicId, command.getDeviceFingerprint(), actionFingerprint)) {
            throw new BeneficiaryStepUpInvalidException();
        }
        validateOtp(publicId, command.getOtp());

        UserQueryData user = userQueryService.findByPublicId(publicId);
        requireNameAvailable(user.getId(), command.getName());
        ResolvedBeneficiaryAccountCommandData resolved =
                resolveSavingsAccount(command.getAccountNumber(), command.getOfficeName());
        requireNotOwnAccount(resolved, user);
        requireAccountAvailable(user.getId(), resolved.getAccountId());

        Beneficiary beneficiary = Beneficiary.register(UUID.randomUUID(), user.getId(), command.getName(),
                resolved.getOfficeId(), resolved.getClientId(), resolved.getAccountId(),
                command.getTransferLimit());
        persist(beneficiary);
        return toCommandData(beneficiary);
    }

    @Override
    @Transactional(readOnly = true)
    public BeneficiaryChallengeCommandData initiateUpdate(Jwt jwt, InitiateUpdateBeneficiaryCommand command) {
        accessPolicyEvaluator.authorize(jwt, ConsumerAction.BENEFICIARY_MODIFY);
        UUID publicId = publicId(jwt);
        UserQueryData user = userQueryService.findByPublicId(publicId);
        Beneficiary beneficiary = requireOwnedActive(command.getPublicId(), user.getId());
        requireNameAvailableForUpdate(user.getId(), command.getName(), beneficiary);
        requireLimitCoversScheduledTransfers(user, beneficiary, command.getTransferLimit());

        sendOtp(publicId, user);
        IssuedJwt issued = stepUpTokenService.issue(publicId, command.getDeviceFingerprint(),
                updateActionFingerprint(command.getPublicId(), command.getName(), command.getTransferLimit()),
                StepUpConstants.STEPUP_TTL);
        return challenge(issued, user.getEmail());
    }

    @Override
    @Transactional
    public BeneficiaryCommandData confirmUpdate(Jwt jwt, ConfirmUpdateBeneficiaryCommand command) {
        accessPolicyEvaluator.authorize(jwt, ConsumerAction.BENEFICIARY_MODIFY);
        UUID publicId = publicId(jwt);
        String actionFingerprint =
                updateActionFingerprint(command.getPublicId(), command.getName(), command.getTransferLimit());
        if (!stepUpTokenService.verify(
                command.getStepUpToken(), publicId, command.getDeviceFingerprint(), actionFingerprint)) {
            throw new BeneficiaryStepUpInvalidException();
        }
        validateOtp(publicId, command.getOtp());

        UserQueryData user = userQueryService.findByPublicId(publicId);
        Beneficiary beneficiary = requireOwnedActiveLocked(command.getPublicId(), user.getId());
        requireNameAvailableForUpdate(user.getId(), command.getName(), beneficiary);
        requireLimitCoversScheduledTransfers(user, beneficiary, command.getTransferLimit());

        beneficiary.update(command.getName(), command.getTransferLimit());
        persist(beneficiary);
        return toCommandData(beneficiary);
    }

    @Override
    @Transactional
    public void delete(Jwt jwt, UUID publicId) {
        accessPolicyEvaluator.authorize(jwt, ConsumerAction.BENEFICIARY_DELETE);
        UserQueryData user = userQueryService.findByPublicId(publicId(jwt));
        Beneficiary beneficiary = requireOwnedActiveLocked(publicId, user.getId());
        if (guard(() -> scheduledTransferLookupPort.hasActiveTransfersTo(
                user.getId(), user.getFineractClientId(), beneficiary.getFineractAccountId()))) {
            throw new BeneficiaryScheduledTransferActiveException();
        }
        beneficiary.deactivate();
        beneficiaryCommandRepository.save(beneficiary);
    }

    private ResolvedBeneficiaryAccountCommandData resolveSavingsAccount(String accountNumber, String officeName) {
        List<GetSearchResponse> matches =
                call(() -> beneficiariesFineractClient.searchData(
                        accountNumber, BeneficiaryConstants.SAVINGS_SEARCH_RESOURCE, true));
        if (matches != null) {
            for (GetSearchResponse match : matches) {
                if (match.getEntityId() == null) {
                    continue;
                }
                SavingsAccountData account =
                        call(() -> beneficiariesFineractClient.retrieveSavingsAccount(
                                match.getEntityId(), null, null, null));
                if (accountNumber.equals(account.getAccountNo()) && account.getClientId() != null
                        && FineractDepositTypes.isPlainSavings(account)
                        && isNonClosed(account.getStatus() == null ? null : account.getStatus().getId())) {
                    return withVerifiedOffice(account.getClientId(), officeName, match.getEntityId());
                }
            }
        }
        throw new BeneficiaryAccountInvalidException();
    }

    private ResolvedBeneficiaryAccountCommandData withVerifiedOffice(Long clientId, String officeName, Long accountId) {
        GetClientsClientIdResponse client = call(() -> beneficiariesFineractClient.retrieveOneClient(clientId, false));
        if (client.getOfficeId() == null || !officeName.equals(client.getOfficeName())) {
            throw new BeneficiaryAccountInvalidException();
        }
        return ResolvedBeneficiaryAccountCommandData.builder()
                .officeId(client.getOfficeId())
                .clientId(clientId)
                .accountId(accountId)
                .build();
    }

    private static boolean isNonClosed(Long statusId) {
        return statusId != null && NON_CLOSED_STATUS_IDS.contains(statusId);
    }

    private Beneficiary requireOwnedActive(UUID beneficiaryPublicId, Long userId) {
        return beneficiaryCommandRepository.findByPublicIdAndUserIdAndActiveTrue(beneficiaryPublicId, userId)
                .orElseThrow(BeneficiaryNotFoundException::new);
    }

    /**
     * Locks the beneficiary until the transaction ends, so a scheduled transfer confirm to it either waits for this
     * change or is seen by the scheduled transfer check that follows.
     */
    private Beneficiary requireOwnedActiveLocked(UUID beneficiaryPublicId, Long userId) {
        return beneficiaryCommandRepository.findLockedByPublicIdAndUserIdAndActiveTrue(beneficiaryPublicId, userId)
                .orElseThrow(BeneficiaryNotFoundException::new);
    }

    /**
     * Fineract keeps running a standing instruction whatever happens to the beneficiary, so a limit is not lowered
     * below an active scheduled transfer's amount. A limit that stays, rises, or is removed needs no check.
     */
    private void requireLimitCoversScheduledTransfers(UserQueryData user, Beneficiary beneficiary,
            BigDecimal newLimit) {
        BigDecimal currentLimit = beneficiary.getTransferLimit();
        if (newLimit == null || (currentLimit != null && newLimit.compareTo(currentLimit) >= 0)) {
            return;
        }
        if (guard(() -> scheduledTransferLookupPort.hasActiveTransfersAbove(
                user.getId(), user.getFineractClientId(), beneficiary.getFineractAccountId(), newLimit))) {
            throw new BeneficiaryLimitBelowScheduledTransferException();
        }
    }

    private static void requireNotOwnAccount(ResolvedBeneficiaryAccountCommandData resolved, UserQueryData user) {
        if (resolved.getClientId().equals(user.getFineractClientId())) {
            throw new BeneficiarySelfAccountException();
        }
    }

    private void requireNameAvailable(Long userId, String name) {
        if (beneficiaryCommandRepository.existsByUserIdAndNameIgnoreCaseAndActiveTrue(userId, name)) {
            throw new BeneficiaryDuplicateNameException();
        }
    }

    private void requireNameAvailableForUpdate(Long userId, String name, Beneficiary current) {
        if (!current.getName().equalsIgnoreCase(name)
                && beneficiaryCommandRepository.existsByUserIdAndNameIgnoreCaseAndActiveTrue(userId, name)) {
            throw new BeneficiaryDuplicateNameException();
        }
    }

    private void requireAccountAvailable(Long userId, Long fineractAccountId) {
        if (beneficiaryCommandRepository.existsByUserIdAndFineractAccountIdAndActiveTrue(userId, fineractAccountId)) {
            throw new BeneficiaryDuplicateAccountException();
        }
    }

    private void persist(Beneficiary beneficiary) {
        try {
            beneficiaryCommandRepository.saveAndFlush(beneficiary);
        } catch (DataIntegrityViolationException e) {
            if (e.getCause() instanceof ConstraintViolationException cve) {
                if (ACCOUNT_UNIQUE_CONSTRAINT.equals(cve.getConstraintName())) {
                    throw new BeneficiaryDuplicateAccountException();
                }
                if (NAME_UNIQUE_CONSTRAINT.equals(cve.getConstraintName())) {
                    throw new BeneficiaryDuplicateNameException();
                }
            }
            throw e;
        }
    }

    private void sendOtp(UUID publicId, UserQueryData user) {
        otpService.createOtp(publicId, OtpPurpose.BENEFICIARY, OtpDestination.builder()
                .deliveryMethod(OtpConstants.EMAIL_DELIVERY_METHOD_NAME)
                .target(user.getEmail())
                .build());
    }

    private void validateOtp(UUID publicId, String otp) {
        otpService.validateOtp(publicId, OtpPurpose.BENEFICIARY, otp, BeneficiaryStepUpInvalidException::new);
    }

    private String addActionFingerprint(String name, String officeName, String accountNumber,
                                        BigDecimal transferLimit) {
        return stepUpTokenService.actionFingerprint(BeneficiaryConstants.ADD_ACTION_ID,
                name, officeName, accountNumber, transferLimit == null ? "" : transferLimit);
    }

    private String updateActionFingerprint(UUID beneficiaryPublicId, String name, BigDecimal transferLimit) {
        return stepUpTokenService.actionFingerprint(BeneficiaryConstants.UPDATE_ACTION_ID,
                beneficiaryPublicId.toString(), name, transferLimit == null ? "" : transferLimit);
    }

    private static BeneficiaryChallengeCommandData challenge(IssuedJwt issued, String email) {
        return BeneficiaryChallengeCommandData.builder()
                .stepUpToken(issued.getTokenValue())
                .expiresAt(issued.getExpiresAt())
                .sentTo(EmailMaskingService.mask(email))
                .build();
    }

    private static BeneficiaryCommandData toCommandData(Beneficiary beneficiary) {
        return BeneficiaryCommandData.builder()
                .publicId(beneficiary.getPublicId())
                .name(beneficiary.getName())
                .transferLimit(beneficiary.getTransferLimit())
                .build();
    }

    private static UUID publicId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }

    /** The scheduled transfer check fails closed: if Fineract cannot answer, the change is not made. */
    private static boolean guard(Supplier<Boolean> check) {
        return FineractCaller.call(check,
                e -> new BeneficiaryUpstreamUnavailableException(),
                e -> new BeneficiaryUpstreamUnavailableException(),
                e -> new BeneficiaryUpstreamUnavailableException());
    }

    private <T> T call(Supplier<T> upstream) {
        return FineractCaller.call(upstream,
                e -> new BeneficiaryAccountInvalidException(),
                e -> new BeneficiaryAccountInvalidException(),
                e -> new BeneficiaryUpstreamUnavailableException());
    }

}