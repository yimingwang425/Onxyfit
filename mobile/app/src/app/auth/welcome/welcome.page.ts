import { Component, ElementRef, viewChild } from '@angular/core';
import { RouterLink } from '@angular/router';
import { IonContent, IonRouterLink } from '@ionic/angular/standalone';
import { TPipe } from '../../i18n/i18n.service';
import { SquadGreeterComponent } from '../../squad/greeter.component';

/** The first screen: the logo, one of the squad who comes down from it, and the button they land on. */
@Component({
  selector: 'app-welcome',
  templateUrl: './welcome.page.html',
  styleUrls: ['./welcome.page.scss'],
  standalone: true,
  imports: [TPipe, IonContent, IonRouterLink, RouterLink, SquadGreeterComponent],
})
export class WelcomePage {
  private readonly start = viewChild.required<ElementRef<HTMLElement>>('start');

  /** The button gives a little under them. */
  press() {
    this.start().nativeElement.animate([{ transform: 'none' }, { transform: 'translateY(4px) scaleY(.96)', offset: 0.3 }, { transform: 'none' }], { duration: 260, easing: 'ease-out' });
  }
}
