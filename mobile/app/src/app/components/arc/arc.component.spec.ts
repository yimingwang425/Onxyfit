import { arcPath } from './arc.component';

describe('arcPath', () => {
  it('climbs a quarter turn and holds level to the edge', () => {
    const p = arcPath(200, 6);
    expect(p.d).toBe('M3 17A14 14 0 0 1 17 3h180');
    expect(p.height).toBe(20);
    // the reported length must be the drawn one, or the fill is off
    const el = document.createElementNS('http://www.w3.org/2000/svg', 'path');
    el.setAttribute('d', p.d);
    expect(Math.abs(el.getTotalLength() - p.length)).toBeLessThan(0.5);
  });

  it('has nothing negative when there is no room', () => {
    expect(arcPath(5, 6).length).toBeGreaterThan(0);
  });
});
