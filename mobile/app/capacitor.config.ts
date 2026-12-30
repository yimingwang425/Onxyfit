import type { CapacitorConfig } from '@capacitor/cli';

const config: CapacitorConfig = {
  appId: 'app.onyxfit',
  appName: 'OnyxFit',
  webDir: 'www',
  backgroundColor: '#ffffff',
  // shown in place of the app where the phone's browser engine is too old for it
  server: { errorPath: 'assets/update-webview.html' },
  android: { adjustMarginsForEdgeToEdge: 'auto', minWebViewVersion: 107 },
  plugins: { LocalNotifications: { smallIcon: 'ic_stat_onyxfit' } }
};

export default config;
