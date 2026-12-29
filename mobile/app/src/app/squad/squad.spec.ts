import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { provideIonicAngular } from '@ionic/angular/standalone';
import { AlertController, ActionSheetController } from '@ionic/angular';
import { PARTNER_IDS, Squad, SquadChat, SquadMessage } from '../services/squad.service';
import { environment } from '../../environments/environment';
import { INTRO } from './cast';
import { FAST_MS, SquadChatPage } from './chat.page';
import { helpLines } from './help-card.component';
import { SquadPage } from './squad.page';
import { Clip } from './stage';
import { breakDue } from './time-spent';

const API = `${environment.apiUrl}/squad`;
const T0 = Date.parse('2026-12-28T10:00:00Z');

function msg(id: number, who: SquadMessage['who'], text: string, more: Partial<SquadMessage> = {}): SquadMessage {
  return { id, who, kind: 'act', text, payload: {}, read: true, at: new Date(T0 + id * 1000).toISOString(), ...more };
}
function chat(messages: SquadMessage[], more: Partial<SquadChat> = {}): SquadChat {
  return { messages, typing: false, stuck: false, left: 20, ...more };
}
const SQUAD: Squad = { partners: ['juno', 'kai'], muted: [], trainHour: 19, proactive: true, quietToday: false, left: 20, threads: [{ id: 'group', last: msg(3, 'kai', 'Mm.'), unread: 2, typing: false }, { id: 'juno', last: null, unread: 0, typing: false }] };

