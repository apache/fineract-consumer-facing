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

import { type Page } from '@playwright/test';

import { expect, test } from '../support/fixtures';
import { JSON_CONTENT_TYPE } from './constants';

const LOAN_ID = 1;

async function mockResumedSession(page: Page): Promise<void> {
  await page.route('**/api/v1/authentication/refresh', (route) =>
    route.fulfill({
      status: 200,
      contentType: JSON_CONTENT_TYPE,
      body: JSON.stringify({ expiresAt: new Date(Date.now() + 15 * 60_000).toISOString() }),
    }),
  );
}

async function mockLoanDetail(page: Page, status: string): Promise<void> {
  const active = status === 'loanStatusType.active';
  await page.route(
    (url) => url.pathname === `/api/v1/loans/${LOAN_ID}`,
    (route) =>
      route.fulfill({
        status: 200,
        contentType: JSON_CONTENT_TYPE,
        body: JSON.stringify({
          id: LOAN_ID,
          accountNo: 'L-001',
          productName: 'Personal Loan',
          status,
          active,
          currency: 'USD',
          principalDisbursed: 1000,
          totalOutstanding: 800,
          interestOutstanding: 50,
          annualInterestRate: 12,
          ...(active && { nextDueAmount: 100, nextDueDate: '2026-09-01' }),
        }),
      }),
  );
  await page.route(
    (url) => url.pathname === `/api/v1/loans/${LOAN_ID}/charges`,
    (route) =>
      route.fulfill({ status: 200, contentType: JSON_CONTENT_TYPE, body: JSON.stringify([]) }),
  );
  await page.route(
    (url) => url.pathname === `/api/v1/loans/${LOAN_ID}/guarantors`,
    (route) =>
      route.fulfill({ status: 200, contentType: JSON_CONTENT_TYPE, body: JSON.stringify([]) }),
  );
  await page.route(
    (url) => url.pathname === `/api/v1/loans/${LOAN_ID}/transactions`,
    (route) =>
      route.fulfill({
        status: 200,
        contentType: JSON_CONTENT_TYPE,
        body: JSON.stringify({ content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 }),
      }),
  );
}

async function mockSavingsAccounts(page: Page): Promise<void> {
  await page.route(
    (url) => url.pathname === '/api/v1/savings',
    (route) =>
      route.fulfill({
        status: 200,
        contentType: JSON_CONTENT_TYPE,
        body: JSON.stringify([
          {
            id: 1,
            accountNo: 'S-001',
            productName: 'Basic Savings',
            status: 'ACTIVE',
            currency: 'USD',
          },
        ]),
      }),
  );
}

async function mockInitiate(page: Page): Promise<void> {
  await page.route('**/api/v1/transfers/initiate', (route) =>
    route.fulfill({
      status: 200,
      contentType: JSON_CONTENT_TYPE,
      body: JSON.stringify({ stepUpToken: 'tok', sentTo: 'a***@example.com' }),
    }),
  );
}

async function mockLoanTemplate(page: Page): Promise<void> {
  await page.route(
    (url) => url.pathname === '/api/v1/loans/template',
    (route) =>
      route.fulfill({
        status: 200,
        contentType: JSON_CONTENT_TYPE,
        body: JSON.stringify({
          productOptions: [{ id: 1, name: 'Personal Loan' }],
          productId: 1,
          principal: 1000,
          numberOfRepayments: 4,
          repaymentEvery: 1,
          interestRatePerPeriod: 2,
        }),
      }),
  );
}

async function fillRepayForm(page: Page): Promise<void> {
  await page.locator('ion-select[formControlName="fromAccountId"]').click();
  await page.getByRole('radio', { name: 'Basic Savings · S-001' }).click();
  await page.locator('ion-input[formControlName="amount"] input').fill('100');
  await page.getByRole('button', { name: 'Make payment' }).click();
}

test('loans route is guarded: redirects to /login when unauthenticated', async ({ page }) => {
  await page.goto('/loans');
  await expect(page).toHaveURL(/\/login$/);
});

test('loan detail: the make-a-payment button is hidden unless the loan is active', async ({
  page,
}) => {
  await mockResumedSession(page);
  await mockLoanDetail(page, 'loanStatusType.closed.obligations.met');

  await page.goto(`/loans/${LOAN_ID}`);

  await expect(page.getByText('L-001')).toBeVisible();
  await expect(page.getByRole('link', { name: 'Make a payment' })).toHaveCount(0);
});

