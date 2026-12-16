import type { CompletionRequest, HttpStreamRequest } from '@/types/chat';
import type { SseEvent } from '@/services/sse';
import { normalizeBaseUrl } from '@/services/providers';
import { isRecord, parseJson, readErrorBody, type ProtocolAdapter, type StreamDelta } from './types';

interface OpenAiMessage {
  role: 'system' | 'user' | 'assistant';
  content: string;
}

/** OpenAI Chat Completions streaming (NVIDIA NIM, OpenRouter, DeepSeek, LM Studio, …). */
export const openAiAdapter: ProtocolAdapter = {
  buildRequest({ provider, model, messages, settings }: CompletionRequest): HttpStreamRequest {
    const wire: OpenAiMessage[] = [];
    if (settings.systemPrompt.trim()) {
      wire.push({ role: 'system', content: settings.systemPrompt.trim() });
    }
    for (const message of messages) wire.push({ role: message.role, content: message.content });

    const headers: Record<string, string> = {
      'Content-Type': 'application/json',
      Accept: 'text/event-stream',
    };
    if (provider.apiKey.trim()) headers.Authorization = `Bearer ${provider.apiKey.trim()}`;

    return {
      url: `${normalizeBaseUrl(provider.baseUrl)}/chat/completions`,
      headers,
      body: JSON.stringify({
        model,
        messages: wire,
        stream: true,
        temperature: settings.temperature,
        max_tokens: settings.maxTokens,
      }),
    };
  },

  parseEvent({ data }: SseEvent): StreamDelta {
    if (data.trim() === '[DONE]') return { done: true };
    const json = parseJson(data);
    if (!json) return {};
    if (json.error !== undefined) return { error: readErrorBody(200, data) };

    const choices = json.choices;
    if (!Array.isArray(choices) || choices.length === 0) return {};
    const choice: unknown = choices[0];
    if (!isRecord(choice)) return {};
    const delta = choice.delta;
    const text = isRecord(delta) && typeof delta.content === 'string' ? delta.content : undefined;
    const finished = typeof choice.finish_reason === 'string' && choice.finish_reason.length > 0;
    return { ...(text ? { text } : {}), ...(finished ? { done: true } : {}) };
  },

  parseError: readErrorBody,
};
