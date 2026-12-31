import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { provideIonicAngular } from '@ionic/angular/standalone';
import { AlertController, ActionSheetController } from '@ionic/angular';
import { PARTNER_IDS, PartnerId, Squad, SquadChat, SquadMessage, SquadService } from '../services/squad.service';
import { environment } from '../../environments/environment';
import { SquadArriveComponent } from './arrive.component';
import { INTRO } from './cast';
import { GREET } from './greet';
import { whoGreets } from './greeter.component';
import { FAST_MS, SLOW_MS, SquadChatPage } from './chat.page';
import { helpLines } from './help-card.component';
import { SquadNoteComponent } from './note.component';
import { SquadPage } from './squad.page';
import { CharacterId, drawBody, headArt, LOOKS, portrait, solve, STAND } from './rig';
import { Clip, Step } from './stage';
import { breakDue } from './time-spent';

const API = `${environment.apiUrl}/squad`;
const T0 = Date.parse('2026-12-28T10:00:00Z');

function msg(id: number, who: SquadMessage['who'], text: string, more: Partial<SquadMessage> = {}): SquadMessage {
  return { id, who, kind: 'act', text, payload: {}, read: true, at: new Date(T0 + id * 1000).toISOString(), ...more };
}
function chat(messages: SquadMessage[], more: Partial<SquadChat> = {}): SquadChat {
  return { messages, typing: false, stuck: false, left: 20, more: false, ...more };
}
const SQUAD: Squad = { partners: ['juno', 'kai'], muted: [], trainHour: 19, proactive: true, quietToday: false, left: 20, threads: [{ id: 'group', last: msg(3, 'kai', 'Mm.'), unread: 2, typing: false, kept: 0 }, { id: 'juno', last: null, unread: 0, typing: false, kept: 0 }], former: [], past: [] };

