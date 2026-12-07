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
      // Vendored Ace editor modules
      'public/mode-javascript.js',
      'public/theme-monokai.js',
    ],
  },

  js.configs.recommended,
  ...pluginVue.configs['flat/vue2-essential'],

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
    name: 'app/node-globals',
    files: ['*.config.{js,mjs}'],
    languageOptions: {
      globals: {
        ...globals.node,
      },
    },
  },
]
