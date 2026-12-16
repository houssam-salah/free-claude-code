<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue';
import { useRouter } from 'vue-router';
import MessageBubble from '@/components/MessageBubble.vue';
import { useChatsStore } from '@/stores/chats';
import { useSettingsStore } from '@/stores/settings';

const SUGGESTIONS: readonly string[] = [
  'Write a NestJS service with TypeORM repository injection',
  'Explain this SQL Server execution plan warning: "Key Lookup"',
  'Create a Quasar dialog component with Composition API',
  'Summarize the pros and cons of Vue Pinia vs. composables',
];

const router = useRouter();
const chats = useChatsStore();
const settings = useSettingsStore();

const draft = ref('');
const scroller = ref<HTMLElement | null>(null);
const stickToBottom = ref(true);

const messages = computed(() => chats.current?.messages ?? []);
const lastIndex = computed(() => messages.value.length - 1);

/** Fill the viewport below the header so only the message list scrolls. */
function pageHeight(offset: number): Record<string, string> {
  return { height: `calc(100dvh - ${offset}px)` };
}

function onScroll(): void {
  const el = scroller.value;
  if (!el) return;
  stickToBottom.value = el.scrollHeight - el.scrollTop - el.clientHeight < 80;
}

async function scrollToBottom(force = false): Promise<void> {
  await nextTick();
  const el = scroller.value;
  if (el && (force || stickToBottom.value)) el.scrollTop = el.scrollHeight;
}

// Follow streaming output unless the user scrolled up to read.
watch(
  () => [messages.value.length, messages.value.at(-1)?.content.length],
  () => void scrollToBottom(),
);
watch(
  () => chats.current?.id,
  () => {
    stickToBottom.value = true;
    void scrollToBottom(true);
  },
);

async function send(text = draft.value): Promise<void> {
  if (!text.trim() || chats.generating) return;
  if (!settings.isConfigured) {
    await router.push({ name: 'settings' });
    return;
  }
  draft.value = '';
  stickToBottom.value = true;
  await chats.send(text);
}

function onEnter(event: KeyboardEvent): void {
  // Hardware keyboards / DeX: Enter sends, Shift+Enter adds a line.
  if (event.shiftKey) return;
  event.preventDefault();
  void send();
}
</script>

<template>
  <q-page class="chat-page column no-wrap" :style-fn="pageHeight">
    <div ref="scroller" class="messages col" @scroll.passive="onScroll">
      <div v-if="messages.length === 0" class="empty-state column items-center q-pa-lg">
        <q-icon name="forum" size="56px" color="primary" />
        <div class="text-h6 q-mt-md">What can I help with?</div>

        <q-card v-if="!settings.isConfigured" flat bordered class="q-mt-lg setup-card">
          <q-card-section>
            <div class="text-subtitle1">Add an API key to start</div>
            <div class="text-caption text-grey-7 q-mt-xs">
              NVIDIA NIM and OpenRouter have free models. Or use the Free Claude Code proxy app on this phone.
            </div>
          </q-card-section>
          <q-card-actions align="right">
            <q-btn flat color="primary" label="Open settings" no-caps @click="router.push({ name: 'settings' })" />
          </q-card-actions>
        </q-card>

        <div v-else class="suggestions q-mt-lg">
          <q-btn
            v-for="suggestion in SUGGESTIONS"
            :key="suggestion"
            outline
            no-caps
            align="left"
            class="full-width q-mb-sm suggestion"
            :label="suggestion"
            @click="send(suggestion)"
          />
        </div>
      </div>

      <MessageBubble
        v-for="(message, index) in messages"
        :key="message.id"
        :message="message"
        :streaming="chats.generating && index === lastIndex"
        :can-retry="!chats.generating && index === lastIndex && message.role === 'assistant'"
        @retry="chats.retry()"
      />
    </div>

    <div class="composer row items-end no-wrap q-px-sm q-py-sm">
      <q-input
        v-model="draft"
        class="col"
        outlined
        rounded
        dense
        autogrow
        placeholder="Message"
        :input-style="{ maxHeight: '160px' }"
        @keydown.enter="onEnter"
      />
      <q-btn
        v-if="chats.generating"
        round
        unelevated
        color="negative"
        icon="stop"
        class="q-ml-sm"
        aria-label="Stop"
        @click="chats.stop()"
      />
      <q-btn
        v-else
        round
        unelevated
        color="primary"
        icon="arrow_upward"
        class="q-ml-sm"
        aria-label="Send"
        :disable="!draft.trim()"
        @click="send()"
      />
    </div>
  </q-page>
</template>
