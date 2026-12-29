/** Two hours of chatting on end: time to say so (required for companion AI in mainland China, and kind anywhere). */
const KEY = 'squad.spent';
const LIMIT = 2 * 60 * 60_000;
/** Looking away this long starts the count again. */
const PAUSE = 15 * 60_000;

/** Call it while a chat is on screen. True once for every two hours in a row. */
export function breakDue(now: number, store: Pick<Storage, 'getItem' | 'setItem'> = localStorage): boolean {
  let since = now, seen = now;
  try {
    const kept = JSON.parse(store.getItem(KEY) || 'null');
    if (kept && now >= kept.seen && now - kept.seen < PAUSE) ({ since } = kept);
  } catch {
    // unreadable: start counting again
  }
  const due = now - since >= LIMIT;
  if (due) since = seen = now;
  store.setItem(KEY, JSON.stringify({ since, seen }));
  return due;
}
