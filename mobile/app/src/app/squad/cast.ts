import type { PartnerId } from '../services/squad.service';
import type { Step } from './stage';

/** How each of them introduces themselves before there is a squad: their own way of moving, in a few seconds. */
export const INTRO: Record<PartnerId, Step[]> = {
  juno: [
    { who: 'juno', do: 'run', to: 'podium', face: 'proud' },
    { who: 'juno', do: 'climb', to: 'podium' },
    { who: 'juno', do: 'raise', obj: 'trophy', face: 'happy', fx: 'sparkle' },
    { who: 'podium', do: 'fall' },
  ],
  milo: [
    { who: 'milo', do: 'walk', to: 'mirror' },
    { who: 'milo', do: 'bow', to: 'mirror', how: 'big', hold: 0.6 },
    { who: 'milo', do: 'write', obj: 'notebook', face: 'focus' },
    { who: 'milo', do: 'look', to: 'user', face: 'happy' },
  ],
  kai: [
    { who: 'kai', do: 'lower', obj: 'dumbbell', how: 'stuck' },
    { who: 'kai', do: 'shake_head', face: 'calm' },
    { who: 'kai', do: 'put_in', obj: 'pebble', to: 'jar' },
  ],
  rhea: [
    { who: 'rhea', do: 'train', obj: 'press', times: 2, face: 'focus' },
    { who: 'rhea', do: 'cross_arms' },
    { who: 'rhea', do: 'peek', to: 'user', face: 'suspicious' },
  ],
  noa: [
    { who: 'noa', do: 'jog', to: 'treadmill', hold: 2 },
    { who: 'noa', do: 'type', obj: 'laptop' },
    { who: 'noa', do: 'shrug', to: 'user' },
  ],
};
