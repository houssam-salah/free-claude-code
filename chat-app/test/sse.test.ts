import { describe, expect, it } from 'vitest';
import { SseParser } from '@/services/sse';

describe('SseParser', () => {
  it('parses events split across arbitrary chunks', () => {
    const parser = new SseParser();
    const stream = 'event: a\ndata: {"x":1}\n\ndata: second\n\n';
    const events = Array.from({ length: stream.length }, (_, i) => stream.charAt(i)).flatMap((ch) => parser.push(ch));
    expect(events).toEqual([
      { event: 'a', data: '{"x":1}' },
      { event: 'message', data: 'second' },
    ]);
  });

  it('handles CRLF line endings, including \\r\\n split between chunks', () => {
    const parser = new SseParser();
    expect(parser.push('data: one\r')).toEqual([]);
    expect(parser.push('\n\r\n')).toEqual([{ event: 'message', data: 'one' }]);
  });

  it('joins multi-line data and ignores comments and unknown fields', () => {
    const parser = new SseParser();
    const events = parser.push(': keep-alive\nid: 7\ndata: a\ndata: b\n\n');
    expect(events).toEqual([{ event: 'message', data: 'a\nb' }]);
  });

  it('flushes an unterminated final event on end()', () => {
    const parser = new SseParser();
    parser.push('data: [DONE]');
    expect(parser.end()).toEqual([{ event: 'message', data: '[DONE]' }]);
  });

  it('does not emit events without data', () => {
    const parser = new SseParser();
    expect(parser.push('event: ping\n\n')).toEqual([]);
  });
});
