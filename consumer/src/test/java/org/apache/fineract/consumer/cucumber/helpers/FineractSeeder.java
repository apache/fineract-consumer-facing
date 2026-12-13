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

package org.apache.fineract.consumer.cucumber.helpers;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import feign.Feign;
import feign.RequestInterceptor;
import feign.auth.BasicAuthRequestInterceptor;
import feign.jackson.JacksonDecoder;
import feign.jackson.JacksonEncoder;
import feign.okhttp.OkHttpClient;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Function;
import org.apache.fineract.consumer.infrastructure.fineractclient.data.FineractHeaders;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.api.ClientApi;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.api.ClientIdentifierApi;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.api.CodeValuesApi;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.api.CodesApi;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.api.CurrencyApi;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.api.FixedDepositAccountApi;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.api.FixedDepositProductApi;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.api.LoanProductsApi;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.api.LoanTransactionsApi;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.api.LoansApi;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.api.RecurringDepositAccountApi;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.api.RecurringDepositProductApi;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.api.SavingsAccountApi;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.api.SavingsAccountTransactionsApi;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.api.SavingsProductApi;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.api.StandingInstructionsApi;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.CurrencyConfigurationData;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.CurrencyData;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.CurrencyUpdateRequest;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.GetCodeValuesDataResponse;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.GetCodesResponse;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.GetPageItemsStandingInstructionSwagger;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.GetStandingInstructionsResponse;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.PostClientsClientIdIdentifiersRequest;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.PostClientsClientIdRequest;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.PostClientsRequest;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.PostCodeValuesDataRequest;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.PostFixedDepositAccountsAccountIdRequest;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.PostFixedDepositAccountsRequest;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.PostFixedDepositProductsChartSlabs;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.PostFixedDepositProductsCharts;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.PostFixedDepositProductsRequest;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.PostLoanProductsRequest;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.PostLoansLoanIdRequest;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.PostLoansLoanIdTransactionsRequest;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.PostLoansLoanIdTransactionsTransactionIdRequest;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.PostLoansRequest;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.PostRecurringDepositAccountsAccountIdRequest;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.PostRecurringDepositAccountsRequest;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.PostRecurringDepositProductsChartSlabs;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.PostRecurringDepositProductsCharts;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.PostRecurringDepositProductsRequest;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.PostSavingsAccountBulkReversalTransactionsRequest;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.PostSavingsAccountTransactionsRequest;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.PostSavingsAccountsAccountIdRequest;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.SavingsAccountData;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.PostSavingsAccountsRequest;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.PostSavingsProductsRequest;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.StandingInstructionCreationRequest;
import org.apache.fineract.consumer.infrastructure.fineractclient.generated.model.StandingInstructionUpdatesRequest;
import org.springframework.cloud.openfeign.support.SpringMvcContract;

public class FineractSeeder {

