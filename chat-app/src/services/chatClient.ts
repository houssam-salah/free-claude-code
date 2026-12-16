import type { ApiProtocol, CompletionRequest } from '@/types/chat';
import { SseParser } from './sse';
import { anthropicAdapter } from './protocols/anthropic';
import { openAiAdapter } from './protocols/openai';
import type { ProtocolAdapter } from './protocols/types';
import type { StreamTransport } from './transport';

const ADAPTERS: Readonly<Record<ApiProtocol, ProtocolAdapter>> = {
  openai: openAiAdapter,
  anthropic: anthropicAdapter,
};

export interface CompletionCallbacks {
  onText(text: string): void;
  /** Called exactly once: with an error message, or undefined on success. */
  onFinish(error?: string): void;
}

export interface CompletionHandle {
  /** Stop generating; onFinish fires with no error. */
  cancel(): void;
}

/** Stream one model reply, translating the provider protocol into text deltas. */
export async function streamCompletion(
  request: CompletionRequest,
  transport: StreamTransport,
  callbacks: CompletionCallbacks,
): Promise<CompletionHandle> {
  const adapter = ADAPTERS[request.provider.protocol];
  const parser = new SseParser();
  // Mutated from transport callbacks; an object keeps the checks visible to the type checker.
  const state: { finished: boolean; receivedText: boolean; close: (() => void) | null } = {
    finished: false,
    receivedText: false,
    close: null,
  };

  const finish = (error?: string): void => {
    if (state.finished) return;
    state.finished = true;
    state.close?.();
    callbacks.onFinish(error);
  };

  const handleEvents = (events: ReturnType<SseParser['push']>): void => {
    for (const event of events) {
      if (state.finished) return;
      const delta = adapter.parseEvent(event);
      if (delta.text) {
        state.receivedText = true;
        callbacks.onText(delta.text);
      }
      if (delta.error) {
        finish(delta.error);
        return;
      }
      if (delta.done) {
        finish();
        return;
      }
    }
  };

  try {
    const close = await transport.open(adapter.buildRequest(request), {
      onChunk: (chunk) => {
        handleEvents(parser.push(chunk));
      },
      onHttpError: (status, body) => {
        finish(adapter.parseError(status, body));
      },
      onFailure: (message) => {
        finish(`Connection failed: ${message}`);
      },
      onEnd: () => {
        handleEvents(parser.end());
        finish(state.receivedText ? undefined : 'The server closed the stream without a reply.');
      },
    });
    state.close = close;
    // The stream may have completed while open() was resolving.
    if (state.finished) close();
  } catch (error) {
    finish(`Connection failed: ${error instanceof Error ? error.message : String(error)}`);
  }

  return {
    cancel: () => {
      finish();
    },
  };
}
