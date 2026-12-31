import { HttpTestingController } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { RegisterEmailPage } from './register-email.page';

describe('RegisterEmailPage', () => {
  let page: RegisterEmailPage;
  let fixture: ComponentFixture<RegisterEmailPage>;
  let http: HttpTestingController;
  let went: jasmine.Spy;
  const el = () => fixture.nativeElement as HTMLElement;
  const later = () => new Promise(r => setTimeout(r));
  const next = () => (el().querySelector('.button-area ion-button') as HTMLIonButtonElement).disabled;

  beforeEach(() => {
    fixture = TestBed.createComponent(RegisterEmailPage);
    page = fixture.componentInstance;
    http = TestBed.inject(HttpTestingController);
    went = spyOn(TestBed.inject(Router), 'navigateByUrl').and.resolveTo(true);
    fixture.detectChanges();
  });

  const send = async (email = 'a@example.com') => {
    page.form.patchValue({ email });
    page.agreed = true;
    const done = page.sendOtp();
    http.expectOne(r => r.url.includes('/check-email/')).flush(null);
    await later();
    return { done, req: http.expectOne(r => r.url.endsWith('/register/send-otp')) };
  };

  it('asks for a code while the app is only for people we know', async () => {
    http.expectOne(r => r.url.endsWith('/register/invite')).flush({ required: true });
    page.form.patchValue({ email: 'a@example.com' });
    page.agreed = true;
    fixture.detectChanges();
    expect(el().querySelector('.invite')).toBeTruthy();
    expect(next()).toBeTrue();
    page.form.patchValue({ invite: ' Lift 2027 Mango ' });
    fixture.detectChanges();
    expect(next()).toBeFalse();
    const { done, req } = await send();
    expect(req.request.body).toEqual({ email: 'a@example.com', invite: 'Lift 2027 Mango' });
    req.flush({ code: 'invite' }, { status: 403, statusText: 'x' });
    await done;
    expect(page.error).toBe(page.i18n.t('auth.inviteWrong'));
    expect(went).not.toHaveBeenCalled();
  });

  it('does not ask while anybody may register', async () => {
    http.expectOne(r => r.url.endsWith('/register/invite')).flush({ required: false });
    fixture.detectChanges();
    expect(el().querySelector('.invite')).toBeNull();
    const { done, req } = await send();
    req.flush({ message: 'otp_sent' });
    await done;
    expect(went).toHaveBeenCalledWith('/auth/register-verify');
  });

  it('asks for it after all when it could not find out before', async () => {
    http.expectOne(r => r.url.endsWith('/register/invite')).flush('', { status: 503, statusText: 'x' });
    const { done, req } = await send();
    req.flush({ code: 'invite' }, { status: 403, statusText: 'x' });
    await done;
    fixture.detectChanges();
    expect(el().querySelector('.invite')).toBeTruthy();
    expect(page.error).toBe(page.i18n.t('auth.inviteMissing'));
  });
});
