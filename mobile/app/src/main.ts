import { bootstrapApplication } from '@angular/platform-browser';
import { RouteReuseStrategy, provideRouter, withPreloading, PreloadAllModules } from '@angular/router';
import { IonicRouteStrategy, provideIonicAngular } from '@ionic/angular/standalone';
import { provideHttpClient , withInterceptorsFromDi, HTTP_INTERCEPTORS } from '@angular/common/http';
import { AuthInterceptor } from './app/services/auth.interceptor';
import { Capacitor } from '@capacitor/core';
import { inject } from '@vercel/analytics';
import { injectSpeedInsights } from '@vercel/speed-insights';

import { routes } from './app/app.routes';
import { AppComponent } from './app/app.component';

bootstrapApplication(AppComponent, {
  providers: [
    { provide: RouteReuseStrategy, useClass: IonicRouteStrategy },
    provideIonicAngular(),
    provideRouter(routes, withPreloading(PreloadAllModules)),

    provideHttpClient(withInterceptorsFromDi()),
    {
      provide: HTTP_INTERCEPTORS,
      useClass: AuthInterceptor,
      multi: true
    },

  ],
});

// Vercel's web analytics and speed insights: on the web only, a phone app has no pages to count
if (!Capacitor.isNativePlatform()) {
  // (the link in the reminder email holds a token, which is nobody's business)
  const withoutToken = <T extends { url: string }>(event: T): T => ({ ...event, url: event.url.replace(/(\/reminder-off\/)[^/?#]+/, '$1token') });
  inject({ beforeSend: withoutToken });
  injectSpeedInsights({ beforeSend: withoutToken });
}
