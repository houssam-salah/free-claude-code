import type { CapacitorConfig } from '@capacitor/cli';

const config: CapacitorConfig = {
  appId: 'com.aichat.mobile',
  appName: 'AI Chat',
  webDir: 'dist/spa',
  android: {
    // Release builds must not expose the WebView to chrome://inspect.
    webContentsDebuggingEnabled: false,
  },
};

export default config;
