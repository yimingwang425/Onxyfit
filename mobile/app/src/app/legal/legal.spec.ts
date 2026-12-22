import { fillPolicy, isDraft, toHtml } from './legal';

describe('privacy policy', () => {
  it('is a draft until every detail is filled in and the version is final', () => {
    expect(isDraft()).toBeTrue();
    expect(isDraft({ operator: 'Acme' }, 'draft-2')).toBeTrue();
    expect(isDraft({ operator: 'Acme', email: '' }, '1')).toBeTrue();
    expect(isDraft({ operator: 'Acme', email: { en: 'a', zh: 'b' } }, '1')).toBeFalse();
  });

  it('puts the details in, and shows what is missing', () => {
    expect(fillPolicy('{{a}} {{b}}', 'en', { a: { en: 'one', zh: '一' } })).toBe('one [to be added]');
    expect(fillPolicy('{{a}} {{b}}', 'zh', { a: { en: 'one', zh: '一' } })).toBe('一 【待补充】');
  });

  it('turns the Markdown it uses into HTML, and nothing else', () => {
    expect(toHtml('# A\n\n- **b**\n- c')).toBe('<h1>A</h1><ul><li><strong>b</strong></li><li>c</li></ul>');
    expect(toHtml('| x | y |\n|---|---|\n| 1 | 2 |')).toContain('<th>x</th><th>y</th></tr></thead><tbody><tr><td>1</td><td>2</td></tr>');
    expect(toHtml('<img src=x onerror=1>')).toBe('<p>&lt;img src=x onerror=1&gt;</p>');
  });
});
