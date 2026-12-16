<script setup lang="ts">
import { useQuasar } from 'quasar';
import { computed, ref } from 'vue';
import { isInsecureRemoteUrl } from '@/services/providers';
import { useChatsStore } from '@/stores/chats';
import { useSettingsStore } from '@/stores/settings';

const $q = useQuasar();
const settings = useSettingsStore();
const chats = useChatsStore();

const showKey = ref(false);
const provider = computed(() => settings.activeProvider);
const providerOptions = computed(() =>
  settings.providers.map((p) => ({ label: p.name, value: p.id })),
);
const insecure = computed(() => isInsecureRemoteUrl(provider.value.baseUrl));

async function save(): Promise<void> {
  await settings.save();
  $q.notify({ message: 'Settings saved', icon: 'check', color: 'positive' });
}

function clearChats(): void {
  $q.dialog({
    title: 'Delete all chats?',
    message: 'This removes every conversation stored on this phone.',
    cancel: true,
    ok: { label: 'Delete all', color: 'negative', flat: true },
  }).onOk(() => {
    void deleteAll();
  });
}

async function deleteAll(): Promise<void> {
  for (const chat of [...chats.summaries]) await chats.remove(chat.id);
  $q.notify({ message: 'All chats deleted' });
}
</script>

<template>
  <q-page padding class="settings-page">
    <div class="text-overline text-primary">Provider</div>
    <q-select
      v-model="settings.activeProviderId"
      :options="providerOptions"
      emit-value
      map-options
      outlined
      label="Active provider"
    />

    <div class="q-gutter-y-md q-mt-sm">
      <q-input
        v-model="provider.apiKey"
        outlined
        label="API key"
        autocomplete="off"
        :type="showKey ? 'text' : 'password'"
        :hint="provider.keyHint"
      >
        <template #append>
          <q-icon
            :name="showKey ? 'visibility_off' : 'visibility'"
            class="cursor-pointer"
            @click="showKey = !showKey"
          />
        </template>
      </q-input>

      <q-input v-model="provider.model" outlined label="Model" hint="Exact model id from the provider" />

      <q-input
        v-model="provider.baseUrl"
        outlined
        label="Base URL"
        inputmode="url"
        :hint="provider.protocol === 'anthropic' ? 'Anthropic Messages API' : 'OpenAI-compatible API (…/v1)'"
      />
      <q-banner v-if="insecure" dense rounded class="bg-warning text-dark">
        This URL uses plain http to another device: your key and messages are not encrypted on the network.
      </q-banner>
    </div>

    <div class="text-overline text-primary q-mt-lg">Generation</div>
    <q-input v-model="settings.generation.systemPrompt" outlined autogrow label="System prompt" />
    <div class="q-mt-md">
      <div class="text-caption">Temperature: {{ settings.generation.temperature.toFixed(1) }}</div>
      <q-slider v-model="settings.generation.temperature" :min="0" :max="2" :step="0.1" label />
    </div>
    <q-input
      v-model.number="settings.generation.maxTokens"
      outlined
      type="number"
      label="Max reply tokens"
      :rules="[(v: number) => (v >= 1 && v <= 200000) || 'Between 1 and 200000']"
    />

    <q-btn unelevated color="primary" class="full-width q-mt-md" label="Save" no-caps @click="save" />

    <div class="text-overline text-primary q-mt-xl">Data</div>
    <div class="text-caption text-grey-7">
      Keys and chats are stored only on this phone (excluded from backups) and sent only to the provider you
      choose.
    </div>
    <q-btn flat color="negative" class="q-mt-sm" icon="delete_sweep" label="Delete all chats" no-caps @click="clearChats" />
  </q-page>
</template>
