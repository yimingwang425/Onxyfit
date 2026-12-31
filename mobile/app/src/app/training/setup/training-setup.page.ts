import { Component } from '@angular/core';
import { CommonModule, Location } from '@angular/common';
import { IonBackButton, IonButtons, IonContent, IonHeader, IonSpinner, IonTitle, IonToolbar, ToastController } from '@ionic/angular/standalone';
import { I18n, TPipe } from '../../i18n/i18n.service';
import { EQUIPMENT, EQUIPMENT_PRESETS, JOINTS, TrainingService } from '../../services/training.service';

type Place = 'gym' | 'home' | 'none' | 'custom';

/** What the user trains with, how often and for how long, and what to work around. */
@Component({
  selector: 'app-training-setup',
  templateUrl: 'training-setup.page.html',
  styleUrls: ['training-setup.page.scss'],
  standalone: true,
  imports: [CommonModule, IonHeader, IonToolbar, IonTitle, IonButtons, IonBackButton, IonContent, IonSpinner, TPipe],
})
export class TrainingSetupPage {
  readonly dayOptions = [2, 3, 4, 5, 6];
  readonly minuteOptions = [20, 30, 45, 60, 75, 90];
  readonly places: Place[] = ['gym', 'home', 'none', 'custom'];
  readonly equipment = EQUIPMENT;
  readonly joints = JOINTS;

  loading = true;
  saving = false;
  days = 3;
  minutes = 60;
  place: Place = 'gym';
  chosen = new Set<string>(EQUIPMENT_PRESETS.gym);
  experience = 1;
  injuries = new Set<string>();
  unit: 'kg' | 'lb' = 'kg';

  constructor(
    private training: TrainingService,
    private toast: ToastController,
    private i18n: I18n,
    private location: Location
  ) {}

  ionViewWillEnter() {
    this.training.setup().subscribe({
      next: s => {
        this.days = s.days;
        this.minutes = this.minuteOptions.reduce((a, b) => (Math.abs(b - s.minutes) < Math.abs(a - s.minutes) ? b : a));
        this.chosen = new Set(s.equipment);
        this.place = this.placeOf(s.equipment);
        this.experience = s.experience;
        this.injuries = new Set(s.injuries);
        this.unit = s.unit;
        if (!s.configured) this.unit = this.i18n.lang() === 'en' && navigator.language === 'en-US' ? 'lb' : 'kg';
        this.loading = false;
      },
      error: () => (this.loading = false),
    });
  }

  private placeOf(equipment: string[]): Place {
    const same = (a: string[]) => a.length === equipment.length && a.every(x => equipment.includes(x));
    if (same(EQUIPMENT_PRESETS.gym)) return 'gym';
    if (same(EQUIPMENT_PRESETS.home)) return 'home';
    if (same(EQUIPMENT_PRESETS.none)) return 'none';
    return 'custom';
  }

  choosePlace(place: Place) {
    this.place = place;
    if (place !== 'custom') this.chosen = new Set(EQUIPMENT_PRESETS[place]);
  }

  toggle(set: Set<string>, value: string) {
    if (set.has(value)) set.delete(value);
    else set.add(value);
  }

  save() {
    this.saving = true;
    this.training
      .saveSetup({
        days: this.days,
        minutes: this.minutes,
        equipment: [...this.chosen],
        experience: this.experience,
        injuries: [...this.injuries],
        unit: this.unit,
      })
      .subscribe({
        next: async () => {
          this.saving = false;
          const t = await this.toast.create({ message: this.i18n.t('setup.saved'), duration: 1600, position: 'top' });
          await t.present();
          this.location.back();
        },
        error: async () => {
          this.saving = false;
          const t = await this.toast.create({ message: this.i18n.t('common.notSavedMessage'), duration: 2400, position: 'top' });
          await t.present();
        },
      });
  }
}
