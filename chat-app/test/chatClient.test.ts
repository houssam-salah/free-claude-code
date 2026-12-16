import { describe, expect, it, vi } from 'vitest';
import { streamCompletion } from '@/services/chatClient';
import type { StreamHandlers, StreamTransport } from '@/services/transport';
import type { HttpStreamRequest } from '@/types/chat';
import { request } from './fixtures';

/** Transport that replays a script of callbacks after open() resolves. */
class ScriptedTransport implements StreamTransport {
  readonly cancel = vi.fn();
  lastRequest: HttpStreamRequest | null = null;
  handlers: StreamHandlers | null = null;

  constructor(private readonly script: (h: StreamHandlers) => void = () => undefined) {}

  open(req: HttpStreamRequest, handlers: StreamHandlers): Promise<() => void> {
    this.lastRequest = req;
    this.handlers = handlers;
    queueMicrotask(() => {
      this.script(handlers);
    });
    return Promise.resolve(this.cancel);
  }
}

const openAiChunk = (text: string): string =>
  `data: ${JSON.stringify({ choices: [{ delta: { content: text }, finish_reason: null }] })}\n\n`;

function collect(): { texts: string[]; finishes: (string | undefined)[]; onText: (t: string) => void; onFinish: (e?: string) => void } {
  const texts: string[] = [];
  const finishes: (string | undefined)[] = [];
  return {
    texts,
    finishes,
    onText: (t) => texts.push(t),
    onFinish: (e) => finishes.push(e),
  };
}

const flush = (): Promise<void> => new Promise((resolve) => setTimeout(resolve, 0));

describe('streamCompletion', () => {
  it('streams OpenAI deltas split across chunks and finishes on [DONE]', async () => {
    const transport = new ScriptedTransport((h) => {
      const raw = openAiChunk('Hel') + openAiChunk('lo') + 'data: [DONE]\n\n';
      h.onChunk(raw.slice(0, 17));
      h.onChunk(raw.slice(17));
    });
    const out = collect();
    await streamCompletion(request(), transport, out);
    await flush();
    expect(out.texts.join('')).toBe('Hello');
    expect(out.finishes).toEqual([undefined]);
    expect(transport.cancel).toHaveBeenCalledTimes(1);
  });

  it('reports HTTP errors once, using the protocol error reader', async () => {
    const transport = new ScriptedTransport((h) => {
      h.onHttpError(401, '{"error":{"message":"Invalid API key"}}');
      h.onEnd();
    });
    const out = collect();
    await streamCompletion(request(), transport, out);
    await flush();
    expect(out.finishes).toEqual(['401: Invalid API key']);
  });

  it('reports an empty stream as an error', async () => {
    const transport = new ScriptedTransport((h) => {
      h.onEnd();
    });
    const out = collect();
    await streamCompletion(request(), transport, out);
    await flush();
    expect(out.finishes).toEqual(['The server closed the stream without a reply.']);
  });

  it('cancel() stops further text and finishes without an error', async () => {
    const transport = new ScriptedTransport();
    const out = collect();
    const handle = await streamCompletion(request(), transport, out);
    transport.handlers?.onChunk(openAiChunk('A'));
    handle.cancel();
    transport.handlers?.onChunk(openAiChunk('B'));
    handle.cancel();
    expect(out.texts).toEqual(['A']);
    expect(out.finishes).toEqual([undefined]);
    expect(transport.cancel).toHaveBeenCalledTimes(1);
  });

  it('maps a transport open() failure to a connection error', async () => {
    const transport: StreamTransport = { open: () => Promise.reject(new Error('refused')) };
    const out = collect();
    await streamCompletion(request(), transport, out);
    expect(out.finishes).toEqual(['Connection failed: refused']);
  });

  it('uses the Anthropic protocol for anthropic providers', async () => {
    const event = (type: string, data: object): string => `event: ${type}\ndata: ${JSON.stringify({ type, ...data })}\n\n`;
    const transport = new ScriptedTransport((h) => {
      h.onChunk(event('content_block_delta', { index: 0, delta: { type: 'text_delta', text: 'Yo' } }));
      h.onChunk(event('message_stop', {}));
    });
    const out = collect();
    await streamCompletion(request({ protocol: 'anthropic' }), transport, out);
    await flush();
    expect(transport.lastRequest?.url).toBe('https://api.example.com/v1/v1/messages');
    expect(out.texts).toEqual(['Yo']);
    expect(out.finishes).toEqual([undefined]);
  });
});
