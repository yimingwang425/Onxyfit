import { Component, ElementRef, ViewChild } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import {
  IonHeader, IonToolbar, IonTitle, IonContent, IonButtons, IonBackButton, IonFooter, IonSpinner, IonIcon
} from '@ionic/angular/standalone';
import { addIcons } from 'ionicons';
import { arrowUp, chevronForward, thumbsUpOutline, thumbsDownOutline, thumbsUp, thumbsDown, bookmarkOutline, arrowUndoOutline, checkmarkCircle } from 'ionicons/icons';
import { COACH_ABILITIES, COACH_PAGES, CoachAction, CoachMessage, CoachService } from '../services/coach.service';
import { AiFeedbackService } from '../services/ai-feedback.service';
import { PlanService } from '../services/plan.service';

/** A message as shown: the server's, plus what the user did with it on this screen. */
interface ShownMessage extends CoachMessage {
  rated?: 'UP' | 'DOWN' | null;
  askingReason?: boolean;
}

/** A change as shown, with what is happening to it right now. */
interface ShownAction extends CoachAction {
  busy?: boolean;
  note?: string | null;
}

const DAY_NAMES = ['Sunday', 'Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday'];
const MAX_LENGTH = 500;

/** Reasons offered for a thumbs down on a reply; the codes are the server's. */
const REPLY_DOWN_REASONS = [
  { code: 'NOT_WHAT_I_ASKED', label: 'Not what I asked' },
  { code: 'WRONG_NUTRITION', label: 'Numbers look wrong' },
  { code: 'OTHER', label: 'Something else' },
];

const STATUS_LABELS: Record<string, string> = {
  CONFIRMED: 'Applied',
  DECLINED: 'Not applied',
  EXPIRED: 'No longer available',
  UNDONE: 'Undone',
  FAILED: "Couldn't be applied",
};

/**
 * The coach. Talk to it about your plan and progress in your own words and language: it logs
 * check-ins, answers from your own data, remembers what you tell it, and proposes changes to meals
 * and training that only happen when you confirm.
 */
@Component({
  selector: 'app-coach',
  templateUrl: './coach.page.html',
  styleUrls: ['./coach.page.scss'],
  standalone: true,
  imports: [CommonModule, FormsModule, RouterLink, IonHeader, IonToolbar, IonTitle, IonContent, IonButtons, IonBackButton, IonFooter, IonSpinner, IonIcon],
})
export class CoachPage {
  @ViewChild(IonContent) private content?: IonContent;
  @ViewChild('input') private input?: ElementRef<HTMLInputElement>;

  abilities = COACH_ABILITIES;
  reasons = REPLY_DOWN_REASONS;
  maxLength = MAX_LENGTH;
  messages: ShownMessage[] = [];
  draft = '';
  sending = false;
  loading = false;
  loadFailed = false;

  constructor(
    private coach: CoachService,
    private feedback: AiFeedbackService,
    private planService: PlanService,
    private route: ActivatedRoute,
    private router: Router
  ) {
    addIcons({ arrowUp, chevronForward, thumbsUpOutline, thumbsDownOutline, thumbsUp, thumbsDown, bookmarkOutline, arrowUndoOutline, checkmarkCircle });
  }

  ionViewWillEnter() {
    const params = this.route.snapshot.queryParamMap;
    const say = params.get('say');
    const day = Number(params.get('day'));
    const slot = params.get('slot');
    if (params.has('day') && Number.isInteger(day) && day >= 0 && day <= 6 && slot) {
      // opened from a meal: the user only has to say what they want instead
      this.draft = `Change ${DAY_NAMES[day]} ${slot}: `;
    }
    if (params.keys.length > 0) {
      this.router.navigate([], { relativeTo: this.route, queryParams: {}, replaceUrl: true });
    }
    this.loadHistory(say);
  }

