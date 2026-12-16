<script setup lang="ts">
import { useQuasar } from 'quasar';
import { computed, ref, watch } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { useChatsStore } from '@/stores/chats';
import { useSettingsStore } from '@/stores/settings';
import type { ChatSummary } from '@/types/chat';

const $q = useQuasar();
const route = useRoute();
const router = useRouter();
const chats = useChatsStore();
const settings = useSettingsStore();

const drawerOpen = ref(false);

watch(
  () => chats.storageError,
  (message) => {
    if (message) $q.notify({ type: 'negative', message });
  },
);
const onSettings = computed(() => route.name === 'settings');
const title = computed(() =>
  onSettings.value ? 'Settings' : (chats.current?.title ?? 'New chat'),
);

async function newChat(): Promise<void> {
  chats.startNew();
  drawerOpen.value = false;
  await router.push({ name: 'chat' });
}

async function openChat(id: string): Promise<void> {
  await chats.open(id);
  drawerOpen.value = false;
  await router.push({ name: 'chat' });
}

function renameChat(chat: ChatSummary): void {
  $q.dialog({
    title: 'Rename chat',
    prompt: { model: chat.title, type: 'text', isValid: (v: string) => v.trim().length > 0 },
    cancel: true,
  }).onOk((title: string) => void chats.rename(chat.id, title));
}

function deleteChat(chat: ChatSummary): void {
  $q.dialog({
    title: 'Delete chat?',
    message: `"${chat.title}" will be removed from this phone.`,
    cancel: true,
    ok: { label: 'Delete', color: 'negative', flat: true },
  }).onOk(() => void chats.remove(chat.id));
}

function formatDate(timestamp: number): string {
  const date = new Date(timestamp);
  const today = new Date();
  return date.toDateString() === today.toDateString()
    ? date.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })
    : date.toLocaleDateString([], { month: 'short', day: 'numeric' });
}
</script>

<template>
  <q-layout view="hHh lpR fFf">
    <q-header class="app-header" bordered>
      <q-toolbar>
        <q-btn
          v-if="onSettings"
          flat
          round
          dense
          icon="arrow_back"
          aria-label="Back"
          @click="router.push({ name: 'chat' })"
        />
        <q-btn v-else flat round dense icon="menu" aria-label="Chats" @click="drawerOpen = !drawerOpen" />

        <q-toolbar-title class="column">
          <span class="ellipsis text-subtitle1">{{ title }}</span>
          <q-btn-dropdown
            v-if="!onSettings"
            flat
            dense
            no-caps
            size="sm"
            class="model-picker self-start"
            :label="`${settings.activeProvider.name} · ${settings.activeProvider.model}`"
          >
            <q-list dense>
              <q-item
                v-for="provider in settings.providers"
                :key="provider.id"
                v-close-popup
                clickable
                :active="provider.id === settings.activeProviderId"
                @click="settings.selectProvider(provider.id)"
              >
                <q-item-section>
                  <q-item-label>{{ provider.name }}</q-item-label>
                  <q-item-label caption>{{ provider.model }}</q-item-label>
                </q-item-section>
              </q-item>
            </q-list>
          </q-btn-dropdown>
        </q-toolbar-title>

        <q-btn
          v-if="!onSettings"
          flat
          round
          dense
          icon="tune"
          aria-label="Settings"
          @click="router.push({ name: 'settings' })"
        />
      </q-toolbar>
    </q-header>

    <q-drawer v-model="drawerOpen" overlay bordered :width="300">
      <div class="column full-height">
        <div class="q-pa-md">
          <q-btn unelevated color="primary" icon="add" label="New chat" class="full-width" no-caps @click="newChat" />
        </div>
        <q-scroll-area class="col">
          <q-list>
            <q-item
              v-for="chat in chats.summaries"
              :key="chat.id"
              clickable
              :active="chat.id === chats.current?.id"
              @click="openChat(chat.id)"
            >
              <q-item-section>
                <q-item-label class="ellipsis">{{ chat.title }}</q-item-label>
                <q-item-label caption class="ellipsis">{{ chat.model }} · {{ formatDate(chat.updatedAt) }}</q-item-label>
              </q-item-section>
              <q-item-section side>
                <q-btn flat round dense icon="more_vert" aria-label="Chat actions" @click.stop>
                  <q-menu auto-close>
                    <q-list dense style="min-width: 140px">
                      <q-item clickable @click="renameChat(chat)">
                        <q-item-section>Rename</q-item-section>
                      </q-item>
                      <q-item clickable class="text-negative" @click="deleteChat(chat)">
                        <q-item-section>Delete</q-item-section>
                      </q-item>
                    </q-list>
                  </q-menu>
                </q-btn>
              </q-item-section>
            </q-item>
            <q-item v-if="chats.summaries.length === 0">
              <q-item-section class="text-grey">No chats yet.</q-item-section>
            </q-item>
          </q-list>
        </q-scroll-area>
      </div>
    </q-drawer>

    <q-page-container>
      <router-view />
    </q-page-container>
  </q-layout>
</template>
