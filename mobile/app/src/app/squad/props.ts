/** Things in the squad's gym. Hand props are drawn around the point where they are held or stand. */
const S = 'stroke="#000" stroke-linejoin="round" stroke-linecap="round"';
export const esc = (s: string) => s.replace(/[&<>"]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c] as string));

export interface PropArt {
  art: string; broken?: string;
  /** Height of the grip above the floor when it stands there, and whether it rolls. */
  foot: number; round?: boolean; big?: boolean;
  /** Worn on the body rather than held. */
  worn?: 'sunglasses' | 'chicken_hat' | 'headset' | 'towel_head' | 'paper_hat' | 'cape' | 'medal' | 'apron';
}

/** Iron is grey with a white edge: black on black hair and black trousers was only a blob. */
export const BELL = `<path d="M-14-8V8M14-8V8M-20-4v8M20-4v8M-13 0H13" fill="none" stroke="#fff" stroke-width="13" stroke-linecap="round"/><path d="M-13 0H13" ${S} stroke-width="5"/><path d="M-20-4v8M20-4v8" ${S} stroke-width="6"/><path d="M-14-8V8M14-8V8" ${S} stroke-width="9.500"/><path d="M-14-8V8M14-8V8" stroke="#6b6b6b" stroke-width="5" stroke-linecap="round"/><path d="M-6-.6H6" stroke="#bbb" stroke-width="1.600" stroke-linecap="round"/>`;
const plate = (r: number) => `<circle r="${r + 2.6}" fill="#fff"/><circle r="${r}" fill="#6b6b6b" ${S} stroke-width="2.400"/><circle r="${r * .55}" fill="none" stroke="#fff" stroke-width="1.600"/><circle r="3" fill="#fff"/>`;

export const PROPS: Record<string, PropArt> = {
  notebook: { foot: 8, art: `<path d="M0 9L-15 5V-13L0-9L15-13V5z" fill="#fff" ${S} stroke-width="2.400"/><path d="M0-9V9M-11-7l7 2M-11-2l7 2M4-5l7-2M4 0l7-2" fill="none" ${S} stroke-width="1.400"/>`,
    broken: `<path d="M-9-13H10V10H-9z" fill="#F2B84B" ${S} stroke-width="2.400"/><path d="M-5-13V10M-1-6H6" ${S} stroke-width="1.600"/>` },
  jar: { foot: 15, art: `<path d="M-12-15H12v5q5 3 5 8v13q0 5-5 5h-24q-5 0-5-5v-13q0-5 5-8z" fill="#eef6fb" ${S} stroke-width="2.400"/><path d="M-13-16H13" ${S} stroke-width="5"/>${[[-9, 11], [-2, 12], [6, 11], [11, 8], [-6, 5], [2, 5], [8, 2], [-10, 2]].map(([x, y], i) => `<ellipse cx="${x}" cy="${y}" rx="4.500" ry="3.500" fill="${i % 3 ? '#8f8f8f' : '#c9c9c9'}" ${S} stroke-width="1.200"/>`).join('')}` },
  pebble: { foot: 5, round: true, art: `<path d="M-7 1q0-7 8-6 7 1 6 6-1 4-7 4t-7-4z" fill="#8f8f8f" ${S} stroke-width="2"/>` },
  calculator: { foot: 12, art: `<rect x="-10" y="-14" width="20" height="27" rx="3" fill="#6b6b6b" ${S} stroke-width="2.200"/><rect x="-7" y="-11" width="14" height="7" fill="#cfe3d8"/><path d="M-6 0h2M-1 0h2M4 0h2M-6 4.500h2M-1 4.500h2M4 4.500h2M-6 9h2M-1 9h2M4 9h2" stroke="#fff" stroke-width="2.600"/>` },
  level: { foot: 5, art: `<rect x="-28" y="-6" width="56" height="12" rx="2" fill="#F2B84B" ${S} stroke-width="2.200"/><rect x="-10" y="-3.500" width="20" height="7" rx="3.500" fill="#d7f0b8" ${S} stroke-width="1.500"/><circle cx="2" r="2.400" fill="#fff" ${S} stroke-width="1.200"/>` },
  scissors: { foot: 8, art: `<path d="M-6 8L6-14M6 8L-6-14" ${S} stroke-width="3"/><g fill="#D9563F" ${S} stroke-width="2"><circle cx="-8" cy="11" r="6"/><circle cx="8" cy="11" r="6"/></g><circle cx="-8" cy="11" r="2.500" fill="#fff"/><circle cx="8" cy="11" r="2.500" fill="#fff"/>` },
  ribbon_piece: { foot: 6, art: `<path d="M-22-3q8-9 16-2t16 0 14-3v9q-6 5-14 3t-16 0-16 2z" fill="#D9563F" ${S} stroke-width="2"/>` },
  handle: { foot: 34, art: `<path d="M-14 0H14" ${S} stroke-width="5"/>` },
  pen: { foot: 2, art: `<path d="M-1 3L7-13" ${S} stroke-width="4.500"/><path d="M0 1L7-13" stroke="#F2B84B" stroke-width="1.800"/>` },
  paper: { foot: 10, art: `<path d="M-10-13H10V13H-10z" fill="#fff" ${S} stroke-width="2.200"/><path d="M-6-7H6M-6-2H6M-6 3H2" ${S} stroke-width="1.400"/>` },
  trophy: { foot: 5, art: `<path d="M-11-30H11v11c0 14-22 14-22 0z" fill="#F2B84B" ${S} stroke-width="2.400"/><path d="M-11-27c-11-2-9 11 1 11M11-27c11-2 9 11-1 11M0-9v8" fill="none" ${S} stroke-width="2.400"/><path d="M-9-2H9V5H-9z" ${S} stroke-width="2"/>`,
    broken: `<path d="M-9-2H9V5H-9z" ${S} stroke-width="2"/>` },
  trophy_cup: { foot: 6, round: true, art: `<g transform="translate(0 13)"><path d="M-11-30H11v11c0 14-22 14-22 0z" fill="#F2B84B" ${S} stroke-width="2.400"/><path d="M-11-27c-11-2-9 11 1 11M11-27c11-2 9 11-1 11M0-9v5" fill="none" ${S} stroke-width="2.400"/></g>` },
  medal: { foot: 6, worn: 'medal', art: `<path d="M-7-18L0-3L7-18" fill="none" stroke="#D9563F" stroke-width="4"/><circle cy="3" r="8" fill="#F2B84B" ${S} stroke-width="2.400"/><circle cy="3" r="3.500" fill="none" stroke="#000" stroke-width="1.300"/>` },
  water: { foot: 13, art: `<rect x="-7" y="-14" width="14" height="27" rx="4" fill="#bfe0ff" ${S} stroke-width="2.400"/><path d="M-5-20H5v6H-5z" ${S} stroke-width="1.500"/><path d="M-3-6v12" stroke="#fff" stroke-width="2.500" stroke-linecap="round"/>` },
  dumbbell: { foot: 8, round: true, art: BELL },
  plate: { foot: 17, round: true, art: plate(17) },
  foam_roller: { foot: 9, round: true, art: `<rect x="-24" y="-9" width="48" height="18" rx="9" fill="#9ed3b8" ${S} stroke-width="2.400"/><ellipse cx="16" rx="5" ry="6" fill="#fff" ${S} stroke-width="1.800"/><path d="M-14-5v10M-5-5v10" stroke="#000" stroke-width="1.300"/>` },
  metronome: { foot: 3, art: `<path d="M-8-26H8L13 3H-13z" fill="#d9a066" ${S} stroke-width="2.400"/><path d="M-9-4H9" ${S} stroke-width="1.600"/><path d="M0-5L6-32" ${S} stroke-width="2"/><circle cx="4" cy="-22" r="2.800"/>` },
  stopwatch: { foot: 9, art: `<circle r="10" fill="#fff" ${S} stroke-width="2.600"/><path d="M0-10v-5M-3-15h6M0 0V-6M0 0l4 2" fill="none" ${S} stroke-width="2"/>` },
  laptop: { foot: 3, art: `<path d="M-19-22H19V1H-19z" fill="#d8d8d8" ${S} stroke-width="2.400"/><path d="M-13-15H6M-13-10H11M-13-5H2" ${S} stroke-width="1.400"/><path d="M-24 2H24l-3 5h-42z" fill="#fff" ${S} stroke-width="2.200"/>`, broken: `<path d="M-22 0H22v6H-22z" fill="#d8d8d8" ${S} stroke-width="2.400"/><path d="M-22 3H22" ${S} stroke-width="1.200"/>` },
  two_dumbbells: { foot: 17, art: `<g transform="translate(2 -9)">${BELL}</g><g transform="translate(-2 8)">${BELL}</g>` },
  dumbbell_pile: { foot: 9, art: `<g transform="translate(-14 0)">${BELL}</g><g transform="translate(16 0)">${BELL}</g><g transform="translate(1 -16)">${BELL}</g>` },
  wall_clock: { foot: 20, art: `<circle r="20" fill="#fff" ${S} stroke-width="3.600"/><path d="M0 0V-13M0 0l8 5" ${S} stroke-width="2.700"/>` },
  phone: { foot: 9, art: `<rect x="-6" y="-11" width="12" height="21" rx="2.500" ${S} stroke-width="2"/><rect x="-4.500" y="-8" width="9" height="14" fill="#fff"/>` },
  megaphone: { foot: 6, art: `<path d="M-6-5L20-16V12L-6 2z" fill="#fff" ${S} stroke-width="2.400"/><path d="M-2 3v8" ${S} stroke-width="4"/>` },
  balloon: { foot: 4, art: `<path d="M0 0q8-22 0-46" fill="none" ${S} stroke-width="1.500"/><ellipse cy="-62" rx="15" ry="18" fill="#D9563F" ${S} stroke-width="2.400"/><path d="M-6-70q2-4 6-4" fill="none" stroke="#fff" stroke-width="2.200" stroke-linecap="round"/>` },
  flower: { foot: 8, art: `<path d="M0 8V-12" ${S} stroke-width="2.200"/><g fill="#fff" ${S} stroke-width="1.800"><circle cx="-6" cy="-16" r="5"/><circle cx="6" cy="-16" r="5"/><circle cy="-22" r="5"/><circle cy="-10" r="5"/></g><circle cy="-16" r="3.500" fill="#F2B84B"/>` },
  coin: { foot: 5, round: true, art: `<circle r="6" fill="#F2B84B" ${S} stroke-width="2.200"/><path d="M0-2.500v5" ${S} stroke-width="1.600"/>` },
  tape: { foot: 8, round: true, art: `<circle r="8" fill="#e8c98f" ${S} stroke-width="2.300"/><circle r="3.500" fill="#fff" ${S} stroke-width="1.800"/>` },
  key: { foot: 4, art: `<circle cx="-5" r="5" fill="#F2B84B" ${S} stroke-width="2"/><path d="M0 0H11M8 0v4" fill="none" ${S} stroke-width="2.200"/>` },
  towel: { foot: 5, worn: 'cape', art: `<path d="M-14-5q14 7 28 0l2 22q-16 6-32 0z" fill="#fff" ${S} stroke-width="2.400"/><path d="M-13 9q13 5 27 0" fill="none" stroke="#3E7BFA" stroke-width="2.200"/>` },
  banner: { foot: 14, art: `<path d="M-40-14H40V14H-40z" fill="#fff" ${S} stroke-width="2.600"/><path d="M-40-14V14M40-14V14" ${S} stroke-width="5"/>` },
  rope: { foot: 4, art: `<path d="M-14 2c4-12 24-12 26-2s-20 8-16-2 14-4 14 0" fill="none" ${S} stroke-width="3.200"/><path d="M-14 2c4-12 24-12 26-2s-20 8-16-2 14-4 14 0" fill="none" stroke="#e8c98f" stroke-width="1.200"/>` },
  cushion: { foot: 6, art: `<path d="M-20-5q20-6 40 0q4 6 0 11q-20 4-40 0q-4-5 0-11z" fill="#c9b8ef" ${S} stroke-width="2.300"/>` },
  umbrella: { foot: 10, art: `<path d="M0 12V-52" ${S} stroke-width="3"/><path d="M0 12q0 7 6 5" fill="none" ${S} stroke-width="3"/><path d="M-36-46c4-34 68-34 72 0-7-6-12-6-18 0-6-6-12-6-18 0-6-6-12-6-18 0-6-6-11-6-18 0z" fill="#F2B84B" ${S} stroke-width="2.400"/>` },
  ruler: { foot: 4, art: `<path d="M-26-5H26V5H-26z" fill="#e8c98f" ${S} stroke-width="2.200"/><path d="M-19-5v5M-12-5v3M-5-5v5M2-5v3M9-5v5M16-5v3" stroke="#000" stroke-width="1.300"/>` },
  sign: { foot: 30, art: `<path d="M0 30V-12" ${S} stroke-width="4"/><path d="M-30-44H30V-12H-30z" fill="#fff" ${S} stroke-width="2.600"/>` },
  bag: { foot: 15, art: `<path d="M-14-13c0-16 28-16 28 0" fill="none" ${S} stroke-width="3"/><path d="M-28-13H28l3 28H-31z" fill="#6b6b6b" ${S} stroke-width="2.400"/><path d="M-22-4H22" stroke="#fff" stroke-width="2"/>` },
  charger: { foot: 6, art: `<rect x="-7" y="-12" width="14" height="19" rx="3" fill="#fff" ${S} stroke-width="2.200"/><path d="M1-9l-4 7h5l-3 6" fill="none" stroke="#F2B84B" stroke-width="2.200" stroke-linejoin="round"/><path d="M0 7q0 9 12 7" fill="none" ${S} stroke-width="1.800"/>` },
  cup: { foot: 9, art: `<path d="M-8-11H8L6 9H-6z" fill="#fff" ${S} stroke-width="2.300"/><path d="M-7-4H7L6 3H-6z" fill="#c98b4b"/><path d="M-9-11H9" ${S} stroke-width="4"/>` },
  sticky: { foot: 8, art: `<path d="M-9-9H9V4L4 9H-9z" fill="#F2D94B" ${S} stroke-width="2"/><path d="M-5-3H5M-5 2H1" ${S} stroke-width="1.400"/>` },
  egg: { foot: 7, round: true, art: `<path d="M0-9c6 0 8 8 8 11s-4 6-8 6-8-3-8-6 2-11 8-11z" fill="#fff" ${S} stroke-width="2.200"/>` },
  kettlebell: { foot: 24, art: `<circle cy="13" r="15" fill="#fff"/><path d="M-8 6c-6-16 22-16 16 0" fill="none" stroke="#fff" stroke-width="10"/><path d="M-8 6c-6-16 22-16 16 0" fill="none" ${S} stroke-width="5"/><circle cy="13" r="12" fill="#6b6b6b" ${S} stroke-width="2.400"/><path d="M-6 9q2-4 6-4" fill="none" stroke="#bbb" stroke-width="1.800"/>` },
  ball: { foot: 28, round: true, art: `<circle r="28" fill="#c9b8ef" ${S} stroke-width="2.600"/><path d="M-24-10q24 12 48 0M-26 8q26 12 52 0" fill="none" stroke="#000" stroke-width="1.300"/>` },
  tube: { foot: 5, round: true, art: `<path d="M-20-5H18V5H-20z" fill="#fff" ${S} stroke-width="2.200"/><ellipse cx="18" rx="3" ry="5" fill="#ddd" ${S} stroke-width="1.800"/>` },
  gong: { foot: 14, art: `<path d="M-20-14H20" ${S} stroke-width="3"/><circle cy="4" r="16" fill="#F2B84B" ${S} stroke-width="2.600"/><circle cy="4" r="6" fill="none" stroke="#000" stroke-width="1.500"/>` },
  sunglasses: { foot: 4, worn: 'sunglasses', art: `<path d="M-15-3H15v3c0 6-11 6-13 0h-4c-2 6-13 6-13 0z" ${S} stroke-width="2"/>` },
  headset: { foot: 8, worn: 'headset', art: `<path d="M-10 6c-4-26 24-26 20 0" fill="none" ${S} stroke-width="3"/><rect x="-13" y="2" width="7" height="11" rx="3" fill="#8A6BD1" ${S} stroke-width="1.800"/><rect x="6" y="2" width="7" height="11" rx="3" fill="#8A6BD1" ${S} stroke-width="1.800"/>` },
  chicken_hat: { foot: 4, worn: 'chicken_hat', art: `<path d="M-9-10c-4-6 1-10 4-6 1-6 8-6 8 0 4-4 9 0 5 6z" fill="#D9563F" ${S} stroke-width="1.800"/><path d="M-17 4c2-19 32-19 34 0z" fill="#fff" ${S} stroke-width="2.200"/>` },
  paper_hat: { foot: 3, worn: 'paper_hat', art: `<path d="M-20 3L0-17L20 3q-20-6-40 0z" fill="#fff" ${S} stroke-width="2.200"/>` },
};

/** Furniture. Drawn standing on 0,0. side: where a person using it stands, and which way they look. */
export interface SetArt { art: (flip: number, text?: string) => string; reach: number; back?: boolean; wide: number; top?: number }
const wrap = (t: string, n: number) => t.length <= n ? [t] : t.length <= n * 2 ? [t.slice(0, Math.ceil(t.length / 2)), t.slice(Math.ceil(t.length / 2))] : [t.slice(0, n), t.slice(n, n * 2)];
export const lines = (t: string, n: number, size: number, y = 0) => { const r = wrap(t, n); return r.map((x, i) => `<text x="0" y="${(y + (i - (r.length - 1) / 2) * size * 1.35 + size * .35).toFixed(1)}" text-anchor="middle" font-size="${size}" font-weight="700">${esc(x)}</text>`).join(''); };

/** The part of the leg press that moves, drawn from the soles of the feet; it runs up a rail of 43 degrees and has a shelf on top. */
export const SLED = { shelf: [12, 28] as [number, number], art: `<path d="M21.500 7L-9.500-27H30L36-6z" fill="#c9c9c9" ${S} stroke-width="2.600"/><path d="M21.500 7L-9.500-27" ${S} stroke-width="7"/><circle cx="17" cy="-14" r="8.500" fill="#6b6b6b" ${S} stroke-width="2.200"/><circle cx="17" cy="-14" r="2.800" fill="#fff"/>` };

export const SET: Record<string, SetArt> = {
  mirror: { reach: 112, wide: 40, art: f => `<g transform="scale(${f} 1)"><path d="M-16 4L18-10V-176L-16-160z" fill="#e9f2f8" ${S} stroke-width="4"/></g>` },
  board: { reach: 0, back: true, wide: 130, art: (_f, t) => `<rect x="-66" y="-176" width="132" height="66" rx="4" fill="#fff" ${S} stroke-width="2.600"/>${t ? `<g transform="translate(0 -143)">${lines(t, 10, 13)}</g>` : ''}` },
  bench: { reach: 0, wide: 100, top: 38, art: () => `<path d="M-38-32V0M38-32V0M-46 0h16M30 0h16" ${S} stroke-width="5"/><rect x="-52" y="-42" width="104" height="12" rx="6" fill="#c9c9c9" ${S} stroke-width="2.600"/>` },
  stool: { reach: 40, wide: 44, top: 34, art: () => `<path d="M-14-30L-18 0M14-30L18 0M-16-12h32" ${S} stroke-width="4"/><rect x="-22" y="-37" width="44" height="9" rx="3" fill="#e8c98f" ${S} stroke-width="2.600"/>` },
  box: { reach: 46, wide: 56, top: 40, art: () => `<path d="M-26-40H26V0H-26z" fill="#e8c98f" ${S} stroke-width="2.600"/><path d="M-26-28H26M-8-40v12M8-40v12" ${S} stroke-width="1.600"/>` },
  door: { reach: 66, wide: 50, art: f => `<g transform="scale(${f} 1)"><path d="M-18 4L16-10V-168L-18-154z" fill="#d9d2c5" ${S} stroke-width="3.400"/><circle cx="-10" cy="-76" r="3.500"/></g>` },
  rack: { reach: 0, back: true, wide: 130, art: () => `<path d="M-52 0V-130M52 0V-130M-62 0h20M42 0h20" ${S} stroke-width="6"/><path d="M-84-108H84" ${S} stroke-width="5"/>${[-76, -68, 68, 76].map(x => `<path d="M${x}-${x % 2 ? 126 : 130}V-86" ${S} stroke-width="7"/>`).join('')}` },
  machine: { reach: 0, back: true, wide: 130, art: (_f, t) => `<path d="M50 0V-206H-6M36 0h28" fill="none" ${S} stroke-width="6"/>${t === 'busy' ? '' : `<path d="M0-206v30" stroke="#000" stroke-width="2"/><path d="M-36-168q36-16 72 0" fill="none" ${S} stroke-width="5"/>`}${[0, 1, 2, 3, 4].map(i => `<rect x="39" y="${-60 + i * 11}" width="22" height="9" fill="${i < 2 ? '#fff' : '#999'}" ${S} stroke-width="1.800"/>`).join('')}` },
  legpress: { reach: 0, wide: 164, art: f => `<g transform="scale(${f} 1)"><path d="M-58 0H78M-46 0L-62-58M14-2V-32M70-2V-85" fill="none" ${S} stroke-width="6"/><path d="M14-32L70-85" ${S} stroke-width="5"/><path d="M-56-20h40" ${S} stroke-width="10"/></g>` },
  scale: { reach: 0, wide: 50, top: 9, art: () => `<path d="M-24-9H24L27 0H-27z" fill="#fff" ${S} stroke-width="2.600"/><path d="M-8-5H8" ${S} stroke-width="2"/>` },
  mat: { reach: 0, wide: 150, art: (_f, t) => t === 'lifted' ? `<path d="M-14-8H66L74 8H-24z" fill="#cfe3d8" ${S} stroke-width="2.400"/><path d="M-14-8Q-30-14-26-36L-36-22Q-40-2-24 8z" fill="#a9c9b8" ${S} stroke-width="2.400"/>` : `<path d="M-74-8H66L74 8H-66z" fill="#cfe3d8" ${S} stroke-width="2.400"/>` },
  carpet: { reach: 0, wide: 170, art: () => `<path d="M-86-8H78L86 8H-78z" fill="#D9563F" ${S} stroke-width="2.400"/>` },
  hoop: { reach: 40, wide: 60, art: () => `<ellipse rx="34" ry="11" fill="none" stroke="#000" stroke-width="2.400" stroke-dasharray="6 5"/>` },
  podium: { reach: 0, wide: 150, top: 34, art: () => `<path d="M-72 0V-20H-24V-34H24V-14H72V0z" fill="#fff" ${S} stroke-width="3"/><path d="M-24-20V0M24-14V0" ${S} stroke-width="2"/>${lines('1', 2, 17, -16)}<g transform="translate(-48 0)">${lines('2', 2, 11, -9)}</g><g transform="translate(48 0)">${lines('3', 2, 9, -7)}</g>` },
  treadmill: { reach: 0, wide: 140, top: 10, art: f => `<g transform="scale(${f} 1)"><path d="M-62-10H52V0H-62z" fill="#c9c9c9" ${S} stroke-width="2.600"/><path d="M-54-6H40" ${S} stroke-width="3"/><path d="M50-6L62-92M62-92H40" fill="none" ${S} stroke-width="5"/><path d="M50-104H70V-88H50z" ${S} stroke-width="2"/></g>` },
  locker: { reach: 0, back: true, wide: 90, art: () => `<path d="M-40-150H40V0H-40z" fill="#dfe5ea" ${S} stroke-width="3"/><path d="M0-150V0M-28-136h16M-28-130h16M12-136h16M12-130h16" ${S} stroke-width="2"/><circle cx="-7" cy="-76" r="2.500"/><circle cx="7" cy="-76" r="2.500"/>` },
  ladder: { reach: 40, wide: 60, top: 58, art: () => `<path d="M-10-86L-28 0M10-86L28 0M-10-86H10M-14-66H14M-19-44H19M-23-22H23" fill="none" ${S} stroke-width="5"/>` },
  rower: { reach: 0, wide: 170, top: 28, art: f => `<g transform="scale(${f} 1)"><path d="M-66 0V-20M70 0V-96M-74 0H82" fill="none" ${S} stroke-width="6"/><path d="M-72-24H4" ${S} stroke-width="9"/><path d="M52-4L60-40" ${S} stroke-width="7"/><rect x="60" y="-84" width="22" height="66" fill="#fff" ${S} stroke-width="3"/><path d="M62-70h18M62-58h18M62-46h18M62-34h18" ${S} stroke-width="3"/></g>` },
  ribbon: { reach: 0, wide: 170, art: (_f, t) => `<path d="M-74 0V-66M74 0V-66M-84 0h20M64 0h20" ${S} stroke-width="5"/>${t === 'cut' ? '<path d="M-74-60q12 34 4 58M74-60q-12 34-4 58" fill="none" stroke="#000" stroke-width="10"/><path d="M-74-60q12 34 4 58M74-60q-12 34-4 58" fill="none" stroke="#D9563F" stroke-width="6.500"/>' : `<path d="M-74-65Q0-54 74-65V-56Q0-45-74-56z" fill="#D9563F" ${S} stroke-width="2"/><path d="M0-52l-13-9v18zM0-52l13-9v18z" fill="#D9563F" ${S} stroke-width="2"/>`}` },
  clock: { reach: 0, back: true, wide: 60, art: () => `<circle cy="-176" r="22" fill="#fff" ${S} stroke-width="4"/><path d="M0-176V-190M0-176l9 5" ${S} stroke-width="3"/>` },
  dumbbell_rack: { reach: 62, wide: 90, art: () => `<path d="M-42 0V-62M42 0V-62M-46-24H46M-46-56H46" ${S} stroke-width="4.500"/>${[-28, 0, 28].map(x => `<g transform="translate(${x} -33) scale(.62)">${'<path d="M-13 0H13" stroke="#000" stroke-width="5"/><path d="M-14-8V8M14-8V8" stroke="#000" stroke-width="9" stroke-linecap="round"/>'}</g><g transform="translate(${x} -64) scale(.52)"><path d="M-13 0H13" stroke="#000" stroke-width="5"/><path d="M-14-8V8M14-8V8" stroke="#000" stroke-width="9" stroke-linecap="round"/></g>`).join('')}` },
};