describe('Squad', () => {
  it('draws every introduction from start to end without a broken number', () => {
    for (const id of PARTNER_IDS) {
      const clip = new Clip({ cast: [id], steps: INTRO[id] });
      expect(clip.duration).toBeGreaterThan(1.5);
      expect(clip.duration).toBeLessThan(9);
      for (let i = 0; i <= 10; i++) expect(clip.render((clip.duration * i) / 10)).not.toMatch(/NaN|undefined/);
    }
  });

  it('never lets words from outside become markup in a picture', () => {
    const clip = new Clip({ cast: ['kai'], steps: [{ who: 'kai', do: 'write', to: 'board', text: '<img src=x>' }], board: '<script>' });
    for (let i = 0; i <= 10; i++) expect(clip.render((clip.duration * i) / 10)).not.toMatch(/<img|<script/);
  });

  it('gives a number for where the phone is, and a finder elsewhere', () => {
    expect(helpLines('Asia/Shanghai', 'CN').talk[0].tel).toBe('12356');
    expect(helpLines('Asia/Singapore', 'SG').urgent).toBe('995');
    expect(helpLines('America/Bogota', 'CO').talk[0].url).toContain('findahelpline');
    expect(helpLines('Europe/Paris', 'FR').urgent).toBe('');
  });

  it('suggests a break after two hours on end, not after two hours in pieces', () => {
    const kept = new Map<string, string>();
    const store = { getItem: (k: string) => kept.get(k) ?? null, setItem: (k: string, v: string) => void kept.set(k, v) };
    const minutes = (from: number, n: number) => Array.from({ length: n }, (_, i) => breakDue(T0 + (from + i) * 60_000, store)).filter(Boolean).length;
    expect(minutes(0, 100)).toBe(0);
    expect(minutes(130, 100)).toBe(0);
    expect(minutes(230, 30)).toBe(1);
  });

  describe('pages', () => {
    let http: HttpTestingController;
    beforeEach(() => {
      localStorage.setItem('lang', 'en');
      jasmine.clock().install();
      TestBed.configureTestingModule({
        imports: [SquadPage, SquadChatPage],
        providers: [
          provideRouter([]), provideHttpClient(), provideHttpClientTesting(), provideIonicAngular(),
          { provide: AlertController, useValue: {} }, { provide: ActionSheetController, useValue: {} },
          { provide: ActivatedRoute, useValue: { snapshot: { paramMap: convertToParamMap({ thread: 'group' }), queryParamMap: convertToParamMap({}) } } },
        ],
      });
      http = TestBed.inject(HttpTestingController);
    });
    afterEach(() => jasmine.clock().uninstall());

    function openChat(c: SquadChat) {
      const f = TestBed.createComponent(SquadChatPage);
      f.detectChanges();
      f.componentInstance.ionViewWillEnter();
      http.expectOne(API).flush(SQUAD);
      http.expectOne(`${API}/threads/group`).flush(c);
      f.detectChanges();
      return f;
    }

    it('offers the five partners when there is no squad, and at most two', () => {
      const f = TestBed.createComponent(SquadPage);
      f.detectChanges();
      f.componentInstance.ionViewWillEnter();
      http.expectOne(API).flush(null, { status: 204, statusText: 'No Content' });
      f.detectChanges();
      expect(f.nativeElement.querySelectorAll('.cast button').length).toBe(5);
      expect(f.nativeElement.querySelector('.primary').disabled).toBeTrue();
      f.componentInstance.pick('juno');
      f.componentInstance.pick('kai');
      f.componentInstance.pick('noa');
      expect(f.componentInstance.chosen()).toEqual(['kai', 'noa']);
      f.componentInstance.save();
      const req = http.expectOne(r => r.method === 'POST' && r.url === API);
      expect(req.request.body.partners).toEqual(['kai', 'noa']);
      expect(req.request.body.zone).toBeTruthy();
      f.componentInstance.ionViewWillLeave();
    });

    it('shows words, then the picture when it is ready, asking often meanwhile', () => {
      const f = openChat(chat([msg(1, 'user', 'hi'), msg(2, 'juno', 'Watch this.', { payload: { drawing: true } })]));
      expect(f.nativeElement.querySelector('.drawing')).toBeTruthy();
      expect(f.nativeElement.querySelector('.tick').textContent).toContain('Read');
      jasmine.clock().tick(FAST_MS + 10);
      http.expectOne(`${API}/threads/group`).flush(chat([msg(1, 'user', 'hi'), msg(2, 'juno', 'Watch this.', { payload: { steps: INTRO.juno } })]));
      f.detectChanges();
      expect(f.nativeElement.querySelector('.drawing')).toBeNull();
      expect(f.nativeElement.querySelector('app-squad-scene svg').innerHTML).toContain('<');
      f.componentInstance.ionViewWillLeave();
    });

    it('sends a tapped option once, with the message it answers', () => {
      const f = openChat(chat([msg(5, 'juno', 'Bet?', { payload: { options: ['Deal', 'Not this time'], bet: { on: 'x', forfeit: 'y' } } })]));
      const button = f.nativeElement.querySelector('.options button') as HTMLButtonElement;
      button.click();
      button.click();
      const req = http.expectOne(r => r.method === 'POST');
      expect(req.request.body).toEqual({ text: 'Deal', reply: 5 });
      req.flush(chat([msg(5, 'juno', 'Bet?', { payload: { options: ['Deal', 'Not this time'], chosen: 'Deal' } }), msg(6, 'user', 'Deal')]));
      f.detectChanges();
      expect(f.nativeElement.querySelector('.options button').disabled).toBeTrue();
      f.componentInstance.ionViewWillLeave();
    });

    it('an answer to an older question never takes a new message off the screen', () => {
      const f = openChat(chat([msg(1, 'juno', 'Hi')], { typing: true }));
      jasmine.clock().tick(FAST_MS + 10);
      const old = http.expectOne(r => r.method === 'GET');
      f.componentInstance.send('hello');
      http.expectOne(r => r.method === 'POST').flush(chat([msg(1, 'juno', 'Hi'), msg(2, 'user', 'hello', { read: false })], { typing: true }));
      old.flush(chat([msg(1, 'juno', 'Hi')]));
      expect(f.componentInstance.messages().length).toBe(2);
      f.componentInstance.ionViewWillLeave();
    });

    it('keeps what was typed when it could not be sent', () => {
      const f = openChat(chat([]));
      const composer = f.debugElement.query(d => d.name === 'app-composer').componentInstance;
      composer.text = 'hello';
      f.componentInstance.send('hello');
      http.expectOne(r => r.method === 'POST').flush(null, { status: 503, statusText: 'x' });
      f.detectChanges();
      expect(composer.text).toBe('hello');
      expect(f.nativeElement.querySelector('.error').textContent).toContain('Not sent');
      f.componentInstance.ionViewWillLeave();
    });

    it('a message that means danger shows the card, not a partner', () => {
      const f = openChat(chat([msg(1, 'user', '…'), msg(2, 'app', '', { payload: { danger: 'self_harm' } })]));
      expect(f.nativeElement.querySelector('app-squad-help a')).toBeTruthy();
      expect(f.nativeElement.querySelector('.said')).toBeNull();
      f.componentInstance.ionViewWillLeave();
    });
  });
});
