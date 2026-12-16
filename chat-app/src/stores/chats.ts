import { defineStore } from 'pinia';
import { computed, ref, shallowRef } from 'vue';
import { streamCompletion, type CompletionHandle } from '@/services/chatClient';
import { chatStorage } from '@/services/storage';
import { createTransport, type StreamTransport } from '@/services/transport';
import type { Chat, ChatMessage, ChatSummary } from '@/types/chat';
import { useSettingsStore } from './settings';

const TITLE_LENGTH = 48;

// Capacitor serves the app from https://localhost, a secure context.
const newId = (): string => crypto.randomUUID();

function summarize(chat: Chat): ChatSummary {
  return { id: chat.id, title: chat.title, model: chat.model, updatedAt: chat.updatedAt };
}

function titleFrom(text: string): string {
  const line = text.trim().split('\n')[0] ?? '';
  return line.length > TITLE_LENGTH ? `${line.slice(0, TITLE_LENGTH - 1)}…` : line || 'New chat';
}

export const useChatsStore = defineStore('chats', () => {
  const summaries = ref<ChatSummary[]>([]);
  const current = ref<Chat | null>(null);
  const generating = ref(false);
  /** Last persistence failure; chats keep working in memory when storage fails. */
  const storageError = ref<string | null>(null);
  const activeHandle = shallowRef<CompletionHandle | null>(null);
  let transport: StreamTransport | null = null;

  const sortedSummaries = computed(() => [...summaries.value].sort((a, b) => b.updatedAt - a.updatedAt));

  async function loadIndex(): Promise<void> {
    summaries.value = await chatStorage.loadIndex();
  }

  /** Save a chat and the index. Never throws: storage must not break generation. */
  async function persist(chat: Chat): Promise<void> {
    summaries.value = [summarize(chat), ...summaries.value.filter((s) => s.id !== chat.id)];
    try {
      await chatStorage.save(chat);
      await chatStorage.saveIndex(summaries.value);
      storageError.value = null;
    } catch (error) {
      storageError.value = `Could not save chat: ${error instanceof Error ? error.message : String(error)}`;
    }
  }

  function startNew(): void {
    stop();
    current.value = null;
  }

  async function open(id: string): Promise<void> {
    if (current.value?.id === id) return;
    stop();
    current.value = await chatStorage.load(id);
  }

  async function remove(id: string): Promise<void> {
    if (current.value?.id === id) startNew();
    await chatStorage.remove(id);
    summaries.value = summaries.value.filter((s) => s.id !== id);
    await chatStorage.saveIndex(summaries.value);
  }

  async function rename(id: string, title: string): Promise<void> {
    const chat = current.value?.id === id ? current.value : await chatStorage.load(id);
    if (!chat || !title.trim()) return;
    chat.title = title.trim();
    await persist(chat);
  }

  async function send(text: string): Promise<void> {
    const content = text.trim();
    if (!content || generating.value) return;
    const settings = useSettingsStore();
    const provider = settings.activeProvider;
    const now = Date.now();

    if (!current.value) {
      current.value = {
        id: newId(),
        title: titleFrom(content),
        providerId: provider.id,
        model: provider.model,
        messages: [],
        createdAt: now,
        updatedAt: now,
      };
    }
    current.value.messages.push({ id: newId(), role: 'user', content, createdAt: now });
    await generate();
  }

  /** Re-run the model for the last user message (after an error or a weak answer). */
  async function retry(): Promise<void> {
    const chat = current.value;
    if (!chat || generating.value) return;
    const last = chat.messages.at(-1);
    if (last?.role === 'assistant') chat.messages.pop();
    if (chat.messages.at(-1)?.role === 'user') await generate();
  }

  async function generate(): Promise<void> {
    const chat = current.value;
    if (!chat) return;
    const settings = useSettingsStore();
    const provider = settings.activeProvider;
    chat.providerId = provider.id;
    chat.model = provider.model;

    const history = chat.messages
      .filter((m) => !m.error && m.content)
      .map(({ role, content }) => ({ role, content }));

    chat.messages.push({ id: newId(), role: 'assistant', content: '', createdAt: Date.now() });
    // Mutate through the reactive array so the UI updates as tokens arrive.
    const reply = chat.messages[chat.messages.length - 1] as ChatMessage;
    generating.value = true;
    chat.updatedAt = Date.now();
    await persist(chat);

    transport ??= createTransport();
    activeHandle.value = await streamCompletion(
      { provider, model: provider.model, messages: history, settings: settings.generation },
      transport,
      {
        onText: (delta) => {
          reply.content += delta;
        },
        onFinish: (error) => {
          if (error) reply.error = error;
          generating.value = false;
          activeHandle.value = null;
          chat.updatedAt = Date.now();
          void persist(chat);
        },
      },
    );
  }

  function stop(): void {
    activeHandle.value?.cancel();
  }

  return {
    summaries: sortedSummaries,
    current,
    generating,
    storageError,
    loadIndex,
    startNew,
    open,
    remove,
    rename,
    send,
    retry,
    stop,
  };
});