test('loan detail: the next due payment is shown while there is one', async ({ page }) => {
  await mockResumedSession(page);
  await mockLoanDetail(page, 'loanStatusType.active');

  await page.goto(`/loans/${LOAN_ID}`);

  await expect(page.getByText('Next due: $100.00 on Sep 1, 2026')).toBeVisible();
});

test('loan detail: a repaid loan has no next due payment', async ({ page }) => {
  await mockResumedSession(page);
  await mockLoanDetail(page, 'loanStatusType.closed.obligations.met');

  await page.goto(`/loans/${LOAN_ID}`);

  await expect(page.getByText('L-001')).toBeVisible();
  await expect(page.getByText('Next due:')).toHaveCount(0);
});

test('loan detail: a late initial response cannot overwrite an applied filter', async ({
  page,
}) => {
  await mockResumedSession(page);
  await mockLoanDetail(page, 'loanStatusType.active');

  const initialResponse = Promise.withResolvers<void>();
  await page.route(
    (url) => url.pathname === `/api/v1/loans/${LOAN_ID}/transactions`,
    async (route) => {
      const size = Number(new URL(route.request().url()).searchParams.get('size'));
      if (size === 20) {
        await initialResponse.promise;
      }
      await route.fulfill({
        json: {
          content: [{ id: size, date: '2026-07-01', amount: size, currency: 'USD' }],
          page: 0,
          size,
          totalElements: 1,
          totalPages: 1,
        },
      });
    },
  );

  try {
    await page.goto(`/loans/${LOAN_ID}`);
    await page.locator('ion-input[formControlName="size"] input').fill('10');
    await page.getByRole('button', { name: 'Apply filter' }).click();
    await expect(page.getByText('$10.00', { exact: true })).toBeVisible();

    initialResponse.resolve();
    await page.waitForLoadState('networkidle');
    await expect(page.getByText('$10.00', { exact: true })).toBeVisible();
  } finally {
    initialResponse.resolve();
  }
});

test('loan apply: a submitted draft locks the submit button so no second application is filed', async ({
  page,
}) => {
  await mockResumedSession(page);
  await mockLoanTemplate(page);
  let submissions = 0;
  await page.route(
    (url) => url.pathname === '/api/v1/loans',
    (route) => {
      if (route.request().method() !== 'POST') {
        return route.fallback();
      }
      submissions += 1;
      return route.fulfill({
        status: 200,
        contentType: JSON_CONTENT_TYPE,
        body: JSON.stringify({ loanId: 23, resourceId: 23, clientId: 1 }),
      });
    },
  );

  await page.goto('/loans/apply');
  await expect(page.locator('ion-input[formControlName="principal"] input')).toHaveValue('1000');
  await page
    .locator('ion-input[formControlName="expectedDisbursementDate"] input')
    .fill('2026-09-01');
  await page.locator('ion-input[formControlName="submittedOnDate"] input').fill('2026-09-01');

  const submit = page.getByRole('button', { name: 'Submit application' });
  await submit.click();

  const draft = page.locator('ion-card', { hasText: 'Draft Application #23' });
  await expect(draft).toBeVisible();
  await expect(submit).toBeDisabled();

  await submit.click({ force: true });
  await expect(draft).toHaveCount(1);
  expect(submissions).toBe(1);
});

test('loan apply: the preview shows the amounts of every installment', async ({ page }) => {
  await mockResumedSession(page);
  await mockLoanTemplate(page);
  await page.route('**/api/v1/loans/schedule-preview', (route) =>
    route.fulfill({
      status: 200,
      contentType: JSON_CONTENT_TYPE,
      body: JSON.stringify({
        currency: 'USD',
        totalRepaymentExpected: 1060,
        periods: [
          { dueDate: '2026-09-01', totalDueForPeriod: 0, outstandingBalance: 1000 },
          {
            period: 1,
            dueDate: '2026-10-01',
            principalDue: 333.33,
            totalDueForPeriod: 353.33,
            outstandingBalance: 666.67,
          },
        ],
      }),
    }),
  );

  await page.goto('/loans/apply');
  await expect(page.locator('ion-input[formControlName="principal"] input')).toHaveValue('1000');
  await page
    .locator('ion-input[formControlName="expectedDisbursementDate"] input')
    .fill('2026-09-01');
  await page.locator('ion-input[formControlName="submittedOnDate"] input').fill('2026-09-01');
  await page.getByRole('button', { name: 'Preview schedule' }).click();

  const rows = page.locator('tr.cdk-row');
  await expect(rows.nth(0).locator('td')).toHaveText(['', '2026-09-01', '', '$0.00', '$1,000.00']);
  await expect(rows.nth(1).locator('td')).toHaveText([
    '1',
    '2026-10-01',
    '$333.33',
    '$353.33',
    '$666.67',
  ]);
});

