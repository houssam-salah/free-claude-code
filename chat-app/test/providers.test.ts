import { describe, expect, it } from 'vitest';
import { DEFAULT_PROVIDERS, isInsecureRemoteUrl, normalizeBaseUrl } from '@/services/providers';

describe('providers', () => {
  it('normalizes base URLs', () => {
    expect(normalizeBaseUrl('  https://a.b/v1/// ')).toBe('https://a.b/v1');
  });

  it('flags plain http only for remote hosts', () => {
    expect(isInsecureRemoteUrl('http://192.168.1.10:1234/v1')).toBe(true);
    expect(isInsecureRemoteUrl('http://127.0.0.1:8082')).toBe(false);
    expect(isInsecureRemoteUrl('http://localhost:11434/v1')).toBe(false);
    expect(isInsecureRemoteUrl('https://openrouter.ai/api/v1')).toBe(false);
    expect(isInsecureRemoteUrl('not a url')).toBe(false);
  });

  it('ships no API keys except the proxy placeholder', () => {
    const withKeys = DEFAULT_PROVIDERS.filter((p) => p.apiKey);
    expect(withKeys.map((p) => p.id)).toEqual(['free_claude_code']);
  });
});