    private static final String BASE_URL = System.getenv().getOrDefault(
            "FINERACT_BASE_URL", "http://localhost:8888/fineract-provider/api");
    private static final String USERNAME = System.getenv().getOrDefault("FINERACT_USERNAME", "mifos");
    private static final String PASSWORD = System.getenv().getOrDefault("FINERACT_PASSWORD", "password");
    private static final String TENANT = System.getenv().getOrDefault("FINERACT_TENANT", "default");
    private static final long HEAD_OFFICE_ID = 1L;
    private static final String CUSTOMER_IDENTIFIER_CODE = "Customer Identifier";
    private static final String CLIENT_CLOSURE_REASON_CODE = "ClientClosureReason";
    private static final String CLOSURE_REASON_NAME = "Cucumber closure";
    private static final String PASSPORT_DOCUMENT_TYPE = "Passport";
    private static final String ACTIVE_STATUS = "ACTIVE";
    private static final long LEGAL_FORM_PERSON = 1L;
    private static final String LOCALE = "en";
    public static final String DATE_FORMAT = "dd MMMM yyyy";
    public static final String FIXED_DATE = "01 January 2023";
    private static final String USD = "USD";
    private static final String ACTIVATE_COMMAND = "activate";
    private static final String CLOSE_COMMAND = "close";
    private static final String APPROVE_COMMAND = "approve";
    private static final String DISBURSE_COMMAND = "disburse";
    private static final String DEPOSIT_COMMAND = "deposit";
    private static final String REPAYMENT_COMMAND = "repayment";
    private static final String UNDO_COMMAND = "undo";
    private static final String UPDATE_COMMAND = "update";
    private static final int SEED_PAYMENT_TYPE_ID = 2;
    private static final String FIRST_NAME = "Test";
    private static final String LAST_NAME_PREFIX = "User-";
    private static final String DOCUMENT_KEY_PREFIX = "PASS-";
    public static final String CLIENT_EMAIL_LOCAL_PREFIX = "client-";
    public static final String CLIENT_EMAIL_DOMAIN = "@seed.test";
    public static final String TRANSACTION_PROCESSING_STRATEGY = "mifos-standard-strategy";
    private static final String LOAN_TYPE_INDIVIDUAL = "individual";
    private static final String SAVINGS_PRODUCT_NAME_PREFIX = "CUKE-SAV-";
    private static final String FIXED_DEPOSIT_PRODUCT_NAME_PREFIX = "CUKE-FD-";
    private static final String RECURRING_DEPOSIT_PRODUCT_NAME_PREFIX = "CUKE-RD-";
    private static final String LOAN_PRODUCT_NAME_PREFIX = "CUKE-LOAN-";
    private static final String ALL_CHARGE_STATUS = "all";

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .setSerializationInclusion(JsonInclude.Include.NON_EMPTY)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    private static final ClientApi CLIENTS = buildFeignClient(ClientApi.class);
    private static final ClientIdentifierApi IDENTIFIERS = buildFeignClient(ClientIdentifierApi.class);
    private static final CodesApi CODES = buildFeignClient(CodesApi.class);
    private static final CodeValuesApi CODE_VALUES = buildFeignClient(CodeValuesApi.class);
    private static final CurrencyApi CURRENCIES = buildFeignClient(CurrencyApi.class);
    private static final SavingsProductApi SAVINGS_PRODUCTS = buildFeignClient(SavingsProductApi.class);
    private static final SavingsAccountApi SAVINGS_ACCOUNTS = buildFeignClient(SavingsAccountApi.class);
    private static final FixedDepositProductApi FIXED_DEPOSIT_PRODUCTS =
            buildFeignClient(FixedDepositProductApi.class);
    private static final FixedDepositAccountApi FIXED_DEPOSIT_ACCOUNTS =
            buildFeignClient(FixedDepositAccountApi.class);
    private static final RecurringDepositProductApi RECURRING_DEPOSIT_PRODUCTS =
            buildFeignClient(RecurringDepositProductApi.class);
    private static final RecurringDepositAccountApi RECURRING_DEPOSIT_ACCOUNTS =
            buildFeignClient(RecurringDepositAccountApi.class);
    private static final SavingsAccountTransactionsApi SAVINGS_TRANSACTIONS =
            buildFeignClient(SavingsAccountTransactionsApi.class);
    private static final LoanProductsApi LOAN_PRODUCTS = buildFeignClient(LoanProductsApi.class);
    private static final LoansApi LOANS = buildFeignClient(LoansApi.class);
    private static final LoanTransactionsApi LOAN_TRANSACTIONS = buildFeignClient(LoanTransactionsApi.class);
    private static final StandingInstructionsApi STANDING_INSTRUCTIONS =
            buildFeignClient(StandingInstructionsApi.class);
    // Fineract codes: savings account type 2, account transfer 1, fixed amount 1, active 1, periodic 1, weeks 1, low 4.
    private static final String SAVINGS_ACCOUNT_TYPE = "2";
    private static final String ACCOUNT_TRANSFER = "1";
    private static final String FIXED_AMOUNT = "1";
    private static final String ACTIVE = "1";
    private static final String PERIODIC = "1";
    private static final String WEEKS = "1";
    private static final String EVERY_PERIOD = "1";
    private static final String LOW_PRIORITY = "4";
    private static final String ISO_DATE_FORMAT = "yyyy-MM-dd";
    private static final String SEED_INSTRUCTION_AMOUNT = "1";
    private static final String SEED_INSTRUCTION_NAME_PREFIX = "Cucumber seed instruction ";
    // Fineract answers 500 for any other orderBy column.
    private static final String STANDING_INSTRUCTION_ORDER = "atsi.id";
    private static final int STANDING_INSTRUCTION_PAGE_SIZE = 200;

    private static volatile Long cachedPassportCodeValueId;
    private static volatile Long cachedClosureReasonCodeValueId;
    private static volatile Long cachedSavingsProductId;
    private static volatile Long cachedSecondarySavingsProductId;
    private static volatile Long cachedFixedDepositProductId;
    private static volatile Long cachedRecurringDepositProductId;
    private static volatile Long cachedLoanProductId;

    public record SeededClient(long fineractClientId, String documentTypeName, String documentKey) {}

    public record SeededClientWithAccounts(
            long fineractClientId,
            String documentTypeName,
            String documentKey,
            String emailAddress,
            long savingsAccountId,
            long loanAccountId) {}