test('logged-in: loan detail -> repay form -> OTP step-up -> confirm -> success', async ({
  page,
}) => {
  await mockResumedSession(page);
  await mockLoanDetail(page, 'loanStatusType.active');
  await mockSavingsAccounts(page);
  await mockInitiate(page);
  await page.route('**/api/v1/transfers/confirm', (route) =>
    route.fulfill({
      status: 200,
      contentType: JSON_CONTENT_TYPE,
      body: JSON.stringify({
        transferId: 200,
        fromAccountId: 1,
        toAccountId: LOAN_ID,
        amount: 100,
      }),
    }),
  );

  await page.goto(`/loans/${LOAN_ID}`);
  await page.getByRole('link', { name: 'Make a payment' }).click();

  await expect(page).toHaveURL(new RegExp(`/loans/${LOAN_ID}/repay$`));
  await fillRepayForm(page);

  const otpField = page.locator('ion-input[formControlName="otp"] input');
  await expect(otpField).toBeVisible();
  await otpField.fill('ABC123');
  await page.getByRole('button', { name: 'Verify' }).click();

  await expect(page.getByText(/payment complete/i)).toBeVisible();
});

test('wrong OTP: surfaces the ConsumerApiError snackbar and stays on the OTP step', async ({
  page,
}) => {
  await mockResumedSession(page);
  await mockLoanDetail(page, 'loanStatusType.active');
  await mockSavingsAccounts(page);
  await mockInitiate(page);
  await page.route('**/api/v1/transfers/confirm', (route) =>
    route.fulfill({
      status: 400,
      contentType: JSON_CONTENT_TYPE,
      body: JSON.stringify({ code: 'otp.invalid', defaultMessage: 'Invalid verification code' }),
    }),
  );

  await page.goto(`/loans/${LOAN_ID}/repay`);
  await fillRepayForm(page);

  const otpField = page.locator('ion-input[formControlName="otp"] input');
  await expect(otpField).toBeVisible();
  await otpField.fill('WRONG1');
  await page.getByRole('button', { name: 'Verify' }).click();

  await expect(page.getByText('Invalid verification code')).toBeVisible();
  await expect(otpField).toBeVisible();
});

test('loan detail: a reversed transaction is marked and its amounts are struck through', async ({
  page,
}) => {
  await mockResumedSession(page);
  await mockLoanDetail(page, 'loanStatusType.active');
  const repayment = { type: 'loanTransactionType.repayment', date: '2026-08-01', currency: 'USD' };
  await page.route(
    (url) => url.pathname === `/api/v1/loans/${LOAN_ID}/transactions`,
    (route) =>
      route.fulfill({
        status: 200,
        contentType: JSON_CONTENT_TYPE,
        body: JSON.stringify({
          content: [
            { ...repayment, id: 11, amount: 100, outstandingLoanBalance: 900, reversed: true },
            { ...repayment, id: 12, amount: 200, outstandingLoanBalance: 800, reversed: false },
          ],
          page: 0,
          size: 20,
          totalElements: 2,
          totalPages: 1,
        }),
      }),
  );

  await page.goto(`/loans/${LOAN_ID}`);

  const reversed = page.locator('tr.clickable', { hasText: '$100.00' });
  await expect(reversed).toContainText('Reversed');
  await expect(reversed.getByText('$100.00')).toHaveCSS('text-decoration-line', 'line-through');
  const valid = page.locator('tr.clickable', { hasText: '$200.00' });
  await expect(valid).not.toContainText('Reversed');
  await expect(valid.getByText('$200.00')).toHaveCSS('text-decoration-line', 'none');
});
