/** App start: load persisted settings and chats, sync the status bar with dark mode. */
import { defineBoot } from '#q-app';
import { Capacitor } from '@capacitor/core';
import { StatusBar, Style } from '@capacitor/status-bar';
import { Dark } from 'quasar';
import { useChatsStore } from '@/stores/chats';
import { useSettingsStore } from '@/stores/settings';

/** Keep the Android status bar in step with the (system-driven) dark mode. */
async function syncStatusBar(dark: boolean): Promise<void> {
  if (!Capacitor.isNativePlatform()) return;
  await StatusBar.setStyle({ style: dark ? Style.Dark : Style.Light });
}

export default defineBoot(async ({ store }) => {
  const settings = useSettingsStore(store);
  const chats = useChatsStore(store);
  await Promise.all([settings.load(), chats.loadIndex()]);

  await syncStatusBar(Dark.isActive);
  window.matchMedia('(prefers-color-scheme: dark)').addEventListener('change', (event) => {
    void syncStatusBar(event.matches);
  });
});
