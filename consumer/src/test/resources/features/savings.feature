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

Feature: Consumer savings reads and applications

  Background:
    Given a logged-in savings customer with seeded accounts

  Scenario: List my savings accounts
    When I list my savings accounts
    Then the savings list contains my seeded savings account

  Scenario: Get my savings account by id
    When I get my seeded savings account
    Then my savings account details are returned

  Scenario: Savings amounts carry a currency
    Given my savings account has a deposit
    When I get my seeded savings account
    And I list my savings account charges
    And I list my savings account transactions
    Then the savings amounts carry a currency

  Scenario: A deposit the bank has undone is marked as reversed
    Given my savings account has a deposit
    And my savings account has a deposit that the bank has undone
    When I list my savings account transactions
    Then only the undone deposit is marked as reversed

  Scenario: Listing savings without a session is rejected
    When I list savings accounts without a session
    Then the savings request is rejected as unauthorized

  Scenario: Reading another client's savings account is denied
    Given another client owns a savings account
    When I get the other client's savings account
    Then the savings request is denied as forbidden

  Scenario: Submitting the same savings application twice with one idempotency key creates one account
    When I submit a savings application twice with the same idempotency key
    Then both savings submissions return the same savings id
    And I have exactly one more savings account

  Scenario: Submitting a savings application without an idempotency key is rejected
    When I submit a savings application without an idempotency key
    Then the savings submission is rejected for the missing idempotency key

  Scenario: Modifying a pending savings application
    Given I have submitted a savings application
    When I modify my pending savings application
    Then the savings application is updated successfully
    And the savings application reflects the modified values

  Scenario: Modifying the same pending savings application twice with one idempotency key is idempotent
    Given I have submitted a savings application
    When I modify my pending savings application twice with the same idempotency key
    Then both savings modifications return the same result
    And the savings application reflects the modified values

  Scenario: Withdrawing a pending savings application
    Given I have submitted a savings application
    When I withdraw my pending savings application
    Then the savings application is withdrawn successfully
    And the savings account status is withdrawn by applicant

  Scenario: Withdrawing the same pending savings application twice with one idempotency key is idempotent
    Given I have submitted a savings application
    When I withdraw my pending savings application twice with the same idempotency key
    Then both savings withdrawals return the same result
    And the savings account status is withdrawn by applicant

  Scenario: Modifying another client's savings account is forbidden
    Given another client owns a savings account
    When I modify the other client's savings account
    Then the savings command is denied as forbidden
    And the foreign savings account remains unchanged

  Scenario: Withdrawing another client's savings account is forbidden
    Given another client owns a savings account
    When I withdraw the other client's savings account
    Then the savings command is denied as forbidden
    And the foreign savings account remains unchanged

  Scenario: Withdrawing an active savings account is rejected
    When I withdraw my active savings account
    Then the savings command is rejected as invalid

  Scenario: Withdrawing an already-withdrawn savings application is rejected
    Given I have submitted a savings application
    And I withdraw my pending savings application
    When I withdraw my pending savings application again
    Then the savings command is rejected as invalid
