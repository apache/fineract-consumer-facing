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
package org.apache.fineract.consumer.scheduledtransfers.query.service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.apache.fineract.consumer.infrastructure.access.data.ConsumerAction;
import org.apache.fineract.consumer.infrastructure.access.data.ResourceType;
import org.apache.fineract.consumer.infrastructure.access.service.AccessPolicyEvaluator;
import org.apache.fineract.consumer.infrastructure.access.service.UserClientResolver;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.GetPageItemsStandingInstructionSwagger;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.GetStandingInstructionHistoryPageItemsResponse;
import org.apache.fineract.consumer.infrastructure.fineractclient.service.BusinessDateFineractClient;
import org.apache.fineract.consumer.infrastructure.fineractclient.service.FineractCaller;
import org.apache.fineract.consumer.infrastructure.fineractclient.service.RunHistoryPageLimitExceededException;
import org.apache.fineract.consumer.infrastructure.fineractclient.service.StandingInstructionFineractClient;
import org.apache.fineract.consumer.scheduledtransfers.query.data.ScheduledTransferFrequency;
import org.apache.fineract.consumer.scheduledtransfers.query.data.ScheduledTransferQueryConstants;
import org.apache.fineract.consumer.scheduledtransfers.query.data.ScheduledTransferQueryData;
import org.apache.fineract.consumer.scheduledtransfers.query.data.ScheduledTransferRunHistoryQuery;
import org.apache.fineract.consumer.scheduledtransfers.query.data.ScheduledTransferRunQueryData;
import org.apache.fineract.consumer.scheduledtransfers.query.data.ScheduledTransferRunQueryResponse;
import org.apache.fineract.consumer.scheduledtransfers.query.data.ScheduledTransferRunStatus;
import org.apache.fineract.consumer.scheduledtransfers.query.domain.ScheduledTransferQueryEntity;
import org.apache.fineract.consumer.scheduledtransfers.query.exception.ScheduledTransferQueryAccessDeniedException;
import org.apache.fineract.consumer.scheduledtransfers.query.exception.ScheduledTransferQueryDisabledException;
import org.apache.fineract.consumer.scheduledtransfers.query.exception.ScheduledTransferQueryInvalidException;
import org.apache.fineract.consumer.scheduledtransfers.query.exception.ScheduledTransferQueryNotFoundException;
import org.apache.fineract.consumer.scheduledtransfers.query.exception.ScheduledTransferQueryUpstreamUnavailableException;
import org.apache.fineract.consumer.scheduledtransfers.query.exception.ScheduledTransferRunHistoryTooLargeException;
import org.apache.fineract.consumer.scheduledtransfers.query.exception.ScheduledTransferRunWindowInvalidException;
import org.apache.fineract.consumer.scheduledtransfers.query.repository.ScheduledTransferQueryRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ScheduledTransfersQueryServiceImpl implements ScheduledTransfersQueryService {

    // Checked per call rather than with @ConditionalOnProperty: AOT evaluates bean conditions at build time, so a
    // native image would ignore the runtime setting.
    private static final String ENABLED_PROPERTY = "${consumer.scheduled-transfers.enabled:false}";

    private static final int DEFAULT_RUN_WINDOW_MONTHS = 12;
    private static final int MAX_RUN_WINDOW_MONTHS = 12;
    // Fineract's date can be up to two calendar days ahead of the browser's, and the default view sends
    // fromDate = browser today - 12 months with toDate open.
    private static final int RUN_WINDOW_GRACE_DAYS = 2;
    private final AccessPolicyEvaluator accessPolicyEvaluator;
    private final UserClientResolver userClientResolver;
    private final StandingInstructionFineractClient standingInstructionFineractClient;
    private final BusinessDateFineractClient businessDateFineractClient;
    private final ScheduledTransferQueryRepository scheduledTransferQueryRepository;
    private final boolean enabled;

    public ScheduledTransfersQueryServiceImpl(AccessPolicyEvaluator accessPolicyEvaluator,
            UserClientResolver userClientResolver, StandingInstructionFineractClient standingInstructionFineractClient,
            BusinessDateFineractClient businessDateFineractClient,
            ScheduledTransferQueryRepository scheduledTransferQueryRepository,
            @Value(ENABLED_PROPERTY) boolean enabled) {
        this.accessPolicyEvaluator = accessPolicyEvaluator;
        this.userClientResolver = userClientResolver;
        this.standingInstructionFineractClient = standingInstructionFineractClient;
        this.businessDateFineractClient = businessDateFineractClient;
        this.scheduledTransferQueryRepository = scheduledTransferQueryRepository;
        this.enabled = enabled;
    }

    @Override
    @Transactional(readOnly = true)
    public List<ScheduledTransferQueryData> listScheduledTransfers(Jwt jwt) {
        requireEnabled();
        accessPolicyEvaluator.authorize(jwt, ConsumerAction.SCHEDULED_TRANSFER_LIST);
        List<ScheduledTransferQueryEntity> transfers = scheduledTransferQueryRepository
                .findAllByUserIdOrderByCreatedAtDescIdDesc(userClientResolver.resolveUserId(jwt));
        if (transfers.isEmpty()) {
            return List.of();
        }
        // A source account the customer no longer owns leaves its transfers out of the list instead of failing it, so
        // the others stay visible. Their run history still answers 403.
        Set<Long> ownedSourceAccounts = transfers.stream()
                .map(ScheduledTransferQueryEntity::getFineractFromAccountId)
                .distinct()
                .filter(accountId -> accessPolicyEvaluator.ownsResource(jwt, ResourceType.SAVINGS, accountId))
                .collect(Collectors.toSet());
        List<ScheduledTransferQueryEntity> visible = transfers.stream()
                .filter(transfer -> ownedSourceAccounts.contains(transfer.getFineractFromAccountId()))
                .toList();
        if (visible.isEmpty()) {
            return List.of();
        }

        List<GetPageItemsStandingInstructionSwagger> instructions =
                clientInstructions(userClientResolver.resolveClientId(jwt));
        // Fineract stops running an instruction once its own date reaches validTill, which can differ from this
        // server's date.
        LocalDate today = fetch(businessDateFineractClient::today);
        if (today == null) {
            throw new ScheduledTransferQueryUpstreamUnavailableException(
                    new IllegalStateException("Fineract returned no current date"));
        }
        List<ScheduledTransferQueryData> active = new ArrayList<>();
        for (ScheduledTransferQueryEntity transfer : visible) {
            ScheduledTransferInstructionMatcher.instructionOf(transfer, instructions)
                    .filter(instruction -> ScheduledTransferInstructionMatcher.isActive(instruction, today))
                    .flatMap(instruction -> toQueryData(transfer, instruction))
                    .ifPresent(active::add);
        }
        return active;
    }

    @Override
    @Transactional(readOnly = true)
    public ScheduledTransferRunQueryResponse listRuns(Jwt jwt, ScheduledTransferRunHistoryQuery query) {
        requireEnabled();
        requireValidPage(query.getPage(), query.getSize());
        requireOrderedDates(query.getFromDate(), query.getToDate());
        accessPolicyEvaluator.authorize(jwt, ConsumerAction.SCHEDULED_TRANSFER_LIST);
        // Another customer's transfer is reported as missing, so its existence is not revealed.
        ScheduledTransferQueryEntity transfer = scheduledTransferQueryRepository
                .findByPublicIdAndUserId(query.getPublicId(), userClientResolver.resolveUserId(jwt))
                .orElseThrow(ScheduledTransferQueryNotFoundException::new);
        Long sourceAccountId = transfer.getFineractFromAccountId();
        authorizeSourceAccount(jwt, sourceAccountId);

        Long clientId = userClientResolver.resolveClientId(jwt);
        Long instructionId = transfer.getFineractStandingInstructionId() != null
                ? transfer.getFineractStandingInstructionId()
                : ScheduledTransferInstructionMatcher.instructionOf(transfer, clientInstructions(clientId))
                        .map(GetPageItemsStandingInstructionSwagger::getId)
                        .orElse(null);
        if (instructionId == null) {
            return toRunPage(List.of(), query);
        }
        // Paging stops at the start of the window, and the window is capped, so a request is bounded.
        final LocalDate toDate = query.getToDate();
        final LocalDate fromDate;
        if (query.getFromDate() != null) {
            fromDate = query.getFromDate();
            requireWithinMaxWindow(fromDate, toDate);
        } else {
            fromDate = toDate != null ? toDate.minusMonths(DEFAULT_RUN_WINDOW_MONTHS) : defaultRunsFromDate();
        }
        List<GetStandingInstructionHistoryPageItemsResponse> history;
        try {
            history = fetch(() -> standingInstructionFineractClient.listSavingsAccountRunHistory(
                    clientId, sourceAccountId, fromDate, toDate));
        } catch (RunHistoryPageLimitExceededException e) {
            throw new ScheduledTransferRunHistoryTooLargeException(e);
        }
        List<ScheduledTransferRunQueryData> runs = new ArrayList<>();
        for (GetStandingInstructionHistoryPageItemsResponse run : history) {
            if (instructionId.equals(run.getStandingInstructionId())) {
                toRunData(run).ifPresent(runs::add);
            }
        }
        // Fineract lists runs newest first, so the stable sort keeps the latest of a day's runs first.
        runs.sort(Comparator.comparing(ScheduledTransferRunQueryData::getDate,
                Comparator.nullsLast(Comparator.reverseOrder())));
        return toRunPage(runs, query);
    }

    /** Runs from the last 12 months by Fineract's own date, which is not necessarily this server's. */
    private LocalDate defaultRunsFromDate() {
        return fineractToday().minusMonths(DEFAULT_RUN_WINDOW_MONTHS);
    }

    /** Rejects windows wider than the cap, so ?fromDate=1970-01-01 cannot restore an unbounded read. */
    private void requireWithinMaxWindow(LocalDate fromDate, LocalDate toDate) {
        LocalDate end = toDate != null ? toDate : fineractToday();
        if (end.isAfter(fromDate.plusMonths(MAX_RUN_WINDOW_MONTHS).plusDays(RUN_WINDOW_GRACE_DAYS))) {
            throw new ScheduledTransferRunWindowInvalidException(MAX_RUN_WINDOW_MONTHS);
        }
    }

    private LocalDate fineractToday() {
        LocalDate today = fetch(businessDateFineractClient::today);
        if (today == null) {
            throw new ScheduledTransferQueryUpstreamUnavailableException(
                    new IllegalStateException("Fineract returned no current date"));
        }
        return today;
    }

    private static void requireOrderedDates(LocalDate fromDate, LocalDate toDate) {
        if (fromDate != null && toDate != null && fromDate.isAfter(toDate)) {
            throw new ScheduledTransferQueryInvalidException();
        }
    }

    private void requireEnabled() {
        if (!enabled) {
            throw new ScheduledTransferQueryDisabledException();
        }
    }

    private static void requireValidPage(Integer page, Integer size) {
        if (page == null || size == null || page < 0 || size < 1
                || size > ScheduledTransferQueryConstants.MAX_PAGE_SIZE) {
            throw new ScheduledTransferQueryInvalidException();
        }
    }

    private void authorizeSourceAccount(Jwt jwt, Long accountId) {
        accessPolicyEvaluator.authorize(jwt, ConsumerAction.SAVINGS_VIEW, accountId,
                ScheduledTransferQueryAccessDeniedException::new);
    }

    private List<GetPageItemsStandingInstructionSwagger> clientInstructions(Long clientId) {
        return fetch(() -> standingInstructionFineractClient.listClientStandingInstructions(clientId));
    }

    private static Optional<ScheduledTransferQueryData> toQueryData(ScheduledTransferQueryEntity transfer,
            GetPageItemsStandingInstructionSwagger instruction) {
        return frequencyOf(instruction).map(frequency -> ScheduledTransferQueryData.builder()
                .publicId(transfer.getPublicId())
                .fromAccountId(transfer.getFineractFromAccountId())
                .toAccountId(transfer.getFineractToAccountId())
                .amount(instruction.getAmount())
                .frequency(frequency)
                .startDate(instruction.getValidFrom())
                .endDate(instruction.getValidTill() == null ? null : instruction.getValidTill().minusDays(1))
                .build());
    }

    private static Optional<ScheduledTransferFrequency> frequencyOf(
            GetPageItemsStandingInstructionSwagger instruction) {
        Integer id = instruction.getRecurrenceFrequency() == null ? null : instruction.getRecurrenceFrequency().getId();
        if (id == null) {
            return Optional.empty();
        }
        return switch (id) {
            case ScheduledTransferQueryConstants.WEEKS_FREQUENCY_ID -> Optional.of(ScheduledTransferFrequency.WEEKLY);
            case ScheduledTransferQueryConstants.MONTHS_FREQUENCY_ID -> Optional.of(ScheduledTransferFrequency.MONTHLY);
            default -> Optional.empty();
        };
    }

    /** Fineract's error log is never passed on: only the date, the amount moved, and the outcome. */
    private static Optional<ScheduledTransferRunQueryData> toRunData(
            GetStandingInstructionHistoryPageItemsResponse run) {
        if (ScheduledTransferQueryConstants.RUN_STATUS_SUCCESS.equals(run.getStatus())) {
            return Optional.of(ScheduledTransferRunQueryData.builder()
                    .date(run.getExecutionTime())
                    .amount(run.getAmount())
                    .status(ScheduledTransferRunStatus.SUCCEEDED)
                    .build());
        }
        if (ScheduledTransferQueryConstants.RUN_STATUS_FAILED.equals(run.getStatus())) {
            return Optional.of(ScheduledTransferRunQueryData.builder()
                    .date(run.getExecutionTime())
                    .status(ScheduledTransferRunStatus.FAILED)
                    .build());
        }
        return Optional.empty();
    }

    private static ScheduledTransferRunQueryResponse toRunPage(List<ScheduledTransferRunQueryData> runs,
            ScheduledTransferRunHistoryQuery query) {
        int page = query.getPage();
        int size = query.getSize();
        return ScheduledTransferRunQueryResponse.builder()
                .content(runs.stream().skip((long) page * size).limit(size).toList())
                .page(page)
                .size(size)
                .totalElements(runs.size())
                .totalPages((int) Math.ceil(runs.size() / (double) size))
                .build();
    }

    private <T> T fetch(Supplier<T> upstream) {
        return FineractCaller.call(upstream,
                ScheduledTransferQueryUpstreamUnavailableException::new,
                ScheduledTransferQueryUpstreamUnavailableException::new,
                ScheduledTransferQueryUpstreamUnavailableException::new);
    }
}
