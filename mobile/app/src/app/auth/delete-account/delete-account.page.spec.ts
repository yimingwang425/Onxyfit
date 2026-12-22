import { ComponentFixture, TestBed } from '@angular/core/testing';
import { BillingService, BillingStatus } from '../../services/billing.service';
import { DeleteAccountPage } from './delete-account.page';

describe('DeleteAccountPage', () => {
  let component: DeleteAccountPage;
  let fixture: ComponentFixture<DeleteAccountPage>;

  beforeEach(() => {
    fixture = TestBed.createComponent(DeleteAccountPage);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('should create', () => {
    expect(component).toBeTruthy();
  });

  it('warns that a paid subscription goes on after the account is gone', () => {
    const status = TestBed.inject(BillingService).status;
    const shown = (s: Partial<BillingStatus>) => {
      status.set(s as BillingStatus);
      fixture.detectChanges();
      return !!fixture.nativeElement.querySelector('.subscription');
    };
    expect(shown({ status: 'TRIAL' })).toBeFalse();
    expect(shown({ status: 'ACTIVE', willRenew: true })).toBeTrue();
    expect(shown({ status: 'GRACE', willRenew: null })).toBeTrue();
    expect(shown({ status: 'ACTIVE', willRenew: false })).toBeFalse();
  });
});
