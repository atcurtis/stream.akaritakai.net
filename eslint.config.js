import js from '@eslint/js'
import pluginVue from 'eslint-plugin-vue'
import globals from 'globals'

export default [
  {
    name: 'app/files-to-lint',
    files: ['**/*.{js,mjs,jsx,vue}'],
  },

  {
    name: 'app/files-to-ignore',
    ignores: [
      '**/dist/**',
      '**/dist-ssr/**',
      '**/coverage/**',
      // Maven build output (bundled JS) and the Node install used by frontend-maven-plugin
      'target/**',
      'node/**',
    ],
  },

  js.configs.recommended,
  ...pluginVue.configs['flat/vue2-essential'],

  {
    // The dashboard runs bootstrap-vue-next, a Vue 3 library, and binds its models with Vue 3's
    // v-model:prop (#290). Drop this once the config moves to flat/essential (#239).
    name: 'app/vue3-v-model-arguments',
    files: ['src/main/javascript/dashboard/**/*.vue'],
    rules: {
      'vue/no-v-model-argument': 'off',
    },
  },

  {
    name: 'app/browser-globals',
    files: ['src/**/*.{js,mjs,jsx,vue}'],
    languageOptions: {
      globals: {
        ...globals.browser,
      },
    },
  },

  {
    // Run by Rhino on the server alongside users' scripts: ES5 syntax, no browser, console, localStorage,
    // fetch and CSV are ours to define, and Rhino provides Proxy and Promise.
    name: 'app/rhino-scripts',
    files: ['src/main/resources/**/*.js'],
    languageOptions: {
      ecmaVersion: 5,
      sourceType: 'script',
      globals: {
        console: 'writable',
        localStorage: 'writable',
        fetch: 'writable',
        CSV: 'writable',
        Promise: 'readonly',
        Proxy: 'readonly',
      },
    },
    rules: {
      'no-unused-vars': ['error', {caughtErrors: 'none'}],
    },
  },

  {
    name: 'app/node-globals',
    files: ['*.config.{js,mjs}'],
    languageOptions: {
      globals: {
        ...globals.node,
      },
    },
  },
]
