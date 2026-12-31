import { AdminGuard } from './services/admin.service';
import { Routes } from '@angular/router';
import { AuthGuard } from './guards/auth.guard';
import { agreedGuard } from './guards/agreed.guard';
import { webGuard } from './guards/web';

const pages: Routes = [
  {
    path: 'account',
    loadComponent: () => import('./account/account.page').then(m => m.AccountPage)
  },
  { path: 'app', redirectTo: 'tabs/tab1' },
  {
    path: 'coach',
    canActivate: [AuthGuard, agreedGuard],
    loadComponent: () => import('./coach/coach.page').then(m => m.CoachPage)
  },
  {
    path: 'coach/notes',
    canActivate: [AuthGuard, agreedGuard],
    loadComponent: () => import('./coach/notes/coach-notes.page').then(m => m.CoachNotesPage)
  },
  {
    path: 'squad/:thread/kept',
    canActivate: [AuthGuard, agreedGuard],
    loadComponent: () => import('./squad/kept.page').then(m => m.SquadKeptPage)
  },
  {
    path: 'squad/:thread',
    canActivate: [AuthGuard, agreedGuard],
    loadComponent: () => import('./squad/chat.page').then(m => m.SquadChatPage)
  },
  {
    path: 'food',
    canActivate: [AuthGuard, agreedGuard],
    loadComponent: () => import('./food/food-log.page').then(m => m.FoodLogPage)
  },
  {
    path: 'order',
    canActivate: [AuthGuard, agreedGuard],
    loadComponent: () => import('./order/order.page').then(m => m.OrderPage)
  },
  {
    path: 'onboarding',
    canActivate: [AuthGuard],
    loadComponent: () => import('./onboarding/onboarding.page').then(m => m.OnboardingPage)
  },
  {
    path: 'review',
    canActivate: [AuthGuard, agreedGuard],
    loadComponent: () => import('./review/review.page').then(m => m.ReviewPage)
  },
  // from the reminder email, signed in or not
  {
    path: 'reminder-off/:token',
    loadComponent: () => import('./review/reminder-off.page').then(m => m.ReminderOffPage)
  },
  // the old step-by-step profile setup
  { path: 'auth/setup-name', redirectTo: 'onboarding' },
  {
    path: 'workout',
    canActivate: [AuthGuard, agreedGuard],
    loadComponent: () => import('./training/workout/workout.page').then(m => m.WorkoutPage)
  },
  {
    path: 'training/setup',
    canActivate: [AuthGuard, agreedGuard],
    loadComponent: () => import('./training/setup/training-setup.page').then(m => m.TrainingSetupPage)
  },
  {
    path: 'safety',
    canActivate: [AuthGuard],
    loadComponent: () => import('./safety/safety.page').then(m => m.SafetyPage)
  },
  {
    path: 'agree',
    canActivate: [AuthGuard],
    loadComponent: () => import('./safety/agree.page').then(m => m.AgreePage),
  },
  // open to anyone: the app stores and the sign-up page link to it
  {
    path: 'privacy',
    data: { doc: 'privacy' },
    loadComponent: () => import('./legal/legal.page').then(m => m.LegalPage)
  },
  {
    path: 'terms',
    data: { doc: 'terms' },
    loadComponent: () => import('./legal/legal.page').then(m => m.LegalPage)
  },
  {
    path: 'data',
    data: { doc: 'data' },
    loadComponent: () => import('./legal/legal.page').then(m => m.LegalPage)
  },
  {
    path: 'support',
    canActivate: [AuthGuard],
    loadComponent: () => import('./support/support.page').then(m => m.SupportPage)
  },
  {
    path: 'admin',
    canActivate: [AuthGuard, AdminGuard],
    loadComponent: () => import('./admin/admin.page').then(m => m.AdminPage)
  },
  {
    path: 'connect',
    canActivate: [AuthGuard],
    loadComponent: () => import('./connect/connect.page').then(m => m.ConnectPage)
  },
  {
    path: 'pro',
    canActivate: [AuthGuard],
    loadComponent: () => import('./pro/pro.page').then(m => m.ProPage)
  },
  {
    path: 'shopping',
    canActivate: [AuthGuard, agreedGuard],
    loadComponent: () => import('./shopping/shopping-list.page').then(m => m.ShoppingListPage)
  },
  // the coach's old name, for links and bookmarks from before
  { path: 'assistant', redirectTo: 'coach' },
  { path: 'progress', redirectTo: 'tabs/progress' },
  {
    path: '',
    loadChildren: () => import('./tabs/tabs.routes').then((m) => m.routes),
  },
  {
    path: 'auth',
    children: [
      {
        path: 'register-email',
        loadComponent: () => import('./auth/register-email/register-email.page').then(m => m.RegisterEmailPage)
      },
      {
        path: 'register-verify',
        loadComponent: () => import('./auth/register-verify/register-verify.page').then(m => m.RegisterVerifyPage)
      },
      {
        path: 'register-password',
        loadComponent: () => import('./auth/register-password/register-password.page').then(m => m.RegisterPasswordPage)
      },
      {
        path: 'register-password-confirm',
        loadComponent: () => import('./auth/register-password-confirm/register-password-confirm.page').then(m => m.RegisterPasswordConfirmPage)
      },
      {
        path: 'user-profile-setup',
        loadComponent: () => import('./auth/user-profile-setup/user-profile-setup.page').then(m => m.UserProfileSetupPage)
      },
      {
        path: 'welcome',
        loadComponent: () => import('./auth/welcome/welcome.page').then(m => m.WelcomePage)
      },
      {
        path: 'login-email',
        loadComponent: () => import('./auth/login-email/login-email.page').then(m => m.LoginEmailPage)
      },
      {
        path: 'login-password',
        loadComponent: () => import('./auth/login-password/login-password.page').then(m => m.LoginPasswordPage)
      },
      {
        path: 'change-email',
        loadComponent: () => import('./auth/change-email/change-email.page').then(m => m.ChangeEmailPage)
      },
      {
        path: 'settings',
        loadComponent: () => import('./auth/settings/settings.page').then( m => m.SettingsPage)
      },
      {
        path: 'password-reset-email',
        loadComponent: () => import('./auth/password-reset-email/password-reset-email.page').then( m => m.PasswordResetEmailPage)
      },
      {
        path: 'password-reset-verify',
        loadComponent: () => import('./auth/password-reset-verify/password-reset-verify.page').then( m => m.PasswordResetVerifyPage)
      },
      {
        path: 'password-reset-set',
        loadComponent: () => import('./auth/password-reset-set/password-reset-set.page').then( m => m.PasswordResetSetPage)
      },
      {
        path: 'delete-account',
        loadComponent: () => import('./auth/delete-account/delete-account.page').then( m => m.DeleteAccountPage)
      },
    ]
  },
];

// on the web most of these lead elsewhere: see webGuard
export const routes: Routes = [{ path: '', canActivateChild: [webGuard], children: pages }];
