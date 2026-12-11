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

Tried in #290, on the branch `experiment/239-bootstrap-vue-next`: the whole
dashboard now runs on `bootstrap-vue-next` 1.4.2 and Bootstrap 5.3.9, with
`bootstrap-vue`, `portal-vue` and the npm `overrides` entry removed. The rest of
the app stays on `@vue/compat`. Results are in
[Option B in practice](#option-b-in-practice-290) below.

`bootstrap-vue-next` 1.4.2 is a stable release, actively maintained (released this
month, about 100k downloads a week), with peer `vue ^3.5.13` and
`bootstrap ^5.3.0`. It has every component the dashboard uses, including
`BFormRow`. The online migration guide returned 404 when checked, so everything
below was checked against the 1.4.2 sources and type definitions in
`node_modules`.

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

## Option B in practice (#290)

The dashboard was moved to `bootstrap-vue-next` 1.4.2 and Bootstrap 5.3.9 on
`experiment/239-bootstrap-vue-next`. It builds and every pane works on a running
server. The diff touches the 15 dashboard components, `dashboard.js`, a new
`dashboard/confirm.js`, `package.json` and the lint config.

### Install

- `createBootstrap()` does **not** register components; it only installs the
  orchestrator, registry and defaults plugins. `dashboard.js` registers the 20
  components the dashboard uses by hand, so the rest of the library is
  tree-shaken.
- Bootstrap 5's CSS and `bootstrap-vue-next/dist/bootstrap-vue-next.css` are
  imported in `dashboard.js`; the SCSS imports in `Dashboard.vue` are gone.
- The template is wrapped in `<b-app>`, which hosts the orchestrated modals.

### The migration build breaks `bootstrap-vue-next`'s internals in Vue 2 mode

This is the one finding that is not in any release note. With the whole app
compiled in Vue 2 mode (`MODE: 2`), `bootstrap-vue-next`'s own internal
components also run under Vue 2 rules: listeners and `class`/`style` are no
longer in `$attrs` (`INSTANCE_LISTENERS`, `INSTANCE_ATTRS_CLASS_STYLE`), an
attribute bound to `false` is dropped (`ATTR_FALSE_VALUE`), and `v-model` turns
into `value`/`input` (`COMPONENT_V_MODEL`). The library passes listeners down
through `$attrs`, so, for example, the internal `BTr` lost its `onClick` and table
rows could not be selected. Some of those internals (`BTabsNavItems`,
`BTabsTabContent`) are not exported, so they cannot be opted out one by one.

The fix: the dashboard app runs in Vue 3 mode (`configureCompat({ MODE: 3 })` in
`dashboard.js`), and each of our 15 dashboard components opts back into Vue 2
behaviour with `compatConfig: { MODE: 2 }`. `vue2-code-editor` is wrapped the same
way (`{ ...VueCodeEditor, compatConfig: { MODE: 2 } }`). The viewer page is
unchanged. Those `compatConfig` lines come out with the migration build.

### What mapped cleanly

- **`$bvModal.msgBoxConfirm`** (6 calls in 4 files) becomes `confirm()` from a
  new `useConfirm()` in `dashboard/confirm.js`. It calls `useModal().create()`
  with `noHeader`, `size: 'sm'` and `buttonSize: 'sm'` to keep the old look,
  awaits `show()`, returns `event.trigger === 'ok'`, and destroys the modal
  afterwards. The components call it from `setup()`.
- **`b-modal`** forms: `show()`/`hide()` and the preventable `@ok` event work as
  before.
- **`b-table`**: `busy.sync` becomes `v-model:busy`; `:items` given a function
  becomes `:provider`; `filter-included-fields` becomes `filterable`; `refresh()`,
  `select-mode`, `selectable`, `#cell(name)` and `#table-busy` are unchanged.
- **`b-tabs`** with `v-model` for the active tab becomes `v-model:index`.
- **`b-alert` with `:show`** works unchanged. (An earlier version of this document
  said there is no `show` prop; there is, from the shared show/hide props, and it
  is reactive.)
- **Form components** (`BFormGroup`, `BFormInput`, `BFormSelect`, `BFormTextarea`,
  `BFormCheckbox(Group)`, `BFormRadioGroup`, `BFormRow`, `BForm`): unchanged
  except `@change` on `BFormSelect`, below.
- **Class renames**: `ml-`/`mr-` to `ms-`/`me-` and `text-left` to `text-start`.

### What did not map cleanly

- **Row selection**: with `primary-key` set, `row-selected` emits the selected
  rows' primary *keys*, not the items. `StreamControl.vue` and `EmojiTool.vue`
  now use `@row-clicked` (`{ item, index, event }`). The selected row also stays
  selected across a provider refresh now.
- **Row details**: `#row-details` becomes `#row-expansion`, `toggleDetails`
  becomes `toggleExpansion`, and `_showDetails` on the item is replaced by
  `v-model:expanded-items`, which holds primary keys and survives a refresh. That
  makes `keepExpanded()` in `scheduling/schedule.js` (and its test) unnecessary;
  both are removed, leaving 42 tests.
- **Lazy tabs**: in `bootstrap-vue` a `lazy` tab was unmounted again when you left
  it. In `bootstrap-vue-next` it stays mounted unless it also has `unmount-lazy`.
  The Variables, Jobs and Triggers tabs now have both, so their polling and their
  modals go away when the tab is left, as before.
- **`BFormSelect` emits no `change`** event, only `update:modelValue`. The
  Script pane's "Load a saved script" select uses `@update:model-value`.
- **Form layout**: Bootstrap 5 has no `.form-group`, and `BFormGroup` renders as
  `.b-form-group` with no margin; its label is a `.form-label`, which our
  `Dashboard.vue` style forced to an 80pt inline block. `Dashboard.vue` now gives
  `.b-form-group` a 1rem bottom margin, applies the 80pt label rule only to our
  own `.form-group > .form-label`, and makes `.form-text` a block again (it is
  inline in Bootstrap 5).
- **Lint**: `flat/vue2-essential` flags `v-model:busy`, `v-model:index` and
  `v-model:expanded-items` (`vue/no-v-model-argument`). `eslint.config.js` turns
  that rule off for the dashboard `.vue` files until the config moves to
  `flat/essential`. The error count is then the same 38 as `master`.

### Visual changes

Mostly Bootstrap 5's own: the system font stack, a brighter primary blue
(`#0d6efd` instead of `#007bff`), table rows with a bottom border instead of a top
border, a `table-light` header, sortable columns showing an arrow icon, a selected
row shaded `table-primary`, and tab panes fading in. The Jobs action buttons wrap onto more lines. The Script pane's button
bar and the empty "Is Remote" and "Is Standby" values on Quartz Status look the
same as on the current build.

### Migration warnings left on the dashboard

None from `bootstrap-vue-next`. What is left is ours or known: `COMPONENT_ASYNC`
for the 8 async dashboard components, and `COMPONENT_V_MODEL`, `RENDER_FUNCTION`
and `OPTIONS_BEFORE_DESTROY` from `vue2-code-editor`. (The dev console also shows
`alwaysTrue is not defined` three times from `EmojiTool.vue`; that bug is on
`master` too.)

### Bundle sizes

Production build (Vite 8.4), bytes, gzip level 9 in brackets:

| | Before (`bootstrap-vue`) | After (`bootstrap-vue-next`) | Change |
|---|---|---|---|
| `bootstrap` JS chunk | 653,233 (190,301) | 367,433 (119,187) | −44% (−37%) |
| `bootstrap` CSS | 222,711 (32,264) | 272,272 (36,536) | +22% (+13%) |
| Dashboard first load (JS + CSS in `dashboard.html`) | 961,886 (252,805) | 726,442 (186,405) | −24% (−26%) |
| All JS the dashboard can load | 2,104,333 (608,143) | 1,819,332 (537,486) | −14% (−12%) |
| All CSS the dashboard can load | 223,694 (32,966) | 273,787 (37,544) | +22% (+14%) |

Both `bootstrap` chunks also hold the Vue compat runtime, because the
`manualChunks` rule matches on "bootstrap" and Rolldown puts shared dependencies
there. Bootstrap 5's CSS is larger (CSS variables, utilities), but the JS saving
is much larger. The ">500 kB chunk" warning remains.

### How it was checked

- `mvn package` (Java 25) passes; the 42 JavaScript tests pass; ESLint reports
  the same 38 errors as `master`.
- On the production build served by the Java server, and on the Vite dev server
  for migration warnings, in the browser:
  - API key form; Stream Status; Viewers.
  - Actions: the media table loads from the provider, filtering refreshes it,
    clicking a row fills the name, Enable Chat shows its alert.
  - Chat Log shows a message sent from the viewer page.
  - Emojis: clicking a row fills name and URL; Update works.
  - Scheduling: Status; Variables add, edit (with the JSON validation message),
    and delete through the confirm dialog, with Cancel keeping the variable; Jobs
    list, the New job and Run modals, creating and deleting a job; Triggers: the
    form's error alert, a weekly trigger giving `0 0 17 ? * THU`, expanding its
    details, Pause and Resume (the details stay open), deleting it, and the recent
    firings table; leaving the lazy tabs unmounts them.
  - Script: save, run `print('x')` with its output shown, New, load from the
    select, the unsaved-changes confirm, and delete through the confirm.
  - Server Log streams.
- **Live playback**: the test clip played in the viewer to 0:11, then the viewer
  went back to "Waiting for the stream to go live", while the dashboard showed the
  stream running.

### Not tested

- Browsers other than the desktop app's built-in Chromium; narrow and mobile
  widths; keyboard-only and screen-reader use of the new modals and tabs.
- Dark mode (Bootstrap 5.3's `data-bs-theme`), which the dashboard does not use.
- More than one dashboard tab open at once (`vuex-shared-mutations`).
- A long-running session, or a large server log or media list.
- Side-by-side screenshots are not included; the differences are listed above.

### Recommendation

Make option B the end state of #239. Every dashboard feature maps, the diff is
moderate, and the dashboard loads about a quarter less on first visit. The
`MODE: 3` / `MODE: 2` split is the only unusual part, and it is temporary: it is
what lets `bootstrap-vue-next` run while the rest of the app is still on the
migration build, and it goes away with `@vue/compat`. Do the move as stage 2 of
the sequence below, after the stage 1 clean-ups, and review the visual changes
with the dashboard's users before it lands.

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
async-component and `beforeDestroy` warnings in this experiment. On the
`bootstrap-vue-next` branch, the dashboard's remaining warnings come only from our
async components and `vue2-code-editor`.

## Suggested sequence

1. **Vue 3 and Vite 8 on the migration build.** The two commits on this branch,
   plus: the mechanical fixes above, a replacement for `vuex-shared-mutations`
   (removing `inconsistentCjsInterop`), and virtual scrolling or a line cap in
   `LogView.vue`. This lifts the Vite ceiling.
2. **Dashboard to `bootstrap-vue-next` and Bootstrap 5** (option B), in one
   change covering the dashboard files. Done on
   `experiment/239-bootstrap-vue-next`; see "Option B in practice" above.
3. **Replace `vue2-code-editor`**, then remove `@vue/compat`, the `vue` alias, the
   `compatConfig` lines and `configureCompat()` call added in stage 2, and switch
   the lint config. Issue #239 can then close.
