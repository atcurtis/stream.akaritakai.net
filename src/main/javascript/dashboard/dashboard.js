import { createApp } from 'vue';
import { store } from './store/index';
import { Dashboard } from './Dashboard.vue';

const app = createApp(Dashboard);
app.use(store)
app.mount('#app');
