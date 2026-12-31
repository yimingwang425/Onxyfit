import { Routes } from '@angular/router';
import { TabsPage } from './tabs.page';
import { agreedGuard } from '../guards/agreed.guard';
import { AuthGuard } from '../guards/auth.guard';

export const routes: Routes = [
  {
    path: 'tabs',
    component: TabsPage,
    canActivate: [AuthGuard, agreedGuard],
    children: [
      {
        path: 'tab1',
        loadComponent: () =>
          import('./tab1/tab1.page').then((m) => m.Tab1Page),
      },
      {
        path: 'tab2',
        loadComponent: () =>
          import('./tab2/tab2.page').then((m) => m.Tab2Page),
      },
      {
        path: 'tab3',
        loadComponent: () =>
          import('./tab3/tab3.page').then((m) => m.Tab3Page),
      },
      {
        path: 'progress',
        loadComponent: () =>
          import('../progress/progress.page').then((m) => m.ProgressPage),
      },
      {
        path: 'squad',
        loadComponent: () =>
          import('../squad/squad.page').then((m) => m.SquadPage),
      },
      {
        path: 'tab4',
        loadComponent: () =>
          import('./tab4/tab4.page').then((m) => m.Tab4Page),
      },
      {
        path: '',
        redirectTo: '/tabs/tab1',
        pathMatch: 'full',
      },
    ],
  },
  {
    path: '',
    redirectTo: '/tabs/tab1',
    pathMatch: 'full',
  },
];
