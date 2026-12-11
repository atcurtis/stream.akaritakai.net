import { configureCompat, createApp } from 'vue';
import {
  createBootstrap, BAlert, BApp, BBadge, BButton, BCol, BForm, BFormCheckbox, BFormCheckboxGroup, BFormGroup,
  BFormInput, BFormRadioGroup, BFormRow, BFormSelect, BFormTextarea, BLink, BModal, BSpinner, BTab, BTable, BTabs
} from 'bootstrap-vue-next';
import 'bootstrap/dist/css/bootstrap.css';
import 'bootstrap-vue-next/dist/bootstrap-vue-next.css';
import store from './store/index';
import Dashboard from './Dashboard.vue';

// Migration build (#239): the dashboard runs in Vue 3 mode, because bootstrap-vue-next is a Vue 3 library
// and breaks under Vue 2 compat behaviour: v-model becomes value/input, attributes bound to false are dropped,
// and listeners, class and style are left out of $attrs, so its internal components (BTr, BTabsNavItems, ...)
// lose their click handlers. Not all of those components are exported, so they can't opt out one by one.
// Instead each of our own components opts back into Vue 2 behaviour with compatConfig: {MODE: 2}.
configureCompat({ MODE: 3 });

const app = createApp(Dashboard).use(store).use(createBootstrap());

// Register only the components the dashboard uses, so the rest of bootstrap-vue-next is tree-shaken.
const components = {
  BAlert, BApp, BBadge, BButton, BCol, BForm, BFormCheckbox, BFormCheckboxGroup, BFormGroup, BFormInput,
  BFormRadioGroup, BFormRow, BFormSelect, BFormTextarea, BLink, BModal, BSpinner, BTab, BTable, BTabs
};
for (const [name, component] of Object.entries(components)) {
  app.component(name, component);
}

app.mount('#app');
