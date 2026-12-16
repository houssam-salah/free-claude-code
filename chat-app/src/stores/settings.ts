import { defineStore } from 'pinia';
import { computed, ref } from 'vue';
import { DEFAULT_PROVIDER, cloneDefaultProviders, normalizeBaseUrl } from '@/services/providers';
import { settingsStorage } from '@/services/storage';
import type { GenerationSettings, ProviderConfig } from '@/types/chat';

const DEFAULT_GENERATION: GenerationSettings = {
  systemPrompt: 'You are a helpful assistant. Answer concisely and use Markdown for code.',
  temperature: 0.7,
  maxTokens: 4096,
};

export const useSettingsStore = defineStore('settings', () => {
  const providers = ref<ProviderConfig[]>(cloneDefaultProviders());
  const activeProviderId = ref<string>(DEFAULT_PROVIDER.id);
  const generation = ref<GenerationSettings>({ ...DEFAULT_GENERATION });
  const loaded = ref(false);

  const activeProvider = computed<ProviderConfig>(
    () =>
      providers.value.find((p) => p.id === activeProviderId.value) ??
      providers.value[0] ?? { ...DEFAULT_PROVIDER },
  );

  /** True when the active provider has what it needs to send a request. */
  const isConfigured = computed(() => {
    const p = activeProvider.value;
    const needsKey = !p.baseUrl.startsWith('http://');
    return Boolean(p.baseUrl.trim() && p.model.trim() && (!needsKey || p.apiKey.trim()));
  });

  function providerById(id: string): ProviderConfig | undefined {
    return providers.value.find((p) => p.id === id);
  }

  async function load(): Promise<void> {
    const stored = await settingsStorage.load();
    if (stored) {
      // Merge stored values over defaults so new built-in providers appear after updates.
      const byId = new Map((stored.providers ?? []).map((p) => [p.id, p]));
      providers.value = cloneDefaultProviders().map((preset) => {
        const saved = byId.get(preset.id);
        return saved
          ? { ...preset, baseUrl: saved.baseUrl, apiKey: saved.apiKey, model: saved.model }
          : preset;
      });
      if (stored.activeProviderId && providerById(stored.activeProviderId)) {
        activeProviderId.value = stored.activeProviderId;
      }
      generation.value = { ...DEFAULT_GENERATION, ...stored.generation };
    }
    loaded.value = true;
  }

  async function save(): Promise<void> {
    providers.value = providers.value.map((p) => ({
      ...p,
      baseUrl: normalizeBaseUrl(p.baseUrl),
      model: p.model.trim(),
      apiKey: p.apiKey.trim(),
    }));
    await settingsStorage.save({
      providers: providers.value,
      activeProviderId: activeProviderId.value,
      generation: generation.value,
    });
  }

  async function selectProvider(id: string): Promise<void> {
    if (!providerById(id)) return;
    activeProviderId.value = id;
    await save();
  }

  return {
    providers,
    activeProviderId,
    activeProvider,
    generation,
    loaded,
    isConfigured,
    providerById,
    load,
    save,
    selectProvider,
  };
});
