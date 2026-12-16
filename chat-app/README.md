# AI Chat — Android app

Chat with AI models on your phone. Bring your own key for a free or paid provider,
or use the **Free Claude Code** proxy app (`../android`) running on the same phone.

- **Providers:** NVIDIA NIM (free tier), OpenRouter (`:free` models), DeepSeek,
  the Free Claude Code proxy, and any OpenAI-compatible server (LM Studio,
  Ollama, llama.cpp, vLLM, Groq…).
- **Chat:** streaming replies with Stop, Markdown, syntax-highlighted code with a
  Copy button, Retry/Regenerate, and saved conversations you can rename or delete.
- **Display:** dark mode follows the system; layout handles edge-to-edge screens
  (Galaxy S25 Ultra, Android 15+).
- **Privacy:** keys and chats stay on the phone, excluded from cloud backup and
  device transfer, and go only to the provider you choose.

## Stack

| Layer | Tech |
| --- | --- |
| UI | Vue 3 (`<script setup>`, Composition API), Quasar 2, Pinia |
| Language | TypeScript strict (`noUncheckedIndexedAccess`, `exactOptionalPropertyTypes`) |
| Native shell | Capacitor 9 (Android) |
| Streaming | `NativeStreamPlugin.java`: native HTTP, so APIs without CORS headers work |
| Storage | Capacitor Preferences (settings), IndexedDB via `idb-keyval` (chats) |
| Quality | ESLint `strictTypeChecked`, `vue-tsc`, Vitest |

```
src/
  services/
    protocols/      openai.ts, anthropic.ts: request building + stream event parsing
    sse.ts          incremental Server-Sent Events parser
    chatClient.ts   protocol + SSE + transport → text deltas, single onFinish
    transport.ts    NativeTransport (Android) / FetchTransport (browser dev)
    markdown.ts     markdown-it (html: false) + highlight.js + DOMPurify
    storage.ts      persistence (plain copies: IndexedDB cannot clone Vue proxies)
  stores/           settings.ts, chats.ts (Pinia setup stores)
  pages/            ChatPage.vue, SettingsPage.vue
android/app/src/main/java/com/aichat/mobile/NativeStreamPlugin.java
```

## Develop

Requires Node 24+.

```bash
npm install
npm run dev          # browser; providers must allow CORS here (the APK does not need it)
npm run lint && npm run typecheck && npm test
```

## Build the APK

Requires JDK 21, Android SDK platform 37, and a UTF-8 locale.

```bash
echo "sdk.dir=$ANDROID_HOME" > android/local.properties
npm run build:android
# -> android/app/build/outputs/apk/release/app-release.apk
```

Without `android/keystore.properties` (`storeFile`, `storePassword`, `keyAlias`,
`keyPassword`), release builds use the debug key. Use your own key if you want
later builds to install as updates over this one.
