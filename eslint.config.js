// ESLint (flat config): JavaScript and Vue's recommended rules ("npm run lint").
// Formatting is left to the code's existing style; these rules catch mistakes.
import js from '@eslint/js'
import pluginVue from 'eslint-plugin-vue'
import globals from 'globals'

export default [
  { ignores: ['dist/**', 'dist-android/**', 'dist-android-*/**', 'dist-demo/**', 'backend/**', 'node_modules/**', 'android/**'] },
  js.configs.recommended,
  ...pluginVue.configs['flat/recommended'],
  {
    languageOptions: {
      ecmaVersion: 'latest',
      sourceType: 'module',
      globals: globals.browser,
    },
    rules: {
      // Layout rules: the templates keep their own (consistent) formatting.
      'vue/max-attributes-per-line': 'off',
      'vue/singleline-html-element-content-newline': 'off',
      'vue/multiline-html-element-content-newline': 'off',
      'vue/html-self-closing': 'off',
    },
  },
  {
    files: ['*.config.js', '**/*.test.js'],
    languageOptions: { globals: globals.node },
  },
]