    public record SeededTransferTarget(
            long fineractClientId,
            long savingsAccountId,
            String savingsAccountNumber,
            String officeName) {}

    public SeededClient seedClientWithPassport() {
        long clientId = createActiveClient(null);
        String documentKey = DOCUMENT_KEY_PREFIX + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        attachPassportIdentifier(clientId, documentKey);
        return new SeededClient(clientId, PASSPORT_DOCUMENT_TYPE, documentKey);
    }

    public void closeClient(long clientId) {
        CLIENTS.handleCommandClient(clientId,
                new PostClientsClientIdRequest()
                        .closureDate(FIXED_DATE)
                        .closureReasonId(closureReasonCodeValueId())
                        .locale(LOCALE)
                        .dateFormat(DATE_FORMAT),
                CLOSE_COMMAND);
    }

    public SeededClientWithAccounts seedActiveClientWithAccounts() {
        ensureUsdCurrency();
        String emailAddress = CLIENT_EMAIL_LOCAL_PREFIX
                + UUID.randomUUID().toString().substring(0, 8) + CLIENT_EMAIL_DOMAIN;
        long clientId = createActiveClient(emailAddress);
        String documentKey = DOCUMENT_KEY_PREFIX + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        attachPassportIdentifier(clientId, documentKey);
        long savingsAccountId = createActiveSavingsAccount(clientId);
        long loanAccountId = createDisbursedLoanAccount(clientId);
        return new SeededClientWithAccounts(
                clientId, PASSPORT_DOCUMENT_TYPE, documentKey, emailAddress, savingsAccountId, loanAccountId);
    }

    public SeededTransferTarget seedTransferTarget() {
        ensureUsdCurrency();
        long clientId = createActiveClient(null);
        long savingsAccountId = createActiveSavingsAccount(clientId);
        String accountNumber = SAVINGS_ACCOUNTS
                .retrieveSavingsAccount(savingsAccountId, null, null, null)
                .getAccountNo();
        String officeName = CLIENTS.retrieveOneClient(clientId, null).getOfficeName();
        return new SeededTransferTarget(clientId, savingsAccountId, accountNumber, officeName);
    }

    public SeededTransferTarget seedFixedDepositTarget() {
        ensureUsdCurrency();
        long clientId = createActiveClient(null);
        long accountId = createActiveFixedDepositAccount(clientId);
        String accountNumber = FIXED_DEPOSIT_ACCOUNTS
                .retrieveOneFixedDepositAccount(accountId, false, ALL_CHARGE_STATUS)
                .getAccountNo();
        String officeName = CLIENTS.retrieveOneClient(clientId, null).getOfficeName();
        return new SeededTransferTarget(clientId, accountId, accountNumber, officeName);
    }

    public SeededTransferTarget seedRecurringDepositTarget() {
        ensureUsdCurrency();
        long clientId = createActiveClient(null);
        long accountId = createActiveRecurringDepositAccount(clientId);
        String accountNumber = RECURRING_DEPOSIT_ACCOUNTS
                .retrieveOneRecurringDepositAccount(accountId, false, ALL_CHARGE_STATUS)
                .getAccountNo();
        String officeName = CLIENTS.retrieveOneClient(clientId, null).getOfficeName();
        return new SeededTransferTarget(clientId, accountId, accountNumber, officeName);
    }

    /**
     * Creates a weekly standing instruction between two savings accounts of a new client, starting a year from now so
     * it never runs. Fineract stores it as transfer details with no transfer under them, so from then on the ids of
     * transfers and of their details differ.
     */
    public void seedStandingInstruction() {
        ensureUsdCurrency();
        long clientId = createActiveClient(null);
        createDormantStandingInstruction(clientId, createActiveSavingsAccount(clientId),
                clientId, createActiveSavingsAccount(clientId));
    }

    /**
     * Creates a standing instruction between two savings accounts, the way bank staff would in the back office. The
     * accounts may belong to different clients. It starts a year from now, so it never runs.
     */
    public void seedBankStandingInstruction(long fromSavingsId, long toSavingsId) {
        createDormantStandingInstruction(savingsAccountClientId(fromSavingsId), fromSavingsId,
                savingsAccountClientId(toSavingsId), toSavingsId);
    }

    /** Changes a standing instruction's amount, the way bank staff would in the back office. */
    public void updateStandingInstructionAmount(long standingInstructionId, BigDecimal amount) {
        STANDING_INSTRUCTIONS.updateStandingInstruction(standingInstructionId, UPDATE_COMMAND,
                new StandingInstructionUpdatesRequest()
                        .amount(amount.toPlainString())
                        .locale(LOCALE));
    }

