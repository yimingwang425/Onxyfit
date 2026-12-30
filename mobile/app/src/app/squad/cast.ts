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
    { who: 'milo', do: 'walk', to: 'rack' },
    { who: 'milo', do: 'bow', to: 'rack', hold: 0.4 },
    { who: 'milo', do: 'stroke', to: 'rack', times: 1, face: 'focus' },
    { who: 'milo', do: 'attention' },
    { who: 'milo', do: 'raise_hand', to: 'user', face: 'happy' },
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
    { who: 'noa', do: 'walk', to: 'bench', face: 'sleepy' },
    { who: 'noa', do: 'sit', to: 'bench' },
    { who: 'noa', do: 'on_lap', obj: 'laptop' },
    { who: 'noa', do: 'yawn' },
    { who: 'noa', do: 'look', to: 'user', face: 'deadpan' },
  ],
};
