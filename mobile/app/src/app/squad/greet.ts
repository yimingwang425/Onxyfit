import type { PartnerId } from '../services/squad.service';
import type { Step } from './stage';

/** One of them on the first screen, between the logo and the button that starts it all. */
export interface Greeting {
  /**
   * The logo is their bar or their diving board, so it hangs where they need it: its middle across the screen and its
   * top down the screen, 0 to 1; how many degrees it gives under them, at first and when they leave.
   */
  logo: { x: number; y: number; sag: [number, number] };
  /** Where along the logo they are, and where across the screen they land. */
  from: number;
  land: number;
  /** Down from the logo on to the button, in a few seconds. */
  enter: Step[];
  /** Now and then, while nobody does anything. */
  idle: Step[];
  /** When tapped. */
  poked: Step[];
}

const act = (who: PartnerId, ...steps: Omit<Step, 'who'>[]): Step[] => steps.map(s => ({ who, ...s }));

/**
 * What each does there, in their own way (docs/squad-characters.md): Juno swings off it and makes it a show, Milo bows
 * and dives as if for marks, Rhea steps off with her arms crossed, Kai does one slow pull-up first, Noa was asleep up
 * there until it tipped. Every part begins as the one before it ended.
 */
export const GREET: Record<PartnerId, Greeting> = {
  juno: {
    logo: { x: 0.44, y: 0.27, sag: [2, 3.5] }, from: 0.82, land: 0.66,
    enter: act('juno', { do: 'hang', how: 'already', face: 'happy' }, { do: 'swing', times: 2 }, { do: 'drop', how: 'spin' }, { do: 'open_arms', fx: 'confetti' }, { do: 'point', how: 'down' }),
    idle: act('juno', { do: 'wave', to: 'user', face: 'happy' }, { do: 'spin' }, { do: 'point', how: 'down' }),
    poked: act('juno', { do: 'jump', times: 3, face: 'proud', fx: 'confetti' }, { do: 'open_arms' }),
  },
  milo: {
    logo: { x: 0.63, y: 0.36, sag: [-1.5, -3] }, from: 0.11, land: 0.23,
    enter: act('milo', { do: 'perch', to: 'left', how: 'already', face: 'focus' }, { do: 'bow', how: 'small', hold: 0.3 }, { do: 'drop', how: 'dive' }, { do: 'attention', hold: 0.5 }, { do: 'raise_hand', to: 'user', face: 'happy' }),
    idle: act('milo', { do: 'turn', to: 'right', face: 'focus' }, { do: 'bow', how: 'small' }, { do: 'attention' }, { do: 'point', to: 'right', how: 'down', face: 'happy' }),
    poked: act('milo', { do: 'attention', face: 'shock', fx: 'exclaim' }, { do: 'bow', to: 'user' }, { do: 'raise_hand', to: 'user', face: 'happy' }),
  },
  rhea: {
    logo: { x: 0.4, y: 0.35, sag: [1.5, 1.5] }, from: 0.87, land: 0.8,
    enter: act('rhea', { do: 'perch', how: 'already', face: 'deadpan' }, { do: 'cross_arms', how: 'already' }, { do: 'drop' }, { do: 'point', how: 'down', times: 1 }, { do: 'ignore' }, { do: 'cross_arms', to: 'user' }),
    idle: act('rhea', { do: 'cross_arms', how: 'already', face: 'deadpan' }, { do: 'tap_foot' }, { do: 'point', how: 'down', times: 1 }, { do: 'cross_arms', to: 'user' }),
    poked: act('rhea', { do: 'cross_arms', how: 'already', face: 'suspicious' }, { do: 'ignore', hold: 1 }, { do: 'cross_arms', to: 'user', face: 'deadpan' }),
  },
  kai: {
    logo: { x: 0.5, y: 0.37, sag: [1.5, 1.5] }, from: 0.8, land: 0.67,
    enter: act('kai', { do: 'hang', how: 'already' }, { do: 'pull_up' }, { do: 'drop', how: 'soft' }, { do: 'point', how: 'down', times: 1 }, { do: 'nod', to: 'user' }),
    idle: act('kai', { do: 'nod', to: 'user' }, { do: 'point', how: 'down', times: 1 }),
    poked: act('kai', { do: 'thumbs_up', to: 'user', face: 'happy' }, { do: 'nod' }),
  },
  noa: {
    logo: { x: 0.4, y: 0.33, sag: [0, 11] }, from: 0.55, land: 0.61,
    enter: act('noa', { do: 'perch', how: 'already flat', face: 'sleepy' }, { do: 'wait' }, { do: 'slip' }, { do: 'drop', how: 'flat', face: 'shock' }, { do: 'point', how: 'down', face: 'sleepy' }, { do: 'yawn' }),
    idle: act('noa', { do: 'lie', how: 'already front', face: 'sleepy' }, { do: 'yawn', fx: 'zzz' }, { do: 'point', how: 'down' }),
    poked: act('noa', { do: 'lie', how: 'already front', face: 'deadpan' }, { do: 'look', to: 'user' }, { do: 'sigh' }, { do: 'point', how: 'down' }),
  },
};