    private static void createDormantStandingInstruction(long fromClientId, long fromSavingsId, long toClientId,
            long toSavingsId) {
        STANDING_INSTRUCTIONS.createStandingInstruction(new StandingInstructionCreationRequest()
                .name(SEED_INSTRUCTION_NAME_PREFIX + UUID.randomUUID())
                .fromOfficeId(String.valueOf(HEAD_OFFICE_ID))
                .fromClientId(String.valueOf(fromClientId))
                .fromAccountType(SAVINGS_ACCOUNT_TYPE)
                .fromAccountId(String.valueOf(fromSavingsId))
                .toOfficeId(String.valueOf(HEAD_OFFICE_ID))
                .toClientId(String.valueOf(toClientId))
                .toAccountType(SAVINGS_ACCOUNT_TYPE)
                .toAccountId(String.valueOf(toSavingsId))
                .transferType(ACCOUNT_TRANSFER)
                .instructionType(FIXED_AMOUNT)
                .priority(LOW_PRIORITY)
                .status(ACTIVE)
                .amount(SEED_INSTRUCTION_AMOUNT)
                .validFrom(LocalDate.now(ZoneId.systemDefault()).plusYears(1).toString())
                .recurrenceType(PERIODIC)
                .recurrenceFrequency(WEEKS)
                .recurrenceInterval(EVERY_PERIOD)
                .allowPartialTransfer(false)
                .locale(LOCALE)
                .dateFormat(ISO_DATE_FORMAT));
    }

    /** Opens another active savings account for the client that owns {@code existingSavingsId}. */
    public long openAnotherSavingsAccount(long existingSavingsId) {
        return createActiveSavingsAccount(savingsAccountClientId(existingSavingsId));
    }

    /** Reads the standing instructions Fineract holds for transfers out of {@code savingsId}. */
    public List<GetPageItemsStandingInstructionSwagger> standingInstructionsFrom(long savingsId) {
        GetStandingInstructionsResponse page = STANDING_INSTRUCTIONS.retrieveAllStandingInstructions(
                null, 0, STANDING_INSTRUCTION_PAGE_SIZE, STANDING_INSTRUCTION_ORDER, null, null, null,
                savingsAccountClientId(savingsId), null, null);
        List<GetPageItemsStandingInstructionSwagger> items = page == null || page.getPageItems() == null
                ? List.of()
                : List.copyOf(page.getPageItems());
        return items.stream()
                .filter(item -> item.getFromAccount() != null
                        && Long.valueOf(savingsId).equals(item.getFromAccount().getId()))
                .toList();
    }

    private long savingsAccountClientId(long savingsId) {
        return SAVINGS_ACCOUNTS.retrieveSavingsAccount(savingsId, null, null, null).getClientId();
    }

    /** Deposits {@code amount} on {@link #FIXED_DATE} and returns the id of the transaction. */
    public long depositToSavings(long savingsId, BigDecimal amount) {
        return SAVINGS_TRANSACTIONS.createSavingsAccountTransaction(savingsId,
                new PostSavingsAccountTransactionsRequest()
                        .transactionAmount(amount)
                        .transactionDate(FIXED_DATE)
                        .paymentTypeId(SEED_PAYMENT_TYPE_ID)
                        .locale(LOCALE)
                        .dateFormat(DATE_FORMAT),
                DEPOSIT_COMMAND).getResourceId();
    }

    /** Undoes a deposit made with {@link #depositToSavings}, as staff do for one booked by mistake. */
    public void undoDeposit(long savingsId, long transactionId) {
        SAVINGS_TRANSACTIONS.adjustSavingsAccountTransaction(savingsId, transactionId,
                new PostSavingsAccountBulkReversalTransactionsRequest()
                        .transactionAmount(BigDecimal.ZERO)
                        .transactionDate(FIXED_DATE)
                        .locale(LOCALE)
                        .dateFormat(DATE_FORMAT),
                UNDO_COMMAND);
    }

    /** Undoes a repayment made with {@link #repayLoan} on {@code date}. */
    public void undoRepayment(long loanId, long transactionId, LocalDate date) {
        LOAN_TRANSACTIONS.adjustLoanTransaction(loanId, transactionId,
                new PostLoansLoanIdTransactionsTransactionIdRequest()
                        .transactionAmount(BigDecimal.ZERO)
                        .transactionDate(date.toString())
                        .locale(LOCALE)
                        .dateFormat(ISO_DATE_FORMAT),
                UNDO_COMMAND);
    }

