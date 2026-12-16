import { Routes } from '@angular/router';
import { AuthGuard } from './guards/auth.guard';

export const routes: Routes = [
  {
    path: 'coach',
    canActivate: [AuthGuard],
    loadComponent: () => import('./coach/coach.page').then(m => m.CoachPage)
  },
  {
    path: 'coach/notes',
    canActivate: [AuthGuard],
    loadComponent: () => import('./coach/notes/coach-notes.page').then(m => m.CoachNotesPage)
  },
  {
    path: 'food',
    canActivate: [AuthGuard],
    loadComponent: () => import('./food/food-log.page').then(m => m.FoodLogPage)
  },
  {
    path: 'workout',
    canActivate: [AuthGuard],
    loadComponent: () => import('./training/workout/workout.page').then(m => m.WorkoutPage)
  },
  {
    path: 'training/setup',
    canActivate: [AuthGuard],
    loadComponent: () => import('./training/setup/training-setup.page').then(m => m.TrainingSetupPage)
  },
  {
    path: 'shopping',
    canActivate: [AuthGuard],
    loadComponent: () => import('./shopping/shopping-list.page').then(m => m.ShoppingListPage)
  },
  // the coach's old name, for links and bookmarks from before
  { path: 'assistant', redirectTo: 'coach' },
  {
    path: 'progress',
    canActivate: [AuthGuard],
    loadComponent: () => import('./progress/progress.page').then(m => m.ProgressPage)
  },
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
        path: 'profile',
        loadComponent: () => import('./auth/profile/profile.page').then( m => m.ProfilePage)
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
        path: 'setup-name',
        loadComponent: () => import('./auth/setup-name/setup-name.component').then( m => m.SetupNamePage)
      },
      {
        path: 'setup-age',
        loadComponent: () => import('./auth/setup-age/setup-age.component').then( m => m.SetupAgePage)
      },
      {
        path: 'setup-height',
        loadComponent: () => import('./auth/setup-height/setup-height.component').then( m => m.SetupHeightPage)
      },
      {
        path: 'setup-weight',
        loadComponent: () => import('./auth/setup-weight/setup-weight.component').then( m => m.SetupWeightPage)
      },
      {
        path: 'setup-activity',
        loadComponent: () => import('./auth/setup-activity/setup-activity.component').then( m => m.SetupActivityPage)
      },
      {
        path: 'setup-goal',
        loadComponent: () => import('./auth/setup-goal/setup-goal.component').then( m => m.SetupGoalPage)
      },
      {
        path: 'setup-diet',
        loadComponent: () => import('./auth/setup-diet/setup-diet.component').then( m => m.SetupDietPage)
      },
      {
        path: 'setup-metabolic',
        loadComponent: () => import('./auth/setup-metabolic/setup-metabolic.component').then( m => m.SetupMetabolicPage)
      },
      {
        path: 'notification',
        loadComponent: () => import('./auth/notification/notification.page').then( m => m.NotificationPage)
      },
      {
        path: 'delete-account',
        loadComponent: () => import('./auth/delete-account/delete-account.page').then( m => m.DeleteAccountPage)
      },
    ]
  },
];