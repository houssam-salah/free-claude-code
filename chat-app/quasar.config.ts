import { defineConfig } from '#q-app';

export default defineConfig(() => ({
  boot: ['init'],
  css: ['app.scss'],
  extras: ['material-icons'],
  build: {
    target: {
      browser: ['es2022', 'chrome111'],
    },
    typescript: {
      strict: true,
      vueShim: true,
    },
    vueRouterMode: 'hash',
    // Capacitor serves the SPA from the app bundle: relative asset paths are required.
    publicPath: './',
  },
  devServer: {
    open: false,
  },
  framework: {
    config: {
      dark: 'auto',
      notify: { position: 'top', timeout: 2500 },
    },
    plugins: ['Notify', 'Dialog', 'Dark'],
  },
  animations: [],
}));
