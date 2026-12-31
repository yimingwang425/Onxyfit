import { TestBed } from '@angular/core/testing';
import { TempoPacer } from './tempo-pacer';

describe('TempoPacer', () => {
  let pacer: TempoPacer;

  beforeEach(() => {
    jasmine.clock().install();
    localStorage.setItem('tempo_voice', '0');
    TestBed.configureTestingModule({});
    pacer = TestBed.inject(TempoPacer);
    pacer.voice = false;
  });

  afterEach(() => {
    pacer.stop();
    jasmine.clock().uninstall();
    localStorage.removeItem('tempo_voice');
  });

  it('paces each rep through slow, hold and drive, then hands back the count', () => {
    let done = -1;
    pacer.start([3, 1, 1], 2, 'zh', n => (done = n));
    expect(pacer.phase()).toBe('ready');
    jasmine.clock().tick(2000);
    expect(pacer.phase()).toBe('lower');
    expect(pacer.word('lower')).toBe('慢放');
    expect(pacer.phaseMs()).toBe(3000);
    jasmine.clock().tick(3000);
    expect(pacer.phase()).toBe('hold');
    jasmine.clock().tick(1000);
    expect(pacer.phase()).toBe('drive');
    jasmine.clock().tick(1000);
    expect(pacer.rep()).toBe(1);
    expect(pacer.phase()).toBe('lower');
    jasmine.clock().tick(5000);
    expect(done).toBe(2);
    expect(pacer.running).toBeFalse();
  });

  it('skips the hold when the tempo has none, and stopping keeps the reps so far', () => {
    let done = -1;
    pacer.start([2, 0, 1], 10, 'en', n => (done = n));
    jasmine.clock().tick(2000 + 2000);
    expect(pacer.phase()).toBe('drive');
    jasmine.clock().tick(1000 + 3000 * 2);
    expect(pacer.rep()).toBe(3);
    pacer.stop();
    expect(pacer.running).toBeFalse();
    expect(pacer.rep()).toBe(3);
    jasmine.clock().tick(60000);
    expect(done).toBe(-1);
  });
});
