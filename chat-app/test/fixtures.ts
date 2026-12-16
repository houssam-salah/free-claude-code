import type { CompletionRequest, ProviderConfig } from '@/types/chat';

export function provider(overrides: Partial<ProviderConfig> = {}): ProviderConfig {
  return {
    id: 'p',
    name: 'Provider',
    protocol: 'openai',
    baseUrl: 'https://api.example.com/v1/',
    apiKey: ' key-123 ',
    model: 'model-x',
    ...overrides,
  };
}

export function request(overrides: Partial<ProviderConfig> = {}, systemPrompt = 'Be brief.'): CompletionRequest {
  return {
    provider: provider(overrides),
    model: 'model-x',
    messages: [
      { role: 'user', content: 'Hi' },
      { role: 'assistant', content: 'Hello' },
      { role: 'user', content: 'Bye' },
    ],
    settings: { systemPrompt, temperature: 0.5, maxTokens: 256 },
  };
}
