<script setup lang="ts">
import { Clipboard } from '@capacitor/clipboard';
import { useQuasar } from 'quasar';
import { computed } from 'vue';
import { renderMarkdown } from '@/services/markdown';
import type { ChatMessage } from '@/types/chat';

const props = defineProps<{
  message: ChatMessage;
  streaming: boolean;
  canRetry: boolean;
}>();

const emit = defineEmits<{ retry: [] }>();

const $q = useQuasar();
const isUser = computed(() => props.message.role === 'user');
const html = computed(() => (isUser.value ? '' : renderMarkdown(props.message.content)));

async function copy(text: string): Promise<void> {
  await Clipboard.write({ string: text });
  $q.notify({ message: 'Copied', icon: 'content_copy', timeout: 1200 });
}

/** Code-block copy buttons are rendered inside v-html: handle them by delegation. */
function onContentClick(event: MouseEvent): void {
  const target = event.target;
  if (!(target instanceof HTMLElement) || !target.hasAttribute('data-copy')) return;
  const code = target.closest('pre')?.querySelector('code')?.textContent ?? '';
  void copy(code);
}
</script>

<template>
  <div class="message-row" :class="isUser ? 'from-user' : 'from-assistant'">
    <div class="bubble" :class="{ 'bubble-user': isUser }">
      <div v-if="isUser" class="user-text">{{ message.content }}</div>
      <!-- eslint-disable-next-line vue/no-v-html -- sanitized by renderMarkdown (markdown-it html:false + DOMPurify) -->
      <div v-else class="markdown" @click="onContentClick" v-html="html" />

      <q-spinner-dots v-if="streaming && !message.content" color="primary" size="24px" />

      <q-banner v-if="message.error" dense rounded class="error-banner q-mt-sm">
        <template #avatar><q-icon name="error_outline" color="negative" /></template>
        {{ message.error }}
        <template v-if="canRetry" #action>
          <q-btn flat dense no-caps color="primary" label="Retry" @click="emit('retry')" />
        </template>
      </q-banner>

      <div v-if="!isUser && !streaming && message.content" class="bubble-actions">
        <q-btn flat dense round size="sm" icon="content_copy" aria-label="Copy reply" @click="copy(message.content)" />
        <q-btn
          v-if="canRetry"
          flat
          dense
          round
          size="sm"
          icon="refresh"
          aria-label="Regenerate"
          @click="emit('retry')"
        />
      </div>
    </div>
  </div>
</template>
