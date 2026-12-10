import { fileURLToPath, URL } from 'node:url'
import { resolve } from 'path'
import { defineConfig } from 'vite'
import vitePluginFaviconsInject from 'vite-plugin-favicons-inject'
import vue from '@vitejs/plugin-vue'
import { esbuildCommonjs } from '@originjs/vite-plugin-commonjs'
import autoPreload from 'vite-plugin-auto-preload'
//import vueDevTools from 'vite-plugin-vue-devtools'

// https://vite.dev/config/
export default defineConfig({
  plugins: [
    vitePluginFaviconsInject('src/main/javascript/assets/favicon.png', {
      appName: 'xtreme video',
      appShortName: 'xtreme',
      appDescription: 'Social video',
      display: 'minimal-ui',
      start_url: '/index.html'
    }),
    vue({
      template: {
        compilerOptions: {
          // Vue 3 migration build (#239): compile templates in Vue 2 mode
          compatConfig: { MODE: 2 }
        }
      }
    }),
    autoPreload()
    //vueDevTools(),
  ],
  build: {
    outDir: 'target/generated-resources/webroot',
    commonjsOptions:{
      requireReturnsDefault: 'auto'
    },
    optimizeDeps: {
      esbuildOptions: {
        plugins: [esbuildCommonjs(['react-moment'])]
      }
    },
    rollupOptions: {
      input: {
        main: resolve(__dirname, 'index.html'),
        dashboard: resolve(__dirname, 'dashboard.html'),
      },
      output: {
        manualChunks(id) {
          //if (id.includes('rm-emoji-picker')) return 'rm-emoji-picker'
          if (id.includes('bootstrap')) return 'bootstrap'
          if (id.includes('hls.js')) return 'video'
          if (id.includes('video.js')) return 'video'
          //if (id.includes('/dashboard/')) return 'dashboard'
          //if (id.includes('/store/')) return 'store'
          //if (id.includes('/chat/')) return 'zchat'
          //return 'app'
          //if (id.includes('node_modules')) {
          //  return id.toString().split('node_modules/')[1].split('/')[0].toString();
          //}
        }
      }
    }
  },
  legacy: {
    // Vite 8 changed CommonJS default-import interop. vuex-shared-mutations is a CommonJS
    // bundle, and the dashboard store imports both its default and a named export,
    // which under the new rules gives the module object instead of the function.
    // Restores the Vite 7 behaviour until that package is replaced.
    inconsistentCjsInterop: true
  },
  css: {
    lightningcss: {
      // Vite 8 minifies CSS with LightningCSS, which rejects the old IE star hacks
      // (*display) in emoji-js and rm-emoji-picker; drop them instead of failing.
      errorRecovery: true
    }
  },
  resolve: {
    alias: {
      // Vue 3 migration build (#239): run Vue 2-style code on Vue 3
      vue: '@vue/compat',
      '@': fileURLToPath(new URL('./src/main/javascript', import.meta.url))
    },
  },
})
