import { AfterViewChecked, Component, ElementRef, EventEmitter, Input, Output } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { I18n, TPipe } from '../i18n/i18n.service';
import { SUPPORT_MAX_LENGTH, SupportMessage, lastId } from '../services/support.service';

/** The messages of a support conversation, seen from either side. */
@Component({
  selector: 'app-support-thread',
  standalone: true,
  imports: [CommonModule],
  template: `
    <div class="line" *ngFor="let m of messages; let i = index; trackBy: byId" [class.mine]="m.staff === staffSide">
      <time *ngIf="startsNewStretch(i)">{{ time(m.at) }}</time>
      <p>{{ m.text }}</p>
    </div>
  `,
  styles: `
    :host { display: flex; flex-direction: column; gap: 6px; }
    .line { display: flex; flex-direction: column; align-items: flex-start; }
    .mine { align-items: flex-end; }
    time { align-self: center; margin: 10px 0 6px; font-size: var(--fs-caption); color: var(--ink-2); }
    p { max-width: 82%; margin: 0; padding: 10px 14px; border-radius: 18px 18px 18px 6px; background: var(--fill); color: var(--ink); font-size: var(--fs-subhead); line-height: 1.45; white-space: pre-wrap; overflow-wrap: anywhere; }
    .mine p { border-radius: 18px 18px 6px 18px; background: var(--ink); color: var(--bg); }
  `,
})
export class SupportThreadComponent implements AfterViewChecked {
  @Input() messages: SupportMessage[] = [];
  /** Whether support is looking, not the user. */
  @Input() staffSide = false;
  private last = 0;

  constructor(private host: ElementRef<HTMLElement>, private i18n: I18n) {}

  /** Follow the conversation when there is a new message, and leave the scroll alone otherwise. */
  ngAfterViewChecked() {
    const last = lastId(this.messages);
    if (last === this.last) return;
    this.last = last;
    this.host.nativeElement.lastElementChild?.scrollIntoView?.({ block: 'end' });
  }

  startsNewStretch(i: number): boolean {
    return i === 0 || +new Date(this.messages[i].at) - +new Date(this.messages[i - 1].at) > 10 * 60_000;
  }

  time(at: string): string {
    return new Intl.DateTimeFormat(this.i18n.lang() === 'zh' ? 'zh-CN' : 'en-GB', { month: 'short', day: 'numeric', hour: '2-digit', minute: '2-digit' }).format(new Date(at));
  }

  byId(_: number, m: SupportMessage): number {
    return m.id;
  }
}

/** The box to write in. Keeps the text until the parent says it was sent. */
@Component({
  selector: 'app-composer',
  standalone: true,
  imports: [FormsModule, TPipe],
  template: `
    <form (ngSubmit)="send()">
      <textarea name="text" rows="1" [(ngModel)]="text" [maxlength]="max" [placeholder]="placeholder" [attr.aria-label]="placeholder" (keydown.enter)="enter($event)"></textarea>
      <button type="submit" [disabled]="busy || !text.trim()" [attr.aria-label]="'coach.send' | t">
        <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 19V5M6 11l6-6 6 6" /></svg>
      </button>
    </form>
  `,
  styles: `
    form { display: flex; align-items: flex-end; gap: 8px; padding: 8px 16px calc(var(--ion-safe-area-bottom) + 10px); background: var(--bg); border-top: 0.5px solid var(--line); }
    textarea { flex: 1; min-width: 0; min-height: 42px; max-height: 130px; field-sizing: content; padding: 10px 14px; border: none; border-radius: 21px; background: var(--fill); color: var(--ink); font: inherit; font-size: 16px; line-height: 22px; resize: none; outline-offset: 1px; }
    button { flex: none; width: 42px; height: 42px; border: none; border-radius: 50%; background: var(--ink); display: grid; place-items: center; }
    button:disabled { opacity: 0.3; }
    svg { width: 22px; fill: none; stroke: var(--bg); stroke-width: 2.4; stroke-linecap: round; stroke-linejoin: round; }
  `,
})
export class ComposerComponent {
  readonly max = SUPPORT_MAX_LENGTH;
  @Input() busy = false;
  @Input() placeholder = '';
  /** Enter sends (at a desk); otherwise it starts a new line (on a phone). */
  @Input() enterSends = false;
  @Output() readonly sent = new EventEmitter<string>();
  text = '';

  enter(e: Event) {
    const key = e as KeyboardEvent;
    // Enter that only picks a word in a Chinese input method is not a send
    if (!this.enterSends || key.shiftKey || key.isComposing) return;
    e.preventDefault();
    this.send();
  }

  send() {
    const text = this.text.trim();
    if (text && !this.busy) this.sent.emit(text);
  }
}
