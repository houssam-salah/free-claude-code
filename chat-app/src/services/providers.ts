import type { ProviderConfig } from '@/types/chat';

/** Built-in providers. Keys are entered by the user and never shipped in the app. */
export const DEFAULT_PROVIDER: Readonly<ProviderConfig> = {
  id: 'nvidia_nim',
  name: 'NVIDIA NIM (free tier)',
  protocol: 'openai',
  baseUrl: 'https://integrate.api.nvidia.com/v1',
  apiKey: '',
  model: 'meta/llama-3.3-70b-instruct',
  keyHint: 'Free key: build.nvidia.com → any model → "Get API Key" (starts with nvapi-).',
};

export const DEFAULT_PROVIDERS: readonly ProviderConfig[] = [
  DEFAULT_PROVIDER,
  {
    id: 'open_router',
    name: 'OpenRouter',
    protocol: 'openai',
    baseUrl: 'https://openrouter.ai/api/v1',
    apiKey: '',
    model: 'deepseek/deepseek-chat-v3-0324:free',
    keyHint: 'openrouter.ai/keys. Models ending in ":free" cost nothing.',
  },
  {
    id: 'deepseek',
    name: 'DeepSeek',
    protocol: 'openai',
    baseUrl: 'https://api.deepseek.com/v1',
    apiKey: '',
    model: 'deepseek-chat',
    keyHint: 'platform.deepseek.com/api_keys (paid, low cost).',
  },
  {
    id: 'free_claude_code',
    name: 'Free Claude Code proxy (this phone)',
    protocol: 'anthropic',
    baseUrl: 'http://127.0.0.1:8082',
    apiKey: 'freecc',
    model: 'claude-sonnet-4-20250514',
    keyHint: 'Start the Free Claude Code app first. Key = its ANTHROPIC_AUTH_TOKEN, or "freecc" if unset.',
  },
  {
    id: 'custom',
    name: 'Custom (OpenAI-compatible)',
    protocol: 'openai',
    baseUrl: 'http://192.168.1.10:1234/v1',
    apiKey: '',
    model: 'local-model',
    keyHint: 'LM Studio, Ollama (/v1), llama.cpp, vLLM, Groq, Together… Key may be empty for local servers.',
  },
];

export function cloneDefaultProviders(): ProviderConfig[] {
  return DEFAULT_PROVIDERS.map((provider) => ({ ...provider }));
}

/** Normalize a user-entered base URL (trim, drop trailing slashes). */
export function normalizeBaseUrl(url: string): string {
  return url.trim().replace(/\/+$/, '');
}

/** True when credentials would travel unencrypted to another machine. */
export function isInsecureRemoteUrl(url: string): boolean {
  try {
    const parsed = new URL(url);
    if (parsed.protocol !== 'http:') return false;
    return !['127.0.0.1', 'localhost', '[::1]'].includes(parsed.hostname);
  } catch {
    return false;
  }
}
