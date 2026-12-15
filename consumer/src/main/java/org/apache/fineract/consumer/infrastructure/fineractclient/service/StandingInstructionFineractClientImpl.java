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

package org.apache.fineract.consumer.infrastructure.fineractclient.service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Function;
import java.util.function.IntFunction;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.api.StandingInstructionsApi;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.api.StandingInstructionsHistoryApi;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.GetPageItemsStandingInstructionSwagger;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.GetStandingInstructionHistoryPageItemsResponse;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.GetStandingInstructionRunHistoryResponse;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.GetStandingInstructionsResponse;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.GetStandingInstructionsStandingInstructionIdResponse;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.PostStandingInstructionsResponse;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.StandingInstructionCreationRequest;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.StandingInstructionUpdatesRequest;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class StandingInstructionFineractClientImpl implements StandingInstructionFineractClient {
    // Fineract pages these lists by offset and applies no order of its own, so every page is requested in the same
    // order. Instructions are read oldest first: a row inserted meanwhile lands after the offsets already read. Run
    // history is read newest first so the scan can stop at the start of the window. A run Fineract inserts between
    // two pages shifts the later offsets, so a run on a page boundary can be returned twice. Runs carry no id to tell
    // them from two identical runs, so the pages are not deduplicated; the job runs once a day, so this is rare.
    // orderBy must name a column through Fineract's own SQL alias (atsi is the instruction table, atsih the run
    // history table); anything else fails with HTTP 500.
    // Fineract returns at most 100 rows per page whatever limit asks for (apache/fineract#7251), and a page shorter
    // than the one asked for is taken as the last, so the size asked for must not exceed that.
    static final int PAGE_SIZE = 100;
    // A request reads at most this many pages of run history, so its cost cannot grow with the account's history.
    static final int MAX_RUN_HISTORY_PAGES = 50;
    static final String INSTRUCTION_ORDER = "atsi.id";
    static final String RUN_ORDER = "atsih.id";
    static final String ASCENDING = "ASC";
    static final String DESCENDING = "DESC";
    static final int SAVINGS_ACCOUNT_TYPE = 2;
    static final String DELETE_COMMAND = "delete";

    private final StandingInstructionsApi standingInstructionsApi;
    private final StandingInstructionsHistoryApi standingInstructionsHistoryApi;

    @Override
    public Long createStandingInstruction(StandingInstructionCreationRequest request) {
        PostStandingInstructionsResponse response = standingInstructionsApi.createStandingInstruction(request);
        return response == null ? null : response.getResourceId();
    }

    @Override
    public List<GetPageItemsStandingInstructionSwagger> listClientStandingInstructions(Long clientId) {
        return fetchAllPages(
                offset -> standingInstructionsApi.retrieveAllStandingInstructions(
                        null, offset, PAGE_SIZE, INSTRUCTION_ORDER, ASCENDING, null, null, clientId, null, null),
                GetStandingInstructionsResponse::getPageItems,
                GetStandingInstructionsResponse::getTotalFilteredRecords);
    }

    @Override
    public GetStandingInstructionsStandingInstructionIdResponse getStandingInstruction(Long standingInstructionId) {
        return standingInstructionsApi.retrieveOneStandingInstruction(standingInstructionId, null, null, null, null, null);
    }

    @Override
    public void deleteStandingInstruction(Long standingInstructionId) {
        standingInstructionsApi.updateStandingInstruction(
                standingInstructionId, DELETE_COMMAND, new StandingInstructionUpdatesRequest());
    }

    @Override
    public List<GetStandingInstructionHistoryPageItemsResponse> listSavingsAccountRunHistory(
            Long clientId, Long savingsAccountId, LocalDate fromDate, LocalDate toDate) {
        List<GetStandingInstructionHistoryPageItemsResponse> window = new ArrayList<>();
        int offset = 0;
        int pagesRead = 0;
        while (true) {
            GetStandingInstructionRunHistoryResponse page = standingInstructionsHistoryApi
                    .retrieveAllStandingInstructionHistory(null, offset, PAGE_SIZE, RUN_ORDER, DESCENDING, null, null,
                            clientId, savingsAccountId, SAVINGS_ACCOUNT_TYPE, null, null, null, null);
            List<GetStandingInstructionHistoryPageItemsResponse> items = page == null ? null : page.getPageItems();
            if (items == null || items.isEmpty()) {
                return window;
            }
            boolean reachedOlderRuns = false;
            for (GetStandingInstructionHistoryPageItemsResponse run : items) {
                LocalDate ran = run.getExecutionTime();
                if (ran != null && fromDate != null && ran.isBefore(fromDate)) {
                    reachedOlderRuns = true;
                } else if (ran == null || toDate == null || !ran.isAfter(toDate)) {
                    window.add(run);
                }
            }
            offset += items.size();
            Integer total = page.getTotalFilteredRecords();
            // This relies on executionTime rising with the run id, which is what the pages are ordered by. If that
            // stopped holding, the scan would end early and silently drop runs that are inside the window.
            if (reachedOlderRuns || items.size() < PAGE_SIZE || (total != null && offset >= total)) {
                return window;
            }
            if (++pagesRead >= MAX_RUN_HISTORY_PAGES) {
                throw new RunHistoryPageLimitExceededException(MAX_RUN_HISTORY_PAGES);
            }
        }
    }

    private static <P, T> List<T> fetchAllPages(IntFunction<P> fetchPage, Function<P, ? extends Collection<T>> itemsOf,
            Function<P, Integer> totalOf) {
        List<T> collected = new ArrayList<>();
        while (true) {
            P page = fetchPage.apply(collected.size());
            Collection<T> items = page == null ? null : itemsOf.apply(page);
            if (items == null || items.isEmpty()) {
                return collected;
            }
            collected.addAll(items);
            Integer total = totalOf.apply(page);
            if (items.size() < PAGE_SIZE || (total != null && collected.size() >= total)) {
                return collected;
            }
        }
    }
}
