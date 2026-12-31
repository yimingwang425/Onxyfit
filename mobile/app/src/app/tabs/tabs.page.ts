import { Component, EnvironmentInjector, OnDestroy, OnInit, inject } from '@angular/core';
import { IonTabs, IonTabBar, IonTabButton, IonIcon, IonLabel, IonBadge } from '@ionic/angular/standalone';
import { addIcons } from 'ionicons';
import { todayOutline, restaurantOutline, barbellOutline, peopleOutline, statsChartOutline } from 'ionicons/icons';
import { TPipe } from '../i18n/i18n.service';
import { SquadService } from '../services/squad.service';

/** How often the badge asks whether the squad wrote: they write a few times a week at most. */
const UNREAD_MS = 60_000;

@Component({
  selector: 'app-tabs',
  templateUrl: 'tabs.page.html',
  styleUrls: ['tabs.page.scss'],
  standalone: true,
  imports: [IonTabs, IonTabBar, IonTabButton, IonIcon, IonLabel, IonBadge, TPipe],
})
export class TabsPage implements OnInit, OnDestroy {
  public environmentInjector = inject(EnvironmentInjector);
  readonly squad = inject(SquadService);
  private timer?: ReturnType<typeof setInterval>;

  constructor() {
    addIcons({ todayOutline, restaurantOutline, barbellOutline, peopleOutline, statsChartOutline });
  }

  ngOnInit() {
    const ask = () => {
      if (!document.hidden) this.squad.refreshUnread().subscribe({ error: () => undefined });
    };
    ask();
    this.timer = setInterval(ask, UNREAD_MS);
  }

  ngOnDestroy() {
    clearInterval(this.timer);
  }
}
