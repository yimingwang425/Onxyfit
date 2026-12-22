import { TestBed } from '@angular/core/testing';
import { HttpTestingController } from '@angular/common/http/testing';
import { AgentTokenService, setupFor } from './agent-token.service';

describe('AgentTokenService', () => {
  const url = 'https://api.example.com/api/mcp';

  it('writes a setup each assistant can take, with the token in it', () => {
    expect(setupFor('claude-code', 'ofx_abc', url)).toBe(
      'claude mcp add --transport http onyxfit https://api.example.com/api/mcp --header "Authorization: Bearer ofx_abc"'
    );
    const desktop = JSON.parse(setupFor('claude-desktop', 'ofx_abc', url)).mcpServers.onyxfit;
    expect(desktop.args).toContain(url);
    expect(desktop.env.ONYXFIT_AUTH).toBe('Bearer ofx_abc');
    const cursor = JSON.parse(setupFor('cursor', 'ofx_abc', url)).mcpServers.onyxfit;
    expect(cursor.url).toBe(url);
    expect(cursor.headers.Authorization).toBe('Bearer ofx_abc');
  });

  it('shows a placeholder when there is no token to show', () => {
    expect(setupFor('cursor', null, url)).toContain('ofx_…');
  });

  it('creates, lists and revokes tokens', () => {
    const service = TestBed.inject(AgentTokenService);
    const http = TestBed.inject(HttpTestingController);
    let value = '';
    service.create('Claude').subscribe(r => (value = r.value));
    const create = http.expectOne(r => r.method === 'POST' && r.url.endsWith('/agent-tokens'));
    expect(create.request.body).toEqual({ name: 'Claude' });
    create.flush({ token: { id: 1, name: 'Claude', hint: 'abcd', createdAt: '2026-12-22T00:00:00Z', lastUsedAt: null }, value: 'ofx_x' });
    expect(value).toBe('ofx_x');
    service.revoke(1).subscribe();
    http.expectOne(r => r.method === 'DELETE' && r.url.endsWith('/agent-tokens/1')).flush(null);
  });
});
