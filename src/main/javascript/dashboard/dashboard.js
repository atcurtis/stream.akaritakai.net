import { createApp } from 'vue';
import store from './store/index';
import Dashboard from './Dashboard.vue';

createApp(Dashboard).use(store).mount('#app');
