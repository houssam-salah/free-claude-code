import { registerPlugin, type PluginListenerHandle } from '@capacitor/core';

export interface StreamChunkEvent {
  readonly id: string;
  readonly text: string;
}

export interface StreamHttpErrorEvent {
  readonly id: string;
  readonly status: number;
  readonly body: string;
}

export interface StreamFailureEvent {
  readonly id: string;
  readonly message: string;
}

export interface StreamEndEvent {
  readonly id: string;
}

export interface StartStreamOptions {
  /** Caller-chosen id: events can arrive before start() resolves. */
  readonly id: string;
  readonly url: string;
  readonly headers: Readonly<Record<string, string>>;
  readonly body: string;
}

/**
 * Native HTTP streaming (android/.../NativeStreamPlugin.kt). Runs outside the WebView,
 * so provider APIs without CORS headers work and responses stream as they arrive.
 */
export interface NativeStreamPlugin {
  start(options: StartStreamOptions): Promise<void>;
  cancel(options: { readonly id: string }): Promise<void>;
  addListener(event: 'chunk', listener: (e: StreamChunkEvent) => void): Promise<PluginListenerHandle>;
  addListener(event: 'httpError', listener: (e: StreamHttpErrorEvent) => void): Promise<PluginListenerHandle>;
  addListener(event: 'failure', listener: (e: StreamFailureEvent) => void): Promise<PluginListenerHandle>;
  addListener(event: 'end', listener: (e: StreamEndEvent) => void): Promise<PluginListenerHandle>;
}

export const NativeStream = registerPlugin<NativeStreamPlugin>('NativeStream');
