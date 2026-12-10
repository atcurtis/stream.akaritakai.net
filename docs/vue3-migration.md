# Moving the frontend to Vue 3 (issue #239)

Findings from the `experiment/239-vue3` branch, December 2026. The branch is an
experiment and is not meant to be merged as it stands.

## Summary

- **The Vite ceiling can be lifted now.** With the Vue 3 migration build
  (`@vue/compat`), the existing Vue 2 code runs on Vue 3.5 with a small diff,
  and the app builds and runs on Vite 8. Both are working on this branch, and were
  checked against a running server.
- **The real work is `bootstrap-vue`.** It is the only large Vue 2-only dependency.
  It runs under the migration build, but getting off the migration build means
  moving the dashboard to `bootstrap-vue-next` and Bootstrap 5: 147 component uses
  in 11 dashboard files. The viewer page does not use Bootstrap at all.
- **Everything else is small**: two Vue 2-only components to replace (one already
  done here), one unmaintained CommonJS store plugin, and mechanical fixes in our
  own code.

Recommended order: land the migration-build stage (with the clean-ups listed
below) to get Vue 3 and Vite 8, then migrate the dashboard to `bootstrap-vue-next`,
then remove the migration build.

## What the branch does

### Stage 1: Vue 3 through the migration build (commit c82babd)

- `vue` 3.5.47 and `@vue/compat`, aliased as `vue` in `vite.config.js`, with
  templates compiled in Vue 2 mode (`compatConfig: { MODE: 2 }`).
- `@vitejs/plugin-vue` 6 replaces `@vitejs/plugin-vue2`.
- Vuex 4. Both stores use `createStore()` and both entry points use
  `createApp(...).use(store).mount('#app')`, because Vuex 4 has no `Vue.use(Vuex)`.
  `$emoji` and `$emojipicker` move to `app.config.globalProperties`.
- `bootstrap-vue` 2.23 stays. An npm `overrides` entry lets its `portal-vue`
  dependency accept Vue 3; without it, npm refuses to install.
- `@femessage/log-viewer` is replaced by a small `dashboard/LogView.vue` (see below).
- `simplebar-vue` was not imported anywhere and is removed.

### Stage 1b: Vite 8 (commit 0f000b9)

Vite 8.4.2 builds the app with two config changes:

- `css.lightningcss.errorRecovery: true`. Vite 8 minifies CSS with LightningCSS,
  which rejects the old IE `*display` hack in the CSS shipped by `emoji-js` and
  `rm-emoji-picker`. Without this, the build fails, and the favicon plugin's
  `NO_FILES_FOUND` error at the end of the build hides the real cause.
- `legacy.inconsistentCjsInterop: true`. Vite 8 changed how a default import from
  a CommonJS package is resolved. The dashboard store imports both the default
  and a named export from `vuex-shared-mutations`, and under the new rules the
  default import is the module object: the dashboard failed to start with
  `(0, D.default) is not a function`. Replacing that package removes the need for
  this switch.

Bundle sizes are unchanged within a few kB. The existing "chunk larger than
500 kB" warning is the same on Vite 7.

### How it was checked

The server jar was built from the branch (`mvn package`; `npm ci` accepts the
new lockfile) and run against a local config. In the browser, on the production
build served by the Java server, and on the Vite dev server for the migration
warnings:

- **Viewer**: loads; chat enabled, nick set, a message with `:thumbs_up:` and
  `:smile:` rendered as emoji; emoji picker opens.
