import { Capacitor, type PluginListenerHandle } from '@capacitor/core';
import { NativeStream } from '@/plugins/nativeStream';
import type { HttpStreamRequest } from '@/types/chat';

export interface StreamHandlers {
  onChunk(text: string): void;
  /** Non-2xx status with the response body. */
  onHttpError(status: number, body: string): void;
  /** Network failure (DNS, refused, TLS, timeout). */
  onFailure(message: string): void;
  onEnd(): void;
}

/** Executes a streaming HTTP POST; resolves to a cancel function once started. */
export interface StreamTransport {
  open(request: HttpStreamRequest, handlers: StreamHandlers): Promise<() => void>;
}

let sequence = 0;
const nextId = (): string => `s${Date.now().toString(36)}${(sequence++).toString(36)}`;

/** Android: native streaming through the NativeStream Capacitor plugin. */
export class NativeTransport implements StreamTransport {
  async open(request: HttpStreamRequest, handlers: StreamHandlers): Promise<() => void> {
    const id = nextId();
    const handles: PluginListenerHandle[] = [];
    let finished = false;
    const finish = (): void => {
      if (finished) return;
      finished = true;
      handles.forEach((handle) => void handle.remove());
    };

    handles.push(
      await NativeStream.addListener('chunk', (e) => {
        if (e.id === id && !finished) handlers.onChunk(e.text);
      }),
      await NativeStream.addListener('httpError', (e) => {
        if (e.id !== id || finished) return;
        finish();
        handlers.onHttpError(e.status, e.body);
      }),
      await NativeStream.addListener('failure', (e) => {
        if (e.id !== id || finished) return;
        finish();
        handlers.onFailure(e.message);
      }),
      await NativeStream.addListener('end', (e) => {
        if (e.id !== id || finished) return;
        finish();
        handlers.onEnd();
      }),
    );

    try {
      await NativeStream.start({ id, ...request });
    } catch (error) {
      finish();
      throw error;
    }

    return () => {
      if (finished) return;
      finish();
      void NativeStream.cancel({ id });
    };
  }
}

/** Browser (quasar dev): fetch streaming; providers must allow CORS. */
export class FetchTransport implements StreamTransport {
  open(request: HttpStreamRequest, handlers: StreamHandlers): Promise<() => void> {
    const controller = new AbortController();
    void this.run(request, handlers, controller.signal);
    return Promise.resolve(() => {
      controller.abort();
    });
  }

  private async run(request: HttpStreamRequest, handlers: StreamHandlers, signal: AbortSignal): Promise<void> {
    try {
      const response = await fetch(request.url, {
        method: 'POST',
        headers: request.headers,
        body: request.body,
        signal,
      });
      if (!response.ok) {
        handlers.onHttpError(response.status, await response.text());
        return;
      }
      if (!response.body) {
        handlers.onChunk(await response.text());
        handlers.onEnd();
        return;
      }
      const reader = response.body.pipeThrough(new TextDecoderStream()).getReader();
      for (;;) {
        const { done, value } = await reader.read();
        if (done) break;
        handlers.onChunk(value);
      }
      handlers.onEnd();
    } catch (error) {
      if (signal.aborted) return;
      handlers.onFailure(error instanceof Error ? error.message : String(error));
    }
  }
}

export function createTransport(): StreamTransport {
  return Capacitor.isNativePlatform() ? new NativeTransport() : new FetchTransport();
}
