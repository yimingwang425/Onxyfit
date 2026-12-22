/**
 * The privacy policy's version. Changing it asks every user to read the policy and agree again, so
 * change it when what we do with their data changes, not for wording. Drop "draft" when it is final.
 */
export const PRIVACY_VERSION = 'draft-1';

type Text = string | { en: string; zh: string };

/**
 * What only the operator can fill in, shown where the policy has {{name}}. An empty one shows as
 * missing and keeps the policy marked as a draft. docs/legal/README.md says where each comes from.
 */
export const LEGAL_DETAILS: Record<string, Text> = {
  effective: '',
  operator: '',
  address: '',
  email: '',
  representatives: '',
  deepseekEntity: '',
  railwayRegion: '',
  renderRegion: '',
  vercelRegion: '',
  resendRegion: '',
  paymentsRegion: '',
  transfer: '',
  logRetention: '',
  backupRetention: '',
  usHealthPolicy: '',
};

export function isDraft(details: Record<string, Text> = LEGAL_DETAILS, version = PRIVACY_VERSION): boolean {
  return version.startsWith('draft') || Object.values(details).some(d => !d);
}

/** Puts the details into the policy's text. */
export function fillPolicy(md: string, lang: 'en' | 'zh', details: Record<string, Text> = LEGAL_DETAILS): string {
  return md.replace(/{{(\w+)}}/g, (_, name: string) => {
    if (name === 'version') return PRIVACY_VERSION;
    const d = details[name];
    return (typeof d === 'object' ? d[lang] : d) || (lang === 'zh' ? '【待补充】' : '[to be added]');
  });
}

const escape = (s: string) => s.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');

function inline(s: string): string {
  return escape(s)
    .replace(/\*\*(.+?)\*\*/g, '<strong>$1</strong>')
    .replace(/(https:\/\/[\w./-]*[\w/])/g, '<a href="$1" target="_blank" rel="noopener">$1</a>');
}

/** The little Markdown the policy uses: headings, paragraphs, lists and tables. */
export function toHtml(md: string): string {
  return md
    .trim()
    .split(/\n{2,}/)
    .map(block => {
      const lines = block.split('\n');
      const heading = /^(#{1,2}) (.+)$/.exec(block);
      if (heading) return `<h${heading[1].length}>${inline(heading[2])}</h${heading[1].length}>`;
      if (lines.every(l => l.startsWith('- '))) return `<ul>${lines.map(l => `<li>${inline(l.slice(2))}</li>`).join('')}</ul>`;
      if (lines[0].startsWith('|')) {
        const rows = lines.filter((_, i) => i !== 1).map(l => l.split('|').slice(1, -1).map(c => inline(c.trim())));
        const cells = (r: string[], tag: string) => `<tr>${r.map(c => `<${tag}>${c}</${tag}>`).join('')}</tr>`;
        return `<div class="table"><table><thead>${cells(rows[0], 'th')}</thead><tbody>${rows.slice(1).map(r => cells(r, 'td')).join('')}</tbody></table></div>`;
      }
      return `<p>${lines.map(inline).join('<br>')}</p>`;
    })
    .join('');
}
