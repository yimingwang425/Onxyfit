import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AppComponent, startPage } from './app.component';

describe('AppComponent', () => {
  it('should create the app', async () => {
    await TestBed.configureTestingModule({
      imports: [AppComponent],
      providers: [provideRouter([])]
    }).compileComponents();
    
    const fixture = TestBed.createComponent(AppComponent);
    const app = fixture.componentInstance;
    expect(app).toBeTruthy();
  });

  it('opens the page an email linked to, for someone signed in', () => {
    expect(startPage('/support', true)).toBe('/support');
    expect(startPage('/support', false)).toBe('/auth/welcome');
    expect(startPage('/workout', true)).toBe('/tabs/tab1');
    expect(startPage('/review', true)).toBe('/review');
    expect(startPage('/reminder-off/abc', false)).toBe('/reminder-off/abc');
    // the app stores link to the policy, for people without an account
    expect(startPage('/privacy', false)).toBe('/privacy');
    expect(startPage('/terms', false)).toBe('/terms');
  });

  it('clears the password earlier versions kept on the phone after sign-up', () => {
    localStorage.setItem('temp_register_password', 'secret');
    TestBed.configureTestingModule({ imports: [AppComponent], providers: [provideRouter([])] });
    TestBed.createComponent(AppComponent);
    expect(localStorage.getItem('temp_register_password')).toBeNull();
  });
});
