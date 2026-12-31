import { TestBed } from '@angular/core/testing';
import { MoveDemoComponent } from './move-demo.component';
import { auditAll } from './demo-audit';
import { DEMOS } from './demos';
import { frameAt, prepare, render } from './rig';

describe('exercise demos', () => {
  it('pass every form and physics check', () => {
    expect(auditAll()).toEqual([]);
  });

  it('cover the whole exercise library', () => {
    expect(Object.keys(DEMOS).length).toBe(71);
  });

  it('draw every frame of every demo as SVG', () => {
    for (const [id, demo] of Object.entries(DEMOS)) {
      const prep = prepare(demo);
      for (const s of [0, 0.7, 1.9, 3.1]) {
        const svg = render(demo, prep, frameAt(demo, [3, 1, 1], s), ['quads']);
        expect(svg).withContext(id).toContain('md-body');
        expect(svg).withContext(id).not.toContain('NaN');
      }
    }
  });

  it('follow the tempo: lowering takes as long as the guide says', () => {
    const squat = DEMOS['bw_squat'];
    expect(frameAt(squat, [3, 1, 1], 1.5).phase).toBe('down');
    expect(frameAt(squat, [3, 1, 1], 3.5).phase).toBe('pause');
    expect(frameAt(squat, [3, 1, 1], 4.5).phase).toBe('up');
  });
});

describe('MoveDemoComponent styles', () => {
  it('leave Ionic alone: its components all carry the class "md" on Android and the web', () => {
    TestBed.createComponent(MoveDemoComponent).detectChanges();
    const bar = document.createElement('div');
    bar.className = 'md';
    document.body.appendChild(bar);
    expect(getComputedStyle(bar).display).toBe('block');
    bar.remove();
  });
});
