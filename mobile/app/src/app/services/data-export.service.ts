import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Capacitor } from '@capacitor/core';
import { firstValueFrom } from 'rxjs';
import { environment } from '../../environments/environment';

/** The user's own data as a file: downloaded in a browser, handed to the share sheet in the phone app. */
@Injectable({ providedIn: 'root' })
export class DataExportService {
  constructor(private http: HttpClient) {}

  async fetch(): Promise<File> {
    const data = await firstValueFrom(this.http.get<unknown>(`${environment.apiUrl}/account/export`));
    const name = `onyxfit-data-${new Date().toISOString().slice(0, 10)}.json`;
    return new File([JSON.stringify(data, null, 2)], name, { type: 'application/json' });
  }

  /** Must run straight from a tap: a phone only opens the share sheet for one. */
  async save(file: File): Promise<void> {
    if (Capacitor.isNativePlatform()) {
      await navigator.share({ files: [file] });
      return;
    }
    const url = URL.createObjectURL(file);
    const a = document.createElement('a');
    a.href = url;
    a.download = file.name;
    a.click();
    setTimeout(() => URL.revokeObjectURL(url), 10_000);
  }
}
