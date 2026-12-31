import { Component, HostListener, OnInit, computed, input, output, signal } from '@angular/core';
import { DecimalPipe } from '@angular/common';
import { IonSpinner } from '@ionic/angular/standalone';
import { I18n, TPipe } from '../i18n/i18n.service';
import { EditableItem, FoodItem, FoodLogService } from '../services/food-log.service';
import { FoodTable, FoodTableService, PickFood } from '../services/food-table';

/**
 * Pick the right food when a photo was read wrong, or one it missed. Search works on the phone; the
 * user's own foods and a second look at the photo are offered before anything is typed. A food the
 * table lacks can be estimated from its name.
 */
@Component({
  selector: 'app-food-picker',
  standalone: true,
  imports: [DecimalPipe, IonSpinner, TPipe],
  template: `
    <div class="backdrop" (click)="closed.emit()">
      <div class="sheet" role="dialog" aria-modal="true" aria-labelledby="picker-title" (click)="$event.stopPropagation()">
        <h2 id="picker-title">{{ item() ? ('fp.change' | t: { name: item()!.name }) : ('fp.add' | t) }}</h2>
        <input type="search" maxlength="40" autocomplete="off" enterkeyhint="search" [value]="query()" (input)="query.set($any($event.target).value)"
               [placeholder]="'fp.search' | t" [attr.aria-label]="'fp.search' | t" />

        <div class="body">
          @if (query().trim()) {
            @for (f of results(); track f.match) {
              <button type="button" class="row" (click)="picked.emit([f])">
                <span>{{ f.name }}</span><small>{{ f.kcal | number: '1.0-0' }} kcal / 100 g</small>
              </button>
            }
            @if (!results().length && table()) {
              <p class="none">{{ 'fp.none' | t }}</p>
            }
            <button type="button" class="row ask" [disabled]="asking()" (click)="estimate()">
              <span>{{ 'fp.estimate' | t: { name: query().trim() } }}</span>
              @if (asking()) { <ion-spinner name="dots"></ion-spinner> } @else { <span class="ai-tag">AI</span> }
            </button>
          } @else {
            @if (looking() || seen().length) {
              <h3>{{ 'fp.photo' | t }}<span class="ai-tag">AI</span></h3>
              @if (looking()) { <ion-spinner name="dots" [attr.aria-label]="'fp.looking' | t"></ion-spinner> }
              <div class="chips">
                @for (f of seen(); track f.match) { <button type="button" (click)="picked.emit([f])">{{ f.name }}</button> }
              </div>
            }
            @if (mine().length) {
              <h3>{{ 'fp.mine' | t }}</h3>
              <div class="chips">
                @for (f of mine(); track f.name) { <button type="button" (click)="picked.emit([f])">{{ f.name }}</button> }
              </div>
            }
          }
          @if (failed()) { <p class="failed" role="alert">{{ 'fp.failed' | t }}</p> }
        </div>
        <button type="button" class="cancel" (click)="closed.emit()">{{ 'common.cancel' | t }}</button>
      </div>
    </div>
  `,
  styleUrls: ['food-picker.component.scss'],
})
export class FoodPickerComponent implements OnInit {
  /** The food to change; null to add one. */
  readonly item = input<EditableItem | null>(null);
  /** The photo it was read from, still on the phone (base64 JPEG); null when there is none. */
  readonly image = input<string | null>(null);
  /** The other foods of the meal, as they were read. */
  readonly others = input<EditableItem[]>([]);

  /** One food from a list, or what the estimate of a name gave. */
  readonly picked = output<PickFood[]>();
  readonly closed = output<void>();

  readonly query = signal('');
  readonly table = signal<FoodTable | null>(null);
  readonly looking = signal(false);
  readonly asking = signal(false);
  readonly failed = signal(false);
  private readonly alternatives = signal<string[]>([]);
  private readonly known = signal<PickFood[]>([]);

  readonly results = computed(() => this.table()?.search(this.query(), this.i18n.lang()) ?? []);
  readonly seen = computed(() => {
    const table = this.table();
    return table ? this.alternatives().map((m) => table.get(m, this.i18n.lang())).filter((f): f is PickFood => f !== null) : [];
  });
  /** The user's own foods, without the ones already in this meal; table foods in the app's language. */
  readonly mine = computed(() => {
    const here = new Set([this.item(), ...this.others()].filter((i): i is EditableItem => i !== null).map((i) => i.match ?? i.name));
    return this.known()
      .filter((f) => !here.has(f.match ?? f.name))
      .map((f) => ({ ...(this.table()?.get(f.match, this.i18n.lang()) ?? f), grams: f.grams }));
  });

  constructor(private food: FoodLogService, private tables: FoodTableService, private i18n: I18n) {}

  ngOnInit() {
    this.tables.load().subscribe({ next: (t) => this.table.set(t), error: () => this.failed.set(true) });
    this.food.foods().subscribe({ next: (f) => this.known.set(f), error: () => {} }); // only a shortcut
    const item = this.item();
    const image = this.image();
    if (item && image) {
      this.looking.set(true);
      this.food.alternatives(image, item.match ?? item.name, this.others().map((o) => o.match ?? o.name)).subscribe({
        next: (names) => {
          this.alternatives.set(names);
          this.looking.set(false);
        },
        error: () => this.looking.set(false), // search still works
      });
    }
  }

  @HostListener('document:keydown.escape')
  close() {
    this.closed.emit();
  }

  /** A food the table lacks: its numbers from the name and the weight, the way a description is read. */
  estimate() {
    const grams = this.item()?.grams ?? 100;
    this.asking.set(true);
    this.failed.set(false);
    this.food.estimate({ text: `${this.query().trim()} ${grams} g` }).subscribe({
      next: (draft) => {
        this.asking.set(false);
        const foods = draft.isFood ? draft.items.filter((i) => i.grams).map(per100) : [];
        if (foods.length) {
          this.picked.emit(foods);
        } else {
          this.failed.set(true);
        }
      },
      error: () => {
        this.asking.set(false);
        this.failed.set(true);
      },
    });
  }
}

function per100(i: FoodItem): PickFood {
  const k = 100 / i.grams!;
  return {
    name: i.name, match: i.match ?? null, source: i.source === 'table' ? 'table' : 'estimate', grams: i.grams!,
    kcal: i.kcal * k, proteinG: i.proteinG * k, carbG: i.carbG * k, fatG: i.fatG * k,
  };
}