describe('Squad', () => {
  it('draws every introduction from start to end without a broken number', () => {
    for (const id of PARTNER_IDS) {
      const clip = new Clip({ cast: [id], steps: INTRO[id] });
      expect(clip.duration).toBeGreaterThan(1.5);
      expect(clip.duration).toBeLessThan(9);
      for (let i = 0; i <= 10; i++) expect(clip.render((clip.duration * i) / 10)).not.toMatch(/NaN|undefined/);
    }
  });

  it('plays the ceremony, the stones in the jar and the other things partners asked for', () => {
    const scenes: Step[][] = [
      [{ who: 'juno', do: 'climb', to: 'ladder' }, { who: 'juno', do: 'raise', obj: 'banner', text: '揭幕' }, { who: 'banner', do: 'cover', to: 'juno' }, { who: 'juno', do: 'open_arms', hold: 1 }],
      [{ who: 'juno', do: 'slide_kneel', to: 'ribbon' }, { who: 'juno', do: 'cut', to: 'ribbon', obj: 'scissors' }, { who: 'juno', do: 'wrap', obj: 'tape', to: 'trophy', fx: 'confetti' }],
      [{ who: 'kai', do: 'lower', obj: 'dumbbell', how: 'stuck' }, { who: 'kai', do: 'put_in', obj: 'pebble', to: 'jar' }, { who: 'kai', do: 'lower', obj: 'kettlebell' }, { who: 'kai', do: 'conduct', times: 3 }],
      [{ who: 'milo', do: 'train', obj: 'seated_row', times: 2 }, { who: 'milo', do: 'write', obj: 'notebook', text: '拉窗帘' }, { who: 'milo', do: 'close', obj: 'notebook' }, { who: 'milo', do: 'read', obj: 'notebook' }],
      [{ who: 'rhea', do: 'put_down', obj: 'coin', to: 'bench' }, { who: 'coin', do: 'spin' }, { who: 'rhea', do: 'stare', to: 'user' }, { who: 'rhea', do: 'blink' }, { who: 'rhea', do: 'measure', obj: 'level', to: 'water' }, { who: 'rhea', do: 'peel', obj: 'sticky', to: 'mirror' }],
      [{ who: 'noa', do: 'sit' }, { who: 'noa', do: 'tap_keys', obj: 'calculator', text: '2 + 1' }, { who: 'noa', do: 'lie' }],
    ];
    for (const steps of scenes) {
      const clip = new Clip({ cast: [steps[0].who as CharacterId], steps });
      expect(clip.problems).toEqual([]);
      for (let i = 0; i <= 20; i++) expect(clip.render((clip.duration * i) / 20)).not.toMatch(/NaN|undefined/);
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
    let http: HttpTestingController, thread: string;
    beforeEach(() => {
      thread = 'group';
      localStorage.setItem('lang', 'en');
      jasmine.clock().install();
      TestBed.configureTestingModule({
        imports: [SquadPage, SquadChatPage],
        providers: [
          provideRouter([]), provideHttpClient(), provideHttpClientTesting(), provideIonicAngular(),
          { provide: AlertController, useValue: {} }, { provide: ActionSheetController, useValue: {} },
          { provide: ActivatedRoute, useValue: { snapshot: { get paramMap() { return convertToParamMap({ thread }); }, queryParamMap: convertToParamMap({}) } } },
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

    it('checks in once with a tap and shows what a partner wrote, if anybody did', () => {
      const button = TestBed.createComponent(SquadArriveComponent), note = TestBed.createComponent(SquadNoteComponent);
      const see = () => (button.detectChanges(), note.detectChanges(), [button, note].map(f => f.nativeElement.textContent.trim()));
      const service = TestBed.inject(SquadService);
      const badge = { unread: 0, squad: true, arrivedAt: null as string | null, note: null as unknown };
      expect(see()).toEqual(['', '']);
      service.refreshUnread().subscribe();
      http.expectOne(`${API}/unread`).flush(badge);
      expect(see()).toEqual(["I'm here", '']);
      button.nativeElement.querySelector('button').click();
      http.expectOne(`${API}/arrived`).flush({ ...badge, arrivedAt: '2026-12-29T18:42:00' });
      expect(see()).toEqual(['Checked in 18:42', '']);
      jasmine.clock().tick(4001);
      http.expectOne(`${API}/unread`).flush({ unread: 1, squad: true, arrivedAt: '2026-12-29T18:42:00', note: { thread: 'kai', message: { id: 9, who: 'kai', kind: 'act', text: 'One slow one.', payload: {}, read: false, at: '2026-12-29T18:42:20' } } });
      expect(see()[1]).toContain('One slow one.');
      expect(note.nativeElement.querySelector('a').getAttribute('href')).toBe('/squad/kai');
      // it stops asking after a while, whether somebody wrote or not
      for (let i = 0; i < 40; i++) {
        jasmine.clock().tick(4000);
        http.match(`${API}/unread`).forEach(r => r.flush(badge));
      }
      jasmine.clock().tick(60_000);
      http.expectNone(`${API}/unread`);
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

    function openPage(squad: Partial<Squad>) {
      const f = TestBed.createComponent(SquadPage);
      f.detectChanges();
      f.componentInstance.ionViewWillEnter();
      http.expectOne(API).flush({ ...SQUAD, ...squad });
      f.detectChanges();
      f.componentInstance.ionViewWillLeave();
      return f.nativeElement as HTMLElement;
    }
    const line = (id: string, kept = 0) => ({ id, last: null, unread: 0, typing: false, kept });
    const PAST = { id: 'group-1', partners: ['milo', 'rhea'] as PartnerId[], from: '2026-11-01T10:00:00Z', to: '2026-12-01T10:00:00Z', sessions: 6 };

    it('a squad once formed is simply there, with nothing to choose, and with what is left of earlier ones', () => {
      const el = openPage({ threads: [line('group'), line('juno', 3), line('kai')], former: [line('milo')], past: [PAST] });
      expect(el.querySelector('h1')!.textContent).toBe('My squad');
      expect(el.querySelector('.cast')).toBeNull();
      expect(Array.from(el.querySelectorAll('.chats a')).map(a => a.getAttribute('href'))).toEqual(['/squad/group', '/squad/juno', '/squad/kai', '/coach', '/squad/milo', '/squad/group-1']);
      expect(el.querySelector('.kept')!.textContent).toContain('3 awards');
    });

    it('after disbanding, partners are chosen again and the old chats stay within reach', () => {
      const el = openPage({ partners: [], threads: [], former: [line('milo')], past: [PAST] });
      expect(el.querySelectorAll('.cast button').length).toBe(5);
      expect(Array.from(el.querySelectorAll('.chats a')).map(a => a.getAttribute('href'))).toEqual(['/squad/milo', '/squad/group-1']);
    });

    it('the group of a squad that is over can be read but not written in', () => {
      thread = 'group-1';
      const f = TestBed.createComponent(SquadChatPage);
      f.detectChanges();
      f.componentInstance.ionViewWillEnter();
      http.expectOne(API).flush({ ...SQUAD, past: [PAST] });
      http.expectOne(`${API}/threads/group-1`).flush(chat([msg(1, 'milo', 'Hm.', { payload: { options: ['Yes', 'No'] } })]));
      f.detectChanges();
      expect(f.nativeElement.querySelector('app-composer')).toBeNull();
      expect(f.nativeElement.querySelector('.options button').disabled).toBeTrue();
      expect(f.nativeElement.querySelector('.state.over').textContent).toContain('disbanded');
      jasmine.clock().tick(60_000);
      http.expectNone(`${API}/threads/group-1`);
      f.componentInstance.ionViewWillLeave();
    });

    it('older messages stay on the screen while new ones come in', async () => {
      const f = openChat(chat([msg(10, 'juno', 'c')], { more: true }));
      await f.componentInstance.earlier();
      http.expectOne(`${API}/threads/group?before=10`).flush(chat([msg(8, 'juno', 'a'), msg(9, 'user', 'b')], { more: false }));
      jasmine.clock().tick(SLOW_MS + 10);
      http.expectOne(`${API}/threads/group`).flush(chat([msg(10, 'juno', 'c'), msg(11, 'kai', 'd')], { more: true }));
      expect(f.componentInstance.messages().map(m => m.id)).toEqual([8, 9, 10, 11]);
      expect(f.componentInstance.more()).toBeFalse();
      f.componentInstance.ionViewWillLeave();
    });

    it('a tap bumps fists, and what a partner adds is stamped with the verdict', () => {
      const f = openChat(chat([msg(5, 'juno', '', { payload: { keep: 'Most Honest Rest Day', options: ["I'll take it", 'You keep it'], chosen: 'You keep it' } })]));
      expect(f.nativeElement.querySelector('app-keep-card').textContent).toContain('Most Honest Rest Day');
      expect(f.nativeElement.querySelector('app-keep-card b.no').textContent).toBe('You keep it');
      const fist = f.nativeElement.querySelector('.fist') as HTMLButtonElement;
      fist.click();
      f.detectChanges();
      expect(fist.classList).toContain('on');
      const req = http.expectOne(`${API}/threads/group/messages/5/fist`);
      expect(req.request.method).toBe('PUT');
      req.flush(null, { status: 503, statusText: 'x' });
      expect(f.componentInstance.messages()[0].payload.fist).toBeFalse();
      f.componentInstance.ionViewWillLeave();
    });

    it('a message that means danger shows the card, not a partner', () => {
      const f = openChat(chat([msg(1, 'user', '…'), msg(2, 'app', '', { payload: { danger: 'self_harm' } })]));
      expect(f.nativeElement.querySelector('app-squad-help a')).toBeTruthy();
      expect(f.nativeElement.querySelector('.said')).toBeNull();
      f.componentInstance.ionViewWillLeave();
    });
  });

  describe('the drawing', () => {
    const everyone = Object.keys(LOOKS) as CharacterId[];
    const shown = (k: CharacterId, pose: Partial<typeof STAND>) => drawBody(k, solve({ ...STAND, ...pose }, LOOKS[k]), 'calm').map(p => p.svg).join('');
    // What only the back of a head has: its hair, and no eyes or mouth
    const back = (k: CharacterId) => headArt(k, 'back', 'calm');

    // The owner likes the six as they are. Red here is a question, not a bug: was the change meant, and agreed? Then redraw
    // the pictures of docs/squad-characters.md, look at them next to the old ones, and put the new number here.
    it('draws the six as approved', () => {
      const looks = everyone.map(k => portrait(k) + portrait(k, 'strain') + [0, 40, 90, 180].map(yaw => shown(k, { yaw })).join('')).join('');
      const moves = PARTNER_IDS.map(k => { const c = new Clip({ cast: [k], steps: INTRO[k] }); return Array.from({ length: 12 }, (_, i) => c.render(c.duration * i / 12)).join(''); }).join('');
      let print = 0;
      for (const c of looks + moves) print = Math.imul(print ^ c.charCodeAt(0), 16777619) >>> 0;
      expect(print).withContext('the characters look different').toBe(277841328);
    });

    it('keeps the face in view however deep somebody bends towards us', () => {
      for (const k of everyone) for (const yaw of [-40, 0, 40]) for (let pitch = 0; pitch <= 100; pitch += 10) for (const headPitch of [-20, 0, 25]) expect(shown(k, { yaw, pitch, headPitch, hip: 50, back: 14 })).withContext(`${k} ${yaw} ${pitch} ${headPitch}`).not.toContain(back(k));
    });

    it('shows the back of the head only when somebody is turned away', () => {
      for (const k of everyone) { expect(shown(k, { yaw: 180 })).toContain(back(k)); expect(shown(k, { yaw: 100 })).not.toContain(back(k)); }
    });

    it('puts the head over the neck when somebody leans back', () => {
      for (const k of everyone) {
        const parts = drawBody(k, solve({ ...STAND, pitch: -30 }, LOOKS[k]), 'calm').sort((p, q) => p.z - q.z), head = parts.findIndex(p => p.svg.includes('translate(-50 -47)'));
        expect(parts[head - 1].svg).toContain('stroke="#fff"');
        expect(parts[head - 1].svg).toContain('<polyline');
      }
    });

    it('never flips an elbow or makes a hand vanish and reappear', () => {
      const acts: Step[][] = [
        [{ who: 'x', do: 'sit' }, { who: 'x', do: 'read', obj: 'notebook' }], [{ who: 'x', do: 'pick_up', obj: 'dumbbell' }, { who: 'x', do: 'put_down', obj: 'dumbbell' }],
        [{ who: 'x', do: 'drink', obj: 'water' }], [{ who: 'x', do: 'cover_eyes' }], [{ who: 'x', do: 'conduct' }], [{ who: 'x', do: 'raise', obj: 'trophy' }], [{ who: 'x', do: 'train', obj: 'press', times: 2 }],
      ] as unknown as Step[][];
      for (const k of everyone) for (const steps of acts) {
        const clip = new Clip({ cast: [k], steps: steps.map(s => ({ ...s, who: k })) }) as unknown as { length: number; rate: number; actors: unknown[]; bodyAt(a: unknown, t: number): { body: ReturnType<typeof solve> } };
        let was: ReturnType<typeof solve> | undefined;
        for (let t = 0; t < clip.length; t += clip.rate / 60) {
          const b = clip.bodyAt(clip.actors[0], t).body, far = (p: number[], q: number[]) => Math.hypot(p[0] - q[0], p[1] - q[1], p[2] - q[2]);
          if (was) for (const n of ['armL', 'armR'] as const) { const hand = far(b[n][2], was[n][2]), elbow = far(b[n][1], was[n][1]); expect(hand).withContext(`${k} ${steps[0].do} hand ${t}`).toBeLessThan(42); expect(elbow).withContext(`${k} ${steps[0].do} elbow ${t}`).toBeLessThan(26); }
          was = b;
        }
      }
    });

    it('lets somebody who sits bow and stay sitting, with the legs they sat down with', () => {
      const clip = new Clip({ cast: ['milo'], steps: [{ who: 'milo', do: 'sit' }, { who: 'milo', do: 'bow', to: 'user' }, { who: 'milo', do: 'say', to: 'user' }] }) as unknown as { actors: { pose: { hip: number } }[] };
      expect(clip.actors[0].pose.hip).toBeLessThan(30);
    });

    type Open = { length: number; actors: { pose: typeof STAND }[]; bodyAt(a: unknown, t: number): { body: ReturnType<typeof solve> }; propAt(n: string, t: number): { pos: number[] } };
    const open = (steps: Step[], who: CharacterId = 'juno') => new Clip({ cast: [who], steps }) as unknown as Open;

    it('jumps up on to a box and stays there, and lands on the floor otherwise', () => {
      expect(open([{ who: 'juno', do: 'jump', to: 'box' }, { who: 'juno', do: 'open_arms', to: 'user' }]).actors[0].pose.y).toBe(40);
      expect(open([{ who: 'juno', do: 'jump', times: 2 }]).actors[0].pose.y).toBe(0);
    });

    it('moves the plate of the leg press, and what stands on it, with the feet', () => {
      const clip = open([{ who: 'juno', do: 'put_down', obj: 'trophy', to: 'legpress' }, { who: 'juno', do: 'lie', to: 'legpress' }, { who: 'juno', do: 'train', obj: 'leg_press', times: 2 }, { who: 'juno', do: 'open_arms' }, { who: 'juno', do: 'say', to: 'user' }]);
      const height = Array.from({ length: 120 }, (_, i) => clip.propAt('trophy', clip.length * (.5 + i / 240)).pos[1]);
      expect(Math.max(...height) - Math.min(...height)).toBeGreaterThan(18);
      const { body } = clip.bodyAt(clip.actors[0], clip.length); // still in the seat, in profile, knees above the line from hip to foot
      expect(Math.abs(Math.sin(clip.actors[0].pose.yaw * Math.PI / 180))).toBeGreaterThan(.9);
      expect(clip.actors[0].pose.pitch).toBeLessThan(-20);
      for (const leg of [body.legL, body.legR]) expect(leg[1][1]).toBeGreaterThan((leg[0][1] + leg[2][1]) / 2);
    });

    it('tells Milo and Noa apart by how they stand, sit and walk, whatever they do', () => {
      const steps = (who: CharacterId): Step[] => [{ who, do: 'walk', to: 'mat' }, { who, do: 'sit', to: 'mat' }];
      const [milo, noa] = (['milo', 'noa'] as CharacterId[]).map(who => open(steps(who), who).actors[0].pose);
      expect(noa.headPitch - milo.headPitch).toBeGreaterThan(20); // one looks straight ahead, the other's head hangs
      expect(milo.footL[2]).toBeLessThan(0); // on the shins
      expect(noa.footL[2]).toBeGreaterThan(40); // legs flung out
      const lift = (who: CharacterId) => { const c = open([{ who, do: 'walk', to: 'right' }, { who, do: 'walk', to: 'right' }], who); return Math.max(...Array.from({ length: 200 }, (_, i) => c.bodyAt(c.actors[0], c.length * i / 200).body.legL[2][1])); };
      expect(lift('milo')).toBeGreaterThan(lift('noa') + 12);
    });

    it('knows every newer move, and leaves nobody bent into the floor', () => {
      const moves: Omit<Step, 'who'>[] = [{ do: 'tread' }, { do: 'pace_out', to: 'box' }, { do: 'crawl', to: 'bench' }, { do: 'scoot', to: 'box' }, { do: 'drag', obj: 'stool', to: 'box' }, { do: 'curl_up' }, { do: 'flop', to: 'bench' }, { do: 'slide_down', to: 'box' }, { do: 'feet_up', to: 'box' },
        { do: 'mimic', to: 'rack' }, { do: 'look_under', to: 'mat' }, { do: 'listen', to: 'floor' }, { do: 'reach', to: 'clock' }, { do: 'take', obj: 'wall_clock' }, { do: 'hold_knees' }, { do: 'tense' }, { do: 'embrace' }, { do: 'on_lap', obj: 'laptop' }, { do: 'stroke', to: 'rack' }, { do: 'pat_down' }, { do: 'pockets' }];
      for (const who of ['milo', 'noa', 'juno'] as CharacterId[]) for (const move of moves) for (const down of ['sit', 'lie']) {
        const clip = new Clip({ cast: [who], steps: [{ who, do: down }, { who, do: 'sigh' }, { who, ...move }, { who, do: 'yawn' }] });
        expect(clip.problems).withContext(`${who} ${move.do}`).toEqual([]);
        for (let i = 0; i <= 12; i++) expect(clip.render(clip.duration * i / 12)).withContext(`${who} ${move.do}`).not.toContain('NaN');
      }
      const lying = open([{ who: 'noa', do: 'lie', how: 'face_down' }, { who: 'noa', do: 'sigh' }], 'noa');
      expect(lying.bodyAt(lying.actors[0], lying.length).body.head[1]).toBeGreaterThan(0);
    });

    it('finds the clock on the wall until somebody takes it down, and skips a step it cannot play', () => {
      const clip = new Clip({ cast: ['milo'], steps: [{ who: 'milo', do: 'bow', to: 'wall_clock' }, { who: 'milo', do: 'straighten', to: 'wall_clock' }, { who: 'milo', do: 'take', obj: 'wall_clock' }, { who: 'milo', do: 'lower', obj: 'wall_clock' }] });
      expect(clip.problems).toEqual([]);
      expect(new Clip({ cast: ['noa'], steps: [{ who: 'noa', do: 'scoot', to: 'nowhere' }, { who: 'noa', do: 'yawn' }] }).duration).toBeGreaterThan(1);
    });

    it('puts what was on the lap down before standing up', () => {
      const clip = open([{ who: 'noa', do: 'sit' }, { who: 'noa', do: 'on_lap', obj: 'laptop' }, { who: 'noa', do: 'train', obj: 'row', times: 1 }], 'noa');
      expect(clip.propAt('laptop', clip.length).pos[1]).toBeLessThan(30);
    });

    it('takes up a weight from the seat, and nobody lifts with a laptop in one hand', () => {
      const curl = open([{ who: 'milo', do: 'sit', to: 'stool' }, { who: 'milo', do: 'pick_up', obj: 'dumbbell' }, { who: 'milo', do: 'train', obj: 'curl', times: 1 }], 'milo');
      expect(curl.actors[0].pose.hip).toBeLessThan(45);
      const lift = open([{ who: 'noa', do: 'hold', obj: 'laptop' }, { who: 'noa', do: 'train', obj: 'deadlift', times: 1 }], 'noa');
      expect(lift.propAt('laptop', lift.length).pos[1]).toBeLessThan(30);
    });

    it('starts the legs under the shirt when somebody stands, walks or lowers themselves in front of us', () => {
      for (const k of everyone) for (const yaw of [-35, 0, 35]) for (const pose of [{}, { hip: 60, back: 6 }, { footL: [12, 14, 16], footR: [-12, 4, -10] }] as Partial<typeof STAND>[]) {
        const parts = drawBody(k, solve({ ...STAND, yaw, ...pose }, LOOKS[k]), 'calm').sort((p, q) => p.z - q.z).map(p => p.svg);
        const shirt = parts.findIndex(q => q.includes(`<polygon`) && q.includes(LOOKS[k].top)), legs = parts.map((q, i) => /^<polyline[^>]*stroke="#fff"[^>]*linejoin/.test(q) ? i : -1).filter(i => i >= 0);
        expect(legs.length).withContext(k).toBe(2);
        for (const i of legs) expect(i).withContext(`${k} ${yaw}`).toBeLessThan(shirt);
      }
    });
  });

  describe('on the first screen', () => {
    it('is somebody else every time', () => {
      for (const last of PARTNER_IDS) for (const r of [0, 0.3, 0.6, 0.99]) expect(whoGreets(() => r, last)).not.toBe(last);
      expect(new Set([0, 0.2, 0.4, 0.6, 0.8].map(r => whoGreets(() => r, null))).size).toBe(5);
      localStorage.removeItem('greeted_by');
    });

    it('can play every part, and each begins where the last one ended', () => {
      type Inside = { rate: number; actors: { pose: typeof STAND; sample(t: number): typeof STAND }[]; length: number };
      for (const who of PARTNER_IDS) {
        const { enter, idle, poked } = GREET[who], ledge = { x: 40, under: 300, top: 345 }, clip = (steps: Step[]) => new Clip({ cast: [who], steps, ledge });
        const start = clip(enter), parts = [start, clip(idle), clip(poked)], inside = (c: Clip) => c as unknown as Inside;
        // up at the logo to begin with, down on the button within a few seconds
        expect(inside(start).actors[0].sample(0).y).withContext(who).toBeGreaterThan(100);
        expect(inside(start).actors[0].pose.y).withContext(who).toBe(0);
        expect(start.hits[0]).withContext(who).toBeLessThan(4);
        // nobody goes head first through the button
        for (let t = start.hits[0] - 0.12; t < start.hits[0] + 0.3; t += 0.02) expect(Math.abs(inside(start).actors[0].sample(t * inside(start).rate).tilt)).withContext(who).toBeLessThan(who === 'noa' ? 100 : 1);
        expect(start.left).withContext(who).toBeGreaterThan(0);
        for (const p of parts) {
          expect(p.problems).withContext(who).toEqual([]);
          expect(p.figures(p.duration / 2)).withContext(who).not.toMatch(/NaN|undefined/);
          const end = inside(p).actors[0].pose;
          for (const next of parts.slice(1)) {
            const at = inside(next).actors[0].sample(0);
            for (const k of ['x', 'yaw', 'hip', 'pitch', 'tilt', 'side'] as const) expect(k === 'yaw' ? Math.abs(Math.sin((at.yaw - end.yaw) * Math.PI / 360)) * 100 : Math.abs(at[k] - end[k])).withContext(`${who} ${k}`).toBeLessThan(9);
            for (const k of ['handL', 'handR', 'footL', 'footR'] as const) expect(Math.hypot(...at[k].map((v, i) => v - end[k][i]))).withContext(`${who} ${k}`).toBeLessThan(14);
          }
        }
        // they show the button: something comes down on it on the way in
        expect(start.hits.length).withContext(who).toBeGreaterThan(0);
        expect(Math.max(...start.hits)).withContext(who).toBeLessThan(start.duration);
      }
    });
  });
});
