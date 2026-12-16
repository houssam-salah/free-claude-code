/** Wire protocol a provider speaks. */
export type ApiProtocol = 'openai' | 'anthropic';

export type ChatRole = 'user' | 'assistant';

export interface ChatMessage {
  readonly id: string;
  readonly role: ChatRole;
  content: string;
  readonly createdAt: number;
  /** Set when generation for this message failed. */
  error?: string;
}

export interface Chat {
  readonly id: string;
  title: string;
  /** Provider id used for this conversation. */
  providerId: string;
  model: string;
  messages: ChatMessage[];
  readonly createdAt: number;
  updatedAt: number;
}

/** Lightweight entry for the chat list (messages stay out of memory until opened). */
export type ChatSummary = Pick<Chat, 'id' | 'title' | 'model' | 'updatedAt'>;

export interface ProviderConfig {
  readonly id: string;
  name: string;
  protocol: ApiProtocol;
  /** Base URL without a trailing slash, e.g. https://integrate.api.nvidia.com/v1 */
  baseUrl: string;
  apiKey: string;
  model: string;
  /** Free-text hint shown under the key field. */
  readonly keyHint?: string;
}

export interface GenerationSettings {
  systemPrompt: string;
  temperature: number;
  maxTokens: number;
}

/** One request to a chat model, independent of the wire protocol. */
export interface CompletionRequest {
  readonly provider: ProviderConfig;
  readonly model: string;
  readonly messages: ReadonlyArray<Pick<ChatMessage, 'role' | 'content'>>;
  readonly settings: GenerationSettings;
}

/** Fully-resolved HTTP request a transport executes. */
export interface HttpStreamRequest {
  readonly url: string;
  readonly headers: Readonly<Record<string, string>>;
  readonly body: string;
}
