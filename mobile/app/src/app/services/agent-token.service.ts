import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import { environment } from '../../environments/environment';

/** A personal access token for an AI assistant, as listed: never its value. */
export interface AgentToken {
  id: number;
  name: string;
  /** The token's last four characters. */
  hint: string;
  createdAt: string;
  lastUsedAt: string | null;
}

/** The MCP endpoint assistants connect to. */
export const MCP_URL = `${environment.apiUrl}/mcp`;

export type Client = 'claude-code' | 'claude-desktop' | 'cursor';
export const CLIENTS: Client[] = ['claude-code', 'claude-desktop', 'cursor'];

/** What to paste into each assistant to connect it, with the token if there is one to show. */
export function setupFor(client: Client, token: string | null, url = MCP_URL): string {
  const t = token ?? 'ofx_…';
  switch (client) {
    case 'claude-code':
      return `claude mcp add --transport http onyxfit ${url} --header "Authorization: Bearer ${t}"`;
    case 'claude-desktop':
      return JSON.stringify(
        {
          mcpServers: {
            onyxfit: {
              command: 'npx',
              args: ['-y', 'mcp-remote', url, '--header', 'Authorization:${ONYXFIT_AUTH}'],
              env: { ONYXFIT_AUTH: `Bearer ${t}` },
            },
          },
        },
        null,
        2
      );
    case 'cursor':
      return JSON.stringify({ mcpServers: { onyxfit: { url, headers: { Authorization: `Bearer ${t}` } } } }, null, 2);
  }
}

@Injectable({ providedIn: 'root' })
export class AgentTokenService {
  constructor(private http: HttpClient) {}

  list(): Observable<AgentToken[]> {
    return this.http.get<AgentToken[]>(`${environment.apiUrl}/agent-tokens`);
  }

  /** The only time the token's value comes back. */
  create(name: string): Observable<{ token: AgentToken; value: string }> {
    return this.http.post<{ token: AgentToken; value: string }>(`${environment.apiUrl}/agent-tokens`, { name });
  }

  revoke(id: number): Observable<void> {
    return this.http.delete<void>(`${environment.apiUrl}/agent-tokens/${id}`);
  }
}
