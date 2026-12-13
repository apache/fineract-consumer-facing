# Licensed to the Apache Software Foundation (ASF) under one
# or more contributor license agreements.  See the NOTICE file
# distributed with this work for additional information
# regarding copyright ownership.  The ASF licenses this file
# to you under the Apache License, Version 2.0 (the
# "License"); you may not use this file except in compliance
# with the License.  You may obtain a copy of the License at
#
#   http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing,
# software distributed under the License is distributed on an
# "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
# KIND, either express or implied.  See the License for the
# specific language governing permissions and limitations
# under the License.

Feature: Consumer loan reads

  Background:
    Given a logged-in loans customer with seeded accounts

  Scenario: List my loan accounts
    When I list my loan accounts
    Then the loan list contains my seeded loan account

  Scenario: Get my loan account by id
    When I get my seeded loan account
    Then my loan account details are returned

  Scenario: The next due payment of a disbursed loan is its first installment
    When I get my seeded loan account
    Then the next due payment is the first installment

  Scenario: A loan that is not disbursed yet has no next due payment
    Given I have applied for another loan
    When I get the loan I applied for
    Then there is no next due payment

  Scenario: My loan transactions are listed newest first across pages
    Given my loan account has repayments, the earliest of them booked last
    When I page through my loan account transactions
    Then every transaction is listed once, newest first
    And a date range lists them in the same order

  Scenario: Listing loans without a session is rejected
    When I list loan accounts without a session
    Then the loan request is rejected as unauthorized

  Scenario: A repayment the bank has undone is marked as reversed
    Given my loan account has a repayment
    And the bank has undone the repayment
    When I list my loan account transactions
    Then only the undone repayment is marked as reversed

  Scenario: A repayment Fineract has booked again is marked as reversed
    Given my loan account has a repayment
    And the bank has added a repayment with an earlier date
    When I list my loan account transactions
    Then the repayment is listed once as reversed and once as valid

  Scenario: Reading another client's loan account is denied
    Given another client owns a loan account
    When I get the other client's loan account
    Then the loan request is denied as forbidden

  Scenario: A schedule preview lists the installments in order, with their principal to the cent
    When I preview the schedule of 10,000 in three installments
    Then the installments follow the disbursement in order and repay 3,333.33, 3,333.33 and 3,333.34

  Scenario: Submitting the same loan application twice with one idempotency key creates one loan
    When I submit a loan application twice with the same idempotency key
    Then both submissions return the same loan id
    And I have exactly one more loan account

  Scenario: Submitting a loan application without an idempotency key is rejected
    When I submit a loan application without an idempotency key
    Then the loan submission is rejected for the missing idempotency key

