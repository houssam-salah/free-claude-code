import { describe, expect, it } from 'vitest';
import { renderMarkdown } from '@/services/markdown';

describe('renderMarkdown', () => {
  it('never renders raw HTML or script from model output', () => {
    const html = renderMarkdown('<img src=x onerror=alert(1)><script>alert(2)</script>');
    expect(html).not.toContain('<img');
    expect(html).not.toContain('<script');
    expect(html).toContain('&lt;script&gt;');
  });

  it('never turns javascript: URLs into links', () => {
    const html = renderMarkdown('[x](javascript:alert(1))');
    expect(html).not.toMatch(/<a[^>]*javascript:/);
    expect(html).not.toContain('<a');
  });

  it('highlights fenced code and adds a copy button', () => {
    const html = renderMarkdown('```ts\nconst a: number = 1;\n```');
    expect(html).toContain('class="code-block"');
    expect(html).toContain('data-copy');
    expect(html).toContain('hljs-keyword');
  });

  it('opens links externally', () => {
    expect(renderMarkdown('https://example.com')).toContain('rel="noopener noreferrer"');
  });
});
