import { TestBed, fakeAsync, tick } from '@angular/core/testing';
import { HttpTestingController } from '@angular/common/http/testing';
import { firstValueFrom, isObservable, of } from 'rxjs';
import { UrlTree } from '@angular/router';
import { AdminPage } from '../admin/admin.page';
import { I18n } from '../i18n/i18n.service';
import { AdminGuard, InboxItem, SupportDetail } from '../services/admin.service';
import { AuthService } from '../services/auth';
import { POLL_MS, SupportMessage } from '../services/support.service';
import { SupportPage } from './support.page';

const msg = (id: number, staff: boolean, text: string): SupportMessage => ({ id, staff, text, at: '2026-12-22T08:00:00Z' });
const is = (method: string, end: string) => (r: { url: string; method: string }) => r.method === method && r.url.endsWith(end);

describe('customer support', () => {
  beforeEach(() => TestBed.inject(I18n).set('en'));
  afterEach(() => localStorage.removeItem('lang'));

  it('shows a reply without a reload, and stops asking when the page is left', fakeAsync(() => {
    const fixture = TestBed.createComponent(SupportPage);
    const http = TestBed.inject(HttpTestingController);
    fixture.componentInstance.ionViewWillEnter();
    http.expectOne(is('GET', '/support')).flush({ messages: [msg(1, false, 'help')], closed: false });
    tick(POLL_MS);
    http.expectOne(is('GET', '/support')).flush({ messages: [msg(1, false, 'help'), msg(2, true, 'on it')], closed: false });
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('on it');
    expect(fixture.nativeElement.querySelectorAll('.mine').length).toBe(1);
    fixture.componentInstance.ionViewWillLeave();
    tick(POLL_MS * 2);
    http.expectNone(is('GET', '/support'));
  }));

  it('keeps what was written when it could not be sent', () => {
    const fixture = TestBed.createComponent(SupportPage);
    const http = TestBed.inject(HttpTestingController);
    fixture.detectChanges();
    const page = fixture.componentInstance;
    page.composer!.text = 'my plan is empty';
    page.composer!.send();
    http.expectOne(is('POST', '/support')).flush('', { status: 500, statusText: 'x' });
    expect(page.composer!.text).toBe('my plan is empty');
    expect(page.error).toBe(TestBed.inject(I18n).t('support.sendFailed'));
    page.composer!.send();
    http.expectOne(is('POST', '/support')).flush({ messages: [msg(1, false, 'my plan is empty')], closed: false });
    expect(page.composer!.text).toBe('');
    expect(page.messages.length).toBe(1);
  });

  it('lets an administrator answer, in the language the user writes in', () => {
    const fixture = TestBed.createComponent(AdminPage);
    const http = TestBed.inject(HttpTestingController);
    const page = fixture.componentInstance;
    const thread: InboxItem = { id: 7, login: 'a@example.com', preview: '在吗', lastMessageAt: '2026-12-22T08:00:00Z', unread: 1, waiting: true, closed: false, online: true };
    const detail: SupportDetail = { thread, messages: [msg(1, false, '在吗')], client: 'zh · 3.1.1 · ios', joinedAt: null, subscription: 'TRIAL', hasProfile: true };
    page.ionViewWillEnter();
    page.ionViewWillLeave();
    http.expectOne(is('GET', '/admin/support')).flush([thread]);
    page.open(thread);
    http.expectOne(is('GET', '/admin/support/7')).flush(detail);
    fixture.detectChanges();
    page.use('hello');
    expect(page.composer!.text).toMatch(/^你好/);
    page.composer!.send();
    const sent = http.expectOne(is('POST', '/admin/support/7/reply'));
    expect(sent.request.body.text).toMatch(/^你好/);
    sent.flush({ ...detail, messages: [...detail.messages, msg(2, true, '你好')] });
    expect(page.current!.messages.length).toBe(2);
    // an answer from before the reply does not take it away again
    http.expectOne(is('GET', '/admin/support/7')).flush(detail);
    expect(page.current!.messages.length).toBe(2);
  });

  it('lets only administrators into the console', async () => {
    const auth = TestBed.inject(AuthService);
    const identity = spyOn(auth, 'identity');
    const go = async (authorities: string[]) => {
      identity.and.returnValue(of({ authorities }));
      const r = TestBed.inject(AdminGuard).canActivate();
      return isObservable(r) ? firstValueFrom(r) : r;
    };
    expect(await go(['ROLE_USER', 'ROLE_ADMIN'])).toBeTrue();
    expect(await go(['ROLE_USER']) instanceof UrlTree).toBeTrue();
  });
});