  private loadHistory(then?: string | null) {
    this.loading = true;
    this.loadFailed = false;
    this.coach.history().subscribe({
      next: (messages) => {
        this.messages = messages;
        this.loading = false;
        this.scrollDown(0);
        if (then) this.send(then);
        else setTimeout(() => this.input?.nativeElement.focus(), 300);
      },
      error: () => {
        this.loading = false;
        this.loadFailed = true;
        if (then) this.send(then);
      }
    });
  }

  get lastCoachMessage(): ShownMessage | undefined {
    const last = this.messages[this.messages.length - 1];
    return last && last.sender === 'coach' ? last : undefined;
  }

  useExample(example: string) {
    this.draft = example;
    this.input?.nativeElement.focus();
  }

  send(text?: string) {
    const message = (text ?? this.draft).trim();
    if (!message || this.sending) return;

    this.messages.push({ id: null, sender: 'user', text: message, suggestions: [], actions: [], createdAt: new Date().toISOString() });
    if (text === undefined) this.draft = '';
    this.sending = true;
    this.scrollDown();

    this.coach.send(message).subscribe({
      next: (reply) => {
        this.messages.push(reply);
        this.sending = false;
        this.scrollDown();
      },
      error: () => {
        this.messages.push({
          id: null, sender: 'coach', kind: 'unavailable', suggestions: [], actions: [], createdAt: new Date().toISOString(),
          text: "That didn't go through. Please check your connection and try again.",
        });
        this.sending = false;
        this.scrollDown();
      }
    });
  }

  // ------------------------------------------------------------------ changes

  confirm(action: ShownAction) {
    if (!action.confirmable || action.busy) return;
    action.busy = true;
    this.coach.confirm(action.id).subscribe({
      next: (result) => {
        Object.assign(action, result.action ?? {}, { busy: false, note: result.text });
        if (result.plan) {
          this.planService.adopt(result.plan);
        }
      },
      error: () => {
        action.busy = false;
        action.note = "That couldn't be applied. Please check your connection and try again.";
      }
    });
  }

  decline(action: ShownAction) {
    if (!action.confirmable || action.busy) return;
    // nothing changes on the server, so don't make the user wait: show it at once
    Object.assign(action, { status: 'DECLINED', confirmable: false, note: null });
    this.coach.decline(action.id).subscribe({ error: () => {} });
  }

  undo(action: ShownAction) {
    if (!action.undoable || action.busy) return;
    action.busy = true;
    this.coach.undo(action.id).subscribe({
      next: (result) => {
        Object.assign(action, result.action ?? {}, { busy: false, note: result.ok ? null : result.text });
      },
      error: () => {
        action.busy = false;
        action.note = "That couldn't be undone. Please try again.";
      }
    });
  }

  statusLabel(action: CoachAction): string | null {
    return STATUS_LABELS[action.status] ?? null;
  }

  isApplied(action: CoachAction): boolean {
    return action.status === 'APPLIED' || (action.status === 'CONFIRMED' && action.undoable);
  }

  // ------------------------------------------------------------------ ratings

  rate(message: ShownMessage, signal: 'UP' | 'DOWN', reason?: string) {
    if (!message.id) return;
    if (signal === 'DOWN' && !reason) {
      message.rated = 'DOWN';
      message.askingReason = true;
      return;
    }
    message.rated = signal;
    message.askingReason = false;
    this.feedback
      .rate({ feature: 'COACH_REPLY', signal, reason: reason ?? null, subject: message.kind ?? null, ref: String(message.id), traceId: message.traceId ?? null })
      .subscribe({ error: () => {} });
  }

  // ------------------------------------------------------------------ pages

  pageLink(page?: string | null) {
    return page ? COACH_PAGES[page] ?? null : null;
  }

  open(page: string) {
    const target = COACH_PAGES[page];
    if (target) this.router.navigateByUrl(target.path);
  }

  private scrollDown(duration = 200) {
    setTimeout(() => this.content?.scrollToBottom(duration), 50);
  }
}
