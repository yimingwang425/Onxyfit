import { fillLegal, isDraft, toHtml } from './legal';

describe('legal texts', () => {
  it('is a draft until every detail is filled in and the version is final', () => {
    const md = '{{operator}} {{email}} {{version}}';
    expect(isDraft(md, 'draft-2', { operator: 'Acme', email: 'a' })).toBeTrue();
    expect(isDraft(md, '1', { operator: 'Acme', email: '' })).toBeTrue();
    // what the text doesn't use doesn't hold it up
    expect(isDraft(md, '1', { operator: 'Acme', email: { en: 'a', zh: 'b' }, refund: '' })).toBeFalse();
  });

  it('puts the details in, and shows what is missing', () => {
    expect(fillLegal('{{a}} {{b}} {{version}}', 'en', '3', { a: { en: 'one', zh: '一' } })).toBe('one [to be added] 3');
    expect(fillLegal('{{a}} {{b}}', 'zh', '3', { a: { en: 'one', zh: '一' } })).toBe('一 【待补充】');
  });

  it('turns the Markdown it uses into HTML, and nothing else', () => {
    expect(toHtml('# A\n\n- **b**\n- c')).toBe('<h1>A</h1><ul><li><strong>b</strong></li><li>c</li></ul>');
    expect(toHtml('| x | y |\n|---|---|\n| 1 | 2 |')).toContain('<th>x</th><th>y</th></tr></thead><tbody><tr><td>1</td><td>2</td></tr>');
    expect(toHtml('<img src=x onerror=1>')).toBe('<p>&lt;img src=x onerror=1&gt;</p>');
  });
});
