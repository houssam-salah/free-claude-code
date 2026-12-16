import { describe, expect, it } from 'vitest';
import { anthropicAdapter } from '@/services/protocols/anthropic';
import { openAiAdapter } from '@/services/protocols/openai';
import { readErrorBody } from '@/services/protocols/types';
import { request } from './fixtures';

describe('openAiAdapter', () => {
  it('builds a streaming chat-completions request with system prompt and bearer key', () => {
    const http = openAiAdapter.buildRequest(request());
    expect(http.url).toBe('https://api.example.com/v1/chat/completions');
    expect(http.headers.Authorization).toBe('Bearer key-123');
    const body = JSON.parse(http.body) as Record<string, unknown>;
    expect(body).toMatchObject({ model: 'model-x', stream: true, temperature: 0.5, max_tokens: 256 });
    expect(body.messages).toEqual([
      { role: 'system', content: 'Be brief.' },
      { role: 'user', content: 'Hi' },
      { role: 'assistant', content: 'Hello' },
      { role: 'user', content: 'Bye' },
    ]);
  });

  it('omits Authorization when the key is empty and the system message when blank', () => {
    const http = openAiAdapter.buildRequest(request({ apiKey: '  ' }, '   '));
    expect(http.headers.Authorization).toBeUndefined();
    const body = JSON.parse(http.body) as { messages: { role: string }[] };
    expect(body.messages[0]?.role).toBe('user');
  });

  it('parses deltas, finish_reason, [DONE] and in-stream errors', () => {
    const delta = (content: string, finish: string | null = null): string =>
      JSON.stringify({ choices: [{ delta: { content }, finish_reason: finish }] });
    expect(openAiAdapter.parseEvent({ event: 'message', data: delta('Hel') })).toEqual({ text: 'Hel' });
    expect(openAiAdapter.parseEvent({ event: 'message', data: delta('!', 'stop') })).toEqual({
      text: '!',
      done: true,
    });
    expect(openAiAdapter.parseEvent({ event: 'message', data: '[DONE]' })).toEqual({ done: true });
    expect(openAiAdapter.parseEvent({ event: 'message', data: '{"choices":[]}' })).toEqual({});
    expect(openAiAdapter.parseEvent({ event: 'message', data: 'not json' })).toEqual({});
    expect(
      openAiAdapter.parseEvent({ event: 'message', data: '{"error":{"message":"rate limited"}}' }).error,
    ).toContain('rate limited');
  });
});

describe('anthropicAdapter', () => {
  it('builds a Messages API request with x-api-key and top-level system', () => {
    const http = anthropicAdapter.buildRequest(request({ protocol: 'anthropic', baseUrl: 'http://127.0.0.1:8082/' }));
    expect(http.url).toBe('http://127.0.0.1:8082/v1/messages');
    expect(http.headers['x-api-key']).toBe('key-123');
    expect(http.headers['anthropic-version']).toBe('2023-06-01');
    const body = JSON.parse(http.body) as Record<string, unknown>;
    expect(body).toMatchObject({ model: 'model-x', system: 'Be brief.', stream: true, max_tokens: 256 });
    expect((body.messages as unknown[]).length).toBe(3);
  });

  it('extracts text deltas only and recognises stop and error events', () => {
    const textDelta = JSON.stringify({
      type: 'content_block_delta',
      index: 0,
      delta: { type: 'text_delta', text: 'Hi' },
    });
    const thinking = JSON.stringify({
      type: 'content_block_delta',
      index: 0,
      delta: { type: 'thinking_delta', thinking: 'hmm' },
    });
    expect(anthropicAdapter.parseEvent({ event: 'content_block_delta', data: textDelta })).toEqual({ text: 'Hi' });
    expect(anthropicAdapter.parseEvent({ event: 'content_block_delta', data: thinking })).toEqual({});
    expect(anthropicAdapter.parseEvent({ event: 'message_stop', data: '{"type":"message_stop"}' })).toEqual({
      done: true,
    });
    expect(
      anthropicAdapter.parseEvent({
        event: 'error',
        data: '{"type":"error","error":{"type":"overloaded_error","message":"Overloaded"}}',
      }),
    ).toEqual({ error: 'Overloaded' });
  });
});

describe('readErrorBody', () => {
  it('reads common error shapes', () => {
    expect(readErrorBody(401, '{"error":{"message":"Invalid key"}}')).toBe('401: Invalid key');
    expect(readErrorBody(401, '{"detail":"Missing API key"}')).toBe('401: Missing API key');
    expect(readErrorBody(404, '{"error":"not found"}')).toBe('404: not found');
    expect(readErrorBody(502, '<html>bad gateway</html>')).toBe('502: <html>bad gateway</html>');
    expect(readErrorBody(500, '')).toBe('HTTP 500');
  });
});