    /** Repays part of a loan on {@code date} and returns the id of the transaction. */
    public long repayLoan(long loanId, BigDecimal amount, LocalDate date) {
        return LOAN_TRANSACTIONS.handleCommandsLoanTransaction(loanId,
                new PostLoansLoanIdTransactionsRequest()
                        .transactionAmount(amount)
                        .transactionDate(date.toString())
                        .locale(LOCALE)
                        .dateFormat(ISO_DATE_FORMAT),
                REPAYMENT_COMMAND).getResourceId();
    }

    private long createActiveClient(String emailAddress) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        PostClientsRequest body = new PostClientsRequest()
                .officeId(HEAD_OFFICE_ID)
                .firstname(FIRST_NAME)
                .lastname(LAST_NAME_PREFIX + suffix)
                .emailAddress(emailAddress)
                .active(true)
                .activationDate(FIXED_DATE)
                .legalFormId(LEGAL_FORM_PERSON)
                .locale(LOCALE)
                .dateFormat(DATE_FORMAT);
        return CLIENTS.createClient(body).getClientId();
    }

    private long createActiveSavingsAccount(long clientId) {
        long productId = savingsProductId();
        PostSavingsAccountsRequest submit = new PostSavingsAccountsRequest()
                .clientId(clientId)
                .productId(productId)
                .submittedOnDate(FIXED_DATE)
                .locale(LOCALE)
                .dateFormat(DATE_FORMAT);
        long savingsId = SAVINGS_ACCOUNTS.submitSavingsApplication(submit).getSavingsId();
        SAVINGS_ACCOUNTS.handleCommandsSavingsAccount(savingsId,
                new PostSavingsAccountsAccountIdRequest()
                        .approvedOnDate(FIXED_DATE)
                        .locale(LOCALE)
                        .dateFormat(DATE_FORMAT),
                APPROVE_COMMAND);
        SAVINGS_ACCOUNTS.handleCommandsSavingsAccount(savingsId,
                new PostSavingsAccountsAccountIdRequest()
                        .activatedOnDate(FIXED_DATE)
                        .locale(LOCALE)
                        .dateFormat(DATE_FORMAT),
                ACTIVATE_COMMAND);
        return savingsId;
    }

    private long createActiveFixedDepositAccount(long clientId) {
        long productId = fixedDepositProductId();
        PostFixedDepositAccountsRequest submit = new PostFixedDepositAccountsRequest()
                .clientId(clientId)
                .productId(productId)
                .submittedOnDate(FIXED_DATE)
                .depositAmount(new BigDecimal("1000"))
                .depositPeriod(6)
                .depositPeriodFrequencyId(2L)
                .locale(LOCALE)
                .dateFormat(DATE_FORMAT);
        long accountId = FIXED_DEPOSIT_ACCOUNTS.createFixedDepositAccount(submit).getSavingsId();
        FIXED_DEPOSIT_ACCOUNTS.handleCommandsFixedDepositAccount(accountId,
                new PostFixedDepositAccountsAccountIdRequest()
                        .approvedOnDate(FIXED_DATE)
                        .locale(LOCALE)
                        .dateFormat(DATE_FORMAT),
                APPROVE_COMMAND);
        FIXED_DEPOSIT_ACCOUNTS.handleCommandsFixedDepositAccount(accountId,
                new PostFixedDepositAccountsAccountIdRequest()
                        .activatedOnDate(FIXED_DATE)
                        .locale(LOCALE)
                        .dateFormat(DATE_FORMAT),
                ACTIVATE_COMMAND);
        return accountId;
    }

    private long createActiveRecurringDepositAccount(long clientId) {
        long productId = recurringDepositProductId();
        PostRecurringDepositAccountsRequest submit = new PostRecurringDepositAccountsRequest()
                .clientId(clientId)
                .productId(productId)
                .submittedOnDate(FIXED_DATE)
                .depositAmount(new BigDecimal("500"))
                .depositPeriod(6)
                .depositPeriodFrequencyId(2)
                .mandatoryRecommendedDepositAmount(new BigDecimal("100"))
                .recurringFrequency(1)
                .recurringFrequencyType(2)
                .expectedFirstDepositOnDate(FIXED_DATE)
                .isCalendarInherited(false)
                .locale(LOCALE)
                .dateFormat(DATE_FORMAT);
        long accountId = RECURRING_DEPOSIT_ACCOUNTS.submitApplicationRecurringDepositAccount(submit).getSavingsId();
        RECURRING_DEPOSIT_ACCOUNTS.handleCommandsRecurringDepositAccount(accountId,
                new PostRecurringDepositAccountsAccountIdRequest()
                        .approvedOnDate(FIXED_DATE)
                        .locale(LOCALE)
                        .dateFormat(DATE_FORMAT),
                APPROVE_COMMAND);
        RECURRING_DEPOSIT_ACCOUNTS.handleCommandsRecurringDepositAccount(accountId,
                new PostRecurringDepositAccountsAccountIdRequest()
                        .activatedOnDate(FIXED_DATE)
                        .locale(LOCALE)
                        .dateFormat(DATE_FORMAT),
                ACTIVATE_COMMAND);
        return accountId;
    }

    private long createDisbursedLoanAccount(long clientId) {
        long productId = loanProductId();
        PostLoansRequest submit = new PostLoansRequest()
                .clientId(clientId)
                .productId(productId)
                .principal(new BigDecimal("10000"))
                .loanTermFrequency(5)
                .loanTermFrequencyType(2)
                .numberOfRepayments(5)
                .repaymentEvery(1)
                .repaymentFrequencyType(2)
                .interestRatePerPeriod(new BigDecimal("2"))
                .amortizationType(1)
                .interestType(1)
                .interestCalculationPeriodType(1)
                .transactionProcessingStrategyCode(TRANSACTION_PROCESSING_STRATEGY)
                .expectedDisbursementDate(FIXED_DATE)
                .submittedOnDate(FIXED_DATE)
                .loanType(LOAN_TYPE_INDIVIDUAL)
                .locale(LOCALE)
                .dateFormat(DATE_FORMAT);
        long loanId = LOANS.calculateOrSubmitLoanApplication(submit, null).getLoanId();
        LOANS.handleCommandsLoan(loanId,
                new PostLoansLoanIdRequest()
                        .approvedOnDate(FIXED_DATE)
                        .locale(LOCALE)
                        .dateFormat(DATE_FORMAT),
                APPROVE_COMMAND);
        LOANS.handleCommandsLoan(loanId,
                new PostLoansLoanIdRequest()
                        .actualDisbursementDate(FIXED_DATE)
                        .locale(LOCALE)
                        .dateFormat(DATE_FORMAT),
                DISBURSE_COMMAND);
        return loanId;
    }

    public long savingsProductId() {
        Long cached = cachedSavingsProductId;
        if (cached != null) {
            return cached;
        }
        synchronized (FineractSeeder.class) {
            if (cachedSavingsProductId != null) {
                return cachedSavingsProductId;
            }
            String suffix = UUID.randomUUID().toString().substring(0, 4).toUpperCase();
            PostSavingsProductsRequest body = new PostSavingsProductsRequest()
                    .name(SAVINGS_PRODUCT_NAME_PREFIX + suffix)
                    .shortName(suffix)
                    .currencyCode(USD)
                    .digitsAfterDecimal(4)
                    .nominalAnnualInterestRate(BigDecimal.valueOf(5.0))
                    .interestCompoundingPeriodType(4)
                    .interestPostingPeriodType(4)
                    .interestCalculationType(1)
                    .interestCalculationDaysInYearType(365)
                    .accountingRule(1)
                    .locale(LOCALE);
            long productId = SAVINGS_PRODUCTS.createSavingsProduct(body).getResourceId();
            cachedSavingsProductId = productId;
            return productId;
        }
    }

    public long secondarySavingsProductId() {
        Long cached = cachedSecondarySavingsProductId;
        if (cached != null) {
            return cached;
        }
        synchronized (FineractSeeder.class) {
            if (cachedSecondarySavingsProductId != null) {
                return cachedSecondarySavingsProductId;
            }
            String suffix = UUID.randomUUID().toString().substring(0, 4).toUpperCase();
            PostSavingsProductsRequest body = new PostSavingsProductsRequest()
                    .name(SAVINGS_PRODUCT_NAME_PREFIX + "ALT-" + suffix)
                    .shortName("A" + suffix.substring(0, 3))
                    .currencyCode(USD)
                    .digitsAfterDecimal(4)
                    .nominalAnnualInterestRate(BigDecimal.valueOf(3.5))
                    .interestCompoundingPeriodType(4)
                    .interestPostingPeriodType(4)
                    .interestCalculationType(1)
                    .interestCalculationDaysInYearType(365)
                    .accountingRule(1)
                    .locale(LOCALE);
            long productId = SAVINGS_PRODUCTS.createSavingsProduct(body).getResourceId();
            cachedSecondarySavingsProductId = productId;
            return productId;
        }
    }

    public SavingsAccountData getSavingsAccount(long savingsId) {
        return SAVINGS_ACCOUNTS.retrieveSavingsAccount(savingsId, null, null, null);
    }

    public long fixedDepositProductId() {
        Long cached = cachedFixedDepositProductId;
        if (cached != null) {
            return cached;
        }
        synchronized (FineractSeeder.class) {
            if (cachedFixedDepositProductId != null) {
                return cachedFixedDepositProductId;
            }
            String suffix = UUID.randomUUID().toString().substring(0, 4).toUpperCase(Locale.ROOT);
            PostFixedDepositProductsRequest body = new PostFixedDepositProductsRequest()
                    .name(FIXED_DEPOSIT_PRODUCT_NAME_PREFIX + suffix)
                    .shortName(suffix)
                    .description("Cucumber fixed deposit product")
                    .currencyCode(USD)
                    .digitsAfterDecimal(2)
                    .inMultiplesOf(0)
                    .interestCompoundingPeriodType(4)
                    .interestPostingPeriodType(4)
                    .interestCalculationType(1)
                    .interestCalculationDaysInYearType(365)
                    .accountingRule(1)
                    .depositAmount(new BigDecimal("1000"))
                    .minDepositTerm(1)
                    .minDepositTermTypeId(2)
                    .maxDepositTerm(12)
                    .maxDepositTermTypeId(2)
                    .preClosurePenalApplicable(false)
                    .locale(LOCALE)
                    .addChartsItem(new PostFixedDepositProductsCharts()
                            .fromDate(FIXED_DATE)
                            .dateFormat(DATE_FORMAT)
                            .locale(LOCALE)
                            .addChartSlabsItem(new PostFixedDepositProductsChartSlabs()
                                    .description("Base slab")
                                    .periodType(2)
                                    .fromPeriod(1)
                                    .toPeriod(12)
                                    .annualInterestRate(BigDecimal.valueOf(5.0))));
            long productId = FIXED_DEPOSIT_PRODUCTS.createFixedDepositProduct(body).getResourceId();
            cachedFixedDepositProductId = productId;
            return productId;
        }
    }

    public long recurringDepositProductId() {
        Long cached = cachedRecurringDepositProductId;
        if (cached != null) {
            return cached;
        }
        synchronized (FineractSeeder.class) {
            if (cachedRecurringDepositProductId != null) {
                return cachedRecurringDepositProductId;
            }
            String suffix = UUID.randomUUID().toString().substring(0, 4).toUpperCase(Locale.ROOT);
            PostRecurringDepositProductsRequest body = new PostRecurringDepositProductsRequest()
                    .name(RECURRING_DEPOSIT_PRODUCT_NAME_PREFIX + suffix)
                    .shortName(suffix)
                    .description("Cucumber recurring deposit product")
                    .currencyCode(USD)
                    .digitsAfterDecimal(2)
                    .inMultiplesOf(0)
                    .interestCompoundingPeriodType(4)
                    .interestPostingPeriodType(4)
                    .interestCalculationType(1)
                    .interestCalculationDaysInYearType(365)
                    .accountingRule(1)
                    .minDepositTerm(1)
                    .minDepositTermTypeId(2)
                    .maxDepositTerm(12)
                    .maxDepositTermTypeId(2)
                    .minDepositAmount(new BigDecimal("100"))
                    .depositAmount(new BigDecimal("500"))
                    .maxDepositAmount(new BigDecimal("10000"))
                    .preClosurePenalApplicable(false)
                    .isMandatoryDeposit(true)
                    .recurringFrequency(1)
                    .recurringFrequencyType(2)
                    .locale(LOCALE)
                    .addChartsItem(new PostRecurringDepositProductsCharts()
                            .fromDate(FIXED_DATE)
                            .dateFormat(DATE_FORMAT)
                            .locale(LOCALE)
                            .addChartSlabsItem(new PostRecurringDepositProductsChartSlabs()
                                    .description("Base slab")
                                    .periodType(2)
                                    .fromPeriod(1)
                                    .toPeriod(12)
                                    .annualInterestRate(BigDecimal.valueOf(5.0))));
            long productId = RECURRING_DEPOSIT_PRODUCTS.createRecurringDepositProduct(body).getResourceId();
            cachedRecurringDepositProductId = productId;
            return productId;
        }
    }

    public long loanProductId() {
        Long cached = cachedLoanProductId;
        if (cached != null) {
            return cached;
        }
        synchronized (FineractSeeder.class) {
            if (cachedLoanProductId != null) {
                return cachedLoanProductId;
            }
            String suffix = UUID.randomUUID().toString().substring(0, 4).toUpperCase();
            PostLoanProductsRequest body = new PostLoanProductsRequest()
                    .name(LOAN_PRODUCT_NAME_PREFIX + suffix)
                    .shortName(suffix)
                    .currencyCode(USD)
                    .digitsAfterDecimal(2)
                    .principal(BigDecimal.valueOf(10000.0))
                    .numberOfRepayments(5)
                    .repaymentEvery(1)
                    .repaymentFrequencyType(2L)
                    .interestRatePerPeriod(BigDecimal.valueOf(2.0))
                    .interestRateFrequencyType(2)
                    .amortizationType(1)
                    .interestType(1)
                    .interestCalculationPeriodType(1)
                    .transactionProcessingStrategyCode(TRANSACTION_PROCESSING_STRATEGY)
                    .accountingRule(1)
                    .daysInYearType(365)
                    .daysInMonthType(30)
                    .isInterestRecalculationEnabled(false)
                    .locale(LOCALE);
            long productId = LOAN_PRODUCTS.createLoanProduct(body).getResourceId();
            cachedLoanProductId = productId;
            return productId;
        }
    }

    private void ensureUsdCurrency() {
        CurrencyConfigurationData config = CURRENCIES.retrieveCurrencies();
        List<CurrencyData> selected = config.getSelectedCurrencyOptions();
        boolean usdEnabled = selected != null && selected.stream()
                .anyMatch(currency -> USD.equals(currency.getCode()));
        if (usdEnabled) {
            return;
        }
        List<String> codes = new ArrayList<>();
        if (selected != null) {
            selected.forEach(currency -> codes.add(currency.getCode()));
        }
        codes.add(USD);
        CURRENCIES.updateCurrencies(new CurrencyUpdateRequest().currencies(codes));
    }

    private long closureReasonCodeValueId() {
        Long cached = cachedClosureReasonCodeValueId;
        if (cached != null) {
            return cached;
        }
        synchronized (FineractSeeder.class) {
            if (cachedClosureReasonCodeValueId != null) {
                return cachedClosureReasonCodeValueId;
            }
            long codeId = findIdByName(CODES.retrieveAllCodes(), GetCodesResponse::getName, GetCodesResponse::getId,
                    CLIENT_CLOSURE_REASON_CODE);
            long reasonId = CODE_VALUES.retrieveAllCodeValues(codeId).stream()
                    .map(GetCodeValuesDataResponse::getId)
                    .findFirst()
                    .orElseGet(() -> CODE_VALUES.createCodeValue(codeId, new PostCodeValuesDataRequest()
                            .name(CLOSURE_REASON_NAME)
                            .position(1)).getSubResourceId());
            cachedClosureReasonCodeValueId = reasonId;
            return reasonId;
        }
    }

    private void attachPassportIdentifier(long clientId, String documentKey) {
        long passportId = resolvePassportCodeValueId();
        PostClientsClientIdIdentifiersRequest body = new PostClientsClientIdIdentifiersRequest()
                .documentTypeId(passportId)
                .documentKey(documentKey)
                .status(ACTIVE_STATUS);
        IDENTIFIERS.createClientIdentifier(clientId, body);
    }

    private long resolvePassportCodeValueId() {
        Long cached = cachedPassportCodeValueId;
        if (cached != null) {
            return cached;
        }
        synchronized (FineractSeeder.class) {
            if (cachedPassportCodeValueId != null) {
                return cachedPassportCodeValueId;
            }
            long codeId = findIdByName(CODES.retrieveAllCodes(), GetCodesResponse::getName, GetCodesResponse::getId,
                    CUSTOMER_IDENTIFIER_CODE);
            long passportId = findIdByName(CODE_VALUES.retrieveAllCodeValues(codeId),
                    GetCodeValuesDataResponse::getName, GetCodeValuesDataResponse::getId, PASSPORT_DOCUMENT_TYPE);
            cachedPassportCodeValueId = passportId;
            return passportId;
        }
    }

    private <T> long findIdByName(List<T> entries, Function<T, String> name, Function<T, Long> id, String target) {
        return entries.stream()
                .filter(entry -> target.equals(name.apply(entry)))
                .map(id)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Fineract entry not found: " + target));
    }

    static <T> T buildFeignClient(Class<T> apiType) {
        return Feign.builder()
                .contract(new SpringMvcContract())
                .client(new OkHttpClient())
                .encoder(new JacksonEncoder(OBJECT_MAPPER))
                .decoder(new JacksonDecoder(OBJECT_MAPPER))
                .requestInterceptor(new BasicAuthRequestInterceptor(USERNAME, PASSWORD))
                .requestInterceptor(tenantInterceptor())
                .target(apiType, BASE_URL);
    }

    private static RequestInterceptor tenantInterceptor() {
        return template -> template.header(FineractHeaders.TENANT_ID, TENANT);
    }
}
