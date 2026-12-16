import { isProxy, reactive } from 'vue';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { Chat, ChatSummary } from '@/types/chat';

const written = new Map<string, unknown>();

vi.mock('idb-keyval', () => ({
  set: (key: string, value: unknown): Promise<void> => {
    // Real IndexedDB uses structured clone, which throws on Vue proxies.
    written.set(key, structuredClone(value));
    return Promise.resolve();
  },
  get: (key: string): Promise<unknown> => Promise.resolve(written.get(key)),
  del: (key: string): Promise<void> => {
    written.delete(key);
    return Promise.resolve();
  },
}));

const { chatStorage } = await import('@/services/storage');

function chat(): Chat {
  return {
    id: 'c1',
    title: 'T',
    providerId: 'p',
    model: 'm',
    messages: [{ id: 'm1', role: 'user', content: 'hi', createdAt: 1 }],
    createdAt: 1,
    updatedAt: 2,
  };
}

describe('chatStorage', () => {
  beforeEach(() => {
    written.clear();
  });

  it('stores reactive chats and indexes as plain clonable data', async () => {
    const reactiveChat = reactive(chat());
    const index = reactive<ChatSummary[]>([{ id: 'c1', title: 'T', model: 'm', updatedAt: 2 }]);
    expect(isProxy(reactiveChat)).toBe(true);

    await chatStorage.save(reactiveChat);
    await chatStorage.saveIndex(index);

    expect(await chatStorage.load('c1')).toEqual(chat());
    expect(await chatStorage.loadIndex()).toEqual([{ id: 'c1', title: 'T', model: 'm', updatedAt: 2 }]);
  });

  it('removes chats and returns null for unknown ids', async () => {
    await chatStorage.save(chat());
    await chatStorage.remove('c1');
    expect(await chatStorage.load('c1')).toBeNull();
  });
});