- **Dashboard**: API key form; every pane renders, including the lazy Variables,
  Jobs and Triggers panes; a variable added in a `b-modal` form and deleted
  through `$bvModal.msgBoxConfirm`; a script run with `print()` shows its output
  (the #273 format) in the new log view; the Server Log pane streams.
- The 43 JavaScript tests pass. ESLint reports the same 38 errors as `master`
  (all pre-existing).

- **Live playback** (`StreamVideo.vue`, video.js and hls.js), on the Vite 8
  production build, with a short local test clip (an 11-second, three-rendition
  HLS stream). The viewer was open before the stream started and picked it up on
  its own. The video played at 1080p through hls.js, the control bar showed the
  title and `0:03 / 0:11` (`videojs.time.formatTime`), and mute and unmute worked.
  When the clip ended, the viewer went back to "Waiting for the stream to go
  live", so the player teardown in `beforeDestroy` runs under the migration build.
  No console errors. (The player mutes itself when the browser blocks autoplay, as
  on `master`.)

## Dependency inventory

| Package | Today | Vue 3 status | Plan |
|---|---|---|---|
| `vue` | 2.7.16 (end of life) | 3.5.47 | Done here, through `@vue/compat` for now |
| `vuex` | 3.6 | 4.1.0 | Done here. Pinia is optional; see below |
| `vuex-persistedstate` | 4.1.0 | Supports Vuex 4 (peer `^3 \|\| ^4`) | Works unchanged |
| `vuex-shared-mutations` | 1.0.2 (2022, CommonJS) | No peer range; works with Vuex 4 | Replace: cause of the Vite 8 interop switch |
| `bootstrap-vue` + `bootstrap` 4 | 2.23.1 + 4.6 | Vue 2 only; runs under the migration build | Replace with `bootstrap-vue-next` 1.4 + Bootstrap 5 |
| `@femessage/log-viewer` | 1.5.0 (2022) | Fails even under the migration build | Replaced here by `LogView.vue` |
| `vue2-code-editor` + `brace` | 0.0.6 + Ace 1.2 (2017) | Works under the migration build | Replace with a small wrapper on `ace-builds` |
| `simplebar-vue` | 2.4.0 | Unused | Removed here |
| `@vitejs/plugin-vue2` | 2.3.4 | Vue 2 only | Replaced by `@vitejs/plugin-vue` 6 |
| `rm-emoji-picker`, `emoji-js`, `emoticon`, `hls.js`, `video.js`, `axios`, `luxon` | | Not Vue libraries | No change |

### Why `@femessage/log-viewer` fails

Its `vue-virtual-scroll-list` 1.x registers itself with `Vue.component(name, def)`
and uses the return value as its component. In Vue 2 that returns the component;
under the migration build it returns the app object. The log viewer then renders
with Vue's top-level `render(vnode, container)` and no container, and both the
Script and Server Log panes fail to render.

`LogView.vue` keeps the old look: a dark panel, numbered lines, and it follows
the newest line unless the reader has scrolled up. It renders every line, so a
long server log needs virtual scrolling (for example `vue-virtual-scroller` 3,
which supports Vue 3) or a line cap before this is final.

## Options for the component library

`bootstrap-vue` covers the whole dashboard: 19 components, 147 uses. The largest
users are `QuartzJobs.vue` (37 uses), `QuartzTriggerForm.vue` (36),
`StreamControl.vue` (16), `QuartzVariables.vue` (16) and `Dashboard.vue` (15).

### A. Stay on the migration build with `bootstrap-vue` (what this branch does)

- Gets Vue 3 and Vite 8 now, with a small diff.
- But `bootstrap-vue` is in maintenance only, and Bootstrap 4 reached end of life
  in January 2023. The migration build is meant as a temporary step: it ships a
  larger runtime and logs deprecation warnings in development, and it needs the
  `portal-vue` npm override.
- Fine as a stage, not as an end state.

### B. `bootstrap-vue-next` with Bootstrap 5 (recommended end state)

Being investigated in #290, on the branch `experiment/239-bootstrap-vue-next`.

`bootstrap-vue-next` 1.4.2 is a stable release, actively maintained (released this
month, about 100k downloads a week), with peer `vue ^3.5.13` and
`bootstrap ^5.3.0`. It has every component the dashboard uses, including
`BFormRow`. Changes the dashboard would need, from the 1.4.2 type definitions
(the online migration guide returned 404 when checked):

- **Install**: `app.use(createBootstrap())`, and import Bootstrap 5's CSS. Modals
  created from code need an orchestrator: wrap the app in `<BApp>`.
- **`$bvModal.msgBoxConfirm`** (6 calls in 4 files): becomes
  `useModal().create({ body, okTitle, okVariant }).show()`, which returns a promise
  that resolves with the trigger event. `useModal()` is a composable, so the
  Options API components call it from `setup()` and expose it.
- **`b-table`** (7 tables): `busy.sync` becomes `v-model:busy` (these are the two
  `.sync` uses that Vue 3 lint flags). `filter-included-fields` becomes `filterable`.
  `@row-selected` with `select-mode` becomes `selectable` with
  `v-model:selected-items`. `sortBy` is now an array of `{ key, order }`. The
  `#cell(name)` slots keep the same syntax.
- **`b-tabs`** with `v-model` for the active tab: use the `index` prop
  (`v-model:index`). `modelValue` is now a separate value, not the numeric index.
- **`b-alert`** (2 uses with `:show`): visibility is the alert's `v-model`; there is
  no `show` prop.
- **Bootstrap 5 classes in our templates**: `ml-`/`mr-`/`pl-`/`pr-` become
  `ms-`/`me-`/`ps-`/`pe-` (29 uses in 6 files); `text-left`/`text-right` become
  `text-start`/`text-end` (4); `form-row` and the plain `form-group` class no
  longer exist (`form-group` was only a bottom margin).
- `Dashboard.vue` imports `bootstrap/scss/bootstrap` and
  `bootstrap-vue/src/index.scss`; this becomes Bootstrap 5's SCSS.

The two libraries cannot be mixed on one page (both register `b-*` components,
and Bootstrap 4 and 5 CSS conflict), so the dashboard moves in one change. The
viewer page is not affected.

### C. Bootstrap 5 CSS with no component library

Write plain Bootstrap 5 markup, and our own small table, modal and tabs
components. This removes a dependency, but means writing and owning sorting,
filtering, busy state, modal focus handling and the confirm dialog ourselves:
more code than option B for the same result. Not recommended.

### D. A different component library (for example PrimeVue or Vuetify)

An alternative component library is being evaluated separately, outside this repository.

Every dashboard template would be rewritten and the dashboard would look
different. Nothing in the dashboard needs more than Bootstrap provides. Not
recommended.

## Other choices

- **Store: Vuex 4 or Pinia.** Vuex 4 is a drop-in that already works here, and
  it is what the Vue team keeps maintained for existing apps. Pinia is the
  recommended store for new code, but moving means rewriting the 7 store modules,
  52 `this.$store` uses and 32 `map*` helpers, and replacing both store plugins
  (`pinia-plugin-persistedstate` exists; there is no Pinia equivalent of
  `vuex-shared-mutations`). Recommendation: stay on Vuex 4 for this migration.
- **Code editor.** `vue2-code-editor` is about 80 lines around Ace and works under
  the migration build. For plain Vue 3, replace it with a similar small component
  on `ace-builds` (current Ace, 1.45) rather than `vue3-ace-editor`, whose last
  release was in November 2023. This also replaces `brace`, which ships Ace 1.2
  from 2017.
- **`vuex-shared-mutations`.** It shares a few mutations between tabs over
  `BroadcastChannel`. A short store plugin of our own does the same thing, and
  removes the Vite 8 interop switch.

## Work remaining in our own code

- 20 async components (`() => import(...)`) in 6 files need
  `defineAsyncComponent()`.
- `beforeDestroy` becomes `beforeUnmount` in 6 components: `App.vue`,
  `StreamVideo.vue`, `chat/ChatView.vue`, `chat/ChatContent.vue`,
  `dashboard/QuartzJobs.vue` and `dashboard/QuartzTriggers.vue`.
- `Vue.nextTick` in `chat/ChatInput.vue` (4 uses) becomes `this.$nextTick` or the
  `nextTick` import.
- The lint config uses `flat/vue2-essential`; switch it to `flat/essential` once
  the migration build is gone.

With those done, the viewer page logs no migration warnings; it only raised the
async-component and `beforeDestroy` warnings in this experiment. Every other
warning on the dashboard comes from `bootstrap-vue`'s own internals.

## Suggested sequence

1. **Vue 3 and Vite 8 on the migration build.** The two commits on this branch,
   plus: the mechanical fixes above, a replacement for `vuex-shared-mutations`
   (removing `inconsistentCjsInterop`), and virtual scrolling or a line cap in
   `LogView.vue`. This lifts the Vite ceiling.
2. **Dashboard to `bootstrap-vue-next` and Bootstrap 5** (option B), in one
   change covering the 11 dashboard files.
3. **Replace `vue2-code-editor`**, then remove `@vue/compat`, the `vue` alias, the
   `portal-vue` override and `bootstrap-vue`, and switch the lint config. Issue
   #239 can then close.
