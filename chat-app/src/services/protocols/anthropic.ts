import type { CompletionRequest, HttpStreamRequest } from '@/types/chat';
import type { SseEvent } from '@/services/sse';
import { normalizeBaseUrl } from '@/services/providers';
import { isRecord, parseJson, readErrorBody, type ProtocolAdapter, type StreamDelta } from './types';

/** Anthropic Messages streaming (Free Claude Code proxy, Anthropic API). */
export const anthropicAdapter: ProtocolAdapter = {
  buildRequest({ provider, model, messages, settings }: CompletionRequest): HttpStreamRequest {
    const headers: Record<string, string> = {
      'Content-Type': 'application/json',
      Accept: 'text/event-stream',
      'anthropic-version': '2023-06-01',
    };
    if (provider.apiKey.trim()) headers['x-api-key'] = provider.apiKey.trim();

    const system = settings.systemPrompt.trim();
    return {
      url: `${normalizeBaseUrl(provider.baseUrl)}/v1/messages`,
      headers,
      body: JSON.stringify({
        model,
        max_tokens: settings.maxTokens,
        temperature: settings.temperature,
        stream: true,
        ...(system ? { system } : {}),
        messages: messages.map(({ role, content }) => ({ role, content })),
      }),
    };
  },

  parseEvent({ event, data }: SseEvent): StreamDelta {
    const json = parseJson(data);
    const type = json && typeof json.type === 'string' ? json.type : event;

    switch (type) {
      case 'content_block_delta': {
        const delta = json?.delta;
        // Text only: thinking and tool-input deltas are not shown in this client.
        if (isRecord(delta) && delta.type === 'text_delta' && typeof delta.text === 'string') {
          return { text: delta.text };
        }
        return {};
      }
      case 'message_stop':
        return { done: true };
      case 'error': {
        const error = json?.error;
        const message = isRecord(error) && typeof error.message === 'string' ? error.message : data;
        return { error: message };
      }
      default:
        return {};
    }
  },

  parseError: readErrorBody,
};
