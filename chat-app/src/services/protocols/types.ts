import type { CompletionRequest, HttpStreamRequest } from '@/types/chat';
import type { SseEvent } from '@/services/sse';

/** What one stream event contributes to the reply. */
export interface StreamDelta {
  readonly text?: string;
  readonly done?: boolean;
  readonly error?: string;
}

/** Converts between the app's model and one provider wire protocol. */
export interface ProtocolAdapter {
  buildRequest(request: CompletionRequest): HttpStreamRequest;
  parseEvent(event: SseEvent): StreamDelta;
  /** Extract a readable message from a non-2xx response body. */
  parseError(status: number, body: string): string;
}

/** Shared error-body reader: both protocols nest a message under `error`. */
export function readErrorBody(status: number, body: string): string {
  try {
    const parsed: unknown = JSON.parse(body);
    if (isRecord(parsed)) {
      const error = parsed.error;
      if (typeof error === 'string') return `${status}: ${error}`;
      if (isRecord(error) && typeof error.message === 'string') return `${status}: ${error.message}`;
      if (typeof parsed.detail === 'string') return `${status}: ${parsed.detail}`;
      if (typeof parsed.message === 'string') return `${status}: ${parsed.message}`;
    }
  } catch {
    // Not JSON: fall through to the raw text.
  }
  const text = body.trim().slice(0, 300);
  return text ? `${status}: ${text}` : `HTTP ${status}`;
}

export function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

export function parseJson(data: string): Record<string, unknown> | null {
  try {
    const parsed: unknown = JSON.parse(data);
    return isRecord(parsed) ? parsed : null;
  } catch {
    return null;
  }
}
