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

import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { CurrencyPipe, DatePipe } from '@angular/common';
import { ActivatedRoute, RouterLink } from '@angular/router';
import {
  IonButton,
  IonCard,
  IonCardContent,
  IonCardHeader,
  IonCardSubtitle,
  IonCardTitle,
} from '@ionic/angular/standalone';
import { TranslatePipe } from '../../core/adapters';
import { StatusBadgeComponent } from '../../shared/ui/status-badge.component';
import { SavingsStore } from './savings.store';

@Component({
  selector: 'app-savings-transaction',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    IonButton,
    IonCard,
    IonCardContent,
    IonCardHeader,
    IonCardSubtitle,
    IonCardTitle,
    RouterLink,
    DatePipe,
    CurrencyPipe,
    TranslatePipe,
    StatusBadgeComponent,
  ],
  template: `
    @if (store.selectedTransaction(); as tx) {
      <ion-card>
        <ion-card-header>
          <ion-card-title>{{
            'common.transaction.title' | appTranslate: { id: tx.id }
          }}</ion-card-title>
          <ion-card-subtitle>
            {{ tx.date | date: 'mediumDate' }}
            @if (tx.reversed) {
              <app-status-badge status="common.transaction.reversed" />
            }
          </ion-card-subtitle>
        </ion-card-header>
        <ion-card-content>
          <p>{{ 'savings.transaction.typeLabel' | appTranslate }} {{ tx.type | appTranslate }}</p>
          <p>
            {{ 'savings.transaction.amountLabel' | appTranslate }}
            {{ tx.amount | currency: tx.currency }}
          </p>
          <p>
            {{ 'savings.transaction.runningBalanceLabel' | appTranslate }}
            {{ tx.runningBalance | currency: tx.currency }}
          </p>
          <div class="card-actions">
            <ion-button fill="outline" [routerLink]="['/savings', savingsId]">
              {{ 'common.action.backToAccount' | appTranslate }}
            </ion-button>
          </div>
        </ion-card-content>
      </ion-card>
    }
  `,
  styleUrls: ['../../shared/css/transaction-page.scss'],
  styles: `
    .card-actions {
      margin-top: 1rem;
    }
  `,
})
export class SavingsTransactionComponent {
  private readonly route = inject(ActivatedRoute);
  protected readonly store = inject(SavingsStore);

  protected readonly savingsId = Number(this.route.snapshot.paramMap.get('savingsId'));

  constructor() {
    const transactionId = Number(this.route.snapshot.paramMap.get('transactionId'));
    this.store.loadTransaction(this.savingsId, transactionId);
  }
}
