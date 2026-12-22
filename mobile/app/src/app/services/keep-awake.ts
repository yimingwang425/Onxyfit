type Lock = { release(): Promise<void> };

/** Keeps the screen on while in use. Best effort: a browser without it, or a low battery, just lets the screen sleep. */
export class KeepAwake {
  private lock: Lock | null = null;
  private wanted = false;
  // the system lets go when the app is left, so ask again on the way back
  private readonly back = () => {
    if (document.visibilityState === 'visible') this.request();
  };

  on() {
    if (this.wanted) return;
    this.wanted = true;
    document.addEventListener('visibilitychange', this.back);
    this.request();
  }

  off() {
    this.wanted = false;
    document.removeEventListener('visibilitychange', this.back);
    this.lock?.release().catch(() => undefined);
    this.lock = null;
  }

  private async request() {
    try {
      const lock = (await (navigator as unknown as { wakeLock?: { request(t: 'screen'): Promise<Lock> } }).wakeLock?.request('screen')) ?? null;
      if (this.wanted) this.lock = lock;
      else lock?.release().catch(() => undefined);
    } catch {
      this.lock = null;
    }
  }
}
