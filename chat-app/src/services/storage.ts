import { Preferences } from '@capacitor/preferences';
import { del, get, set } from 'idb-keyval';
import type { Chat, ChatSummary, GenerationSettings, ProviderConfig } from '@/types/chat';

export interface StoredSettings {
  providers: ProviderConfig[];
  activeProviderId: string;
  generation: GenerationSettings;
}

const SETTINGS_KEY = 'settings.v1';
const INDEX_KEY = 'chats:index';
const chatKey = (id: string): string => `chat:${id}`;

/** IndexedDB's structured clone rejects Vue reactive proxies: store plain data only. */
function plain<T>(value: T): T {
  return JSON.parse(JSON.stringify(value)) as T;
}

/** Settings (incl. API keys) live in app-private SharedPreferences on Android. */
export const settingsStorage = {
  async load(): Promise<Partial<StoredSettings> | null> {
    const { value } = await Preferences.get({ key: SETTINGS_KEY });
    if (!value) return null;
    try {
      return JSON.parse(value) as Partial<StoredSettings>;
    } catch {
      return null;
    }
  },
  async save(settings: StoredSettings): Promise<void> {
    await Preferences.set({ key: SETTINGS_KEY, value: JSON.stringify(settings) });
  },
};

/** Conversations live in IndexedDB; a small index keeps the drawer cheap. */
export const chatStorage = {
  async loadIndex(): Promise<ChatSummary[]> {
    return (await get<ChatSummary[]>(INDEX_KEY)) ?? [];
  },
  async saveIndex(index: readonly ChatSummary[]): Promise<void> {
    await set(INDEX_KEY, plain(index));
  },
  async load(id: string): Promise<Chat | null> {
    return (await get<Chat>(chatKey(id))) ?? null;
  },
  async save(chat: Chat): Promise<void> {
    await set(chatKey(chat.id), plain(chat));
  },
  async remove(id: string): Promise<void> {
    await del(chatKey(id));
  },
};
