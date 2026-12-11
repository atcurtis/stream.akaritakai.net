<template>
  <div class="text-start mt-4">
    <div class="d-flex align-items-center mb-2">
      <h5 class="mb-0 me-3">Recent firings</h5>
      <b-button size="sm" variant="outline-secondary" @click="refresh()">Refresh</b-button>
    </div>
    <b-table small striped head-variant="light" :fields="fields" :items="events" :busy="loading"
             show-empty empty-text="Nothing has fired yet">
      <template #cell(time)="data">{{ formatLocal(data.value) }}</template>
      <template #cell(trigger)="data">{{ keyText(data.value) }}</template>
      <template #cell(job)="data">{{ keyText(data.value) }}</template>
      <template #cell(durationMs)="data">{{ formatDuration(data.value) }}</template>
      <template #cell(outcome)="data">
        <span v-if="data.item.error" class="text-danger">{{ data.item.error }}</span>
        <span v-else>{{ data.item.result }}</span>
      </template>
    </b-table>
  </div>
</template>

<script>
  import {post, errorMessage} from './scheduling/api.js';
  import {formatLocal, formatDuration} from './scheduling/schedule.js';

  export default {
    name: 'quartz-history',
    compatConfig: {MODE: 2}, // Vue 2 behaviour for our own code; the dashboard defaults to Vue 3 (#290)
    data() {
      return {
        events: [],
        loading: false,
        fields: [
          {key: 'time'},
          {key: 'trigger'},
          {key: 'job'},
          {key: 'reason'},
          {key: 'durationMs', label: 'Duration'},
          {key: 'outcome', label: 'Result / error'},
        ],
      };
    },
    mounted() {
      this.refresh();
    },
    methods: {
      formatLocal,
      formatDuration,
      keyText(key) {
        return key ? `${key.group}.${key.name}` : '';
      },
      /** quiet: a background refresh, which neither shows the busy state nor reports errors. */
      refresh({quiet = false} = {}) {
        this.loading = !quiet;
        return post(this.$store, '/quartz/history', {limit: 100})
          .then(data => { this.events = data.events || []; })
          .catch(error => {
            if (!quiet) {
              this.$emit('showResult', {success: false, message: errorMessage(error)});
            }
          })
          .finally(() => { this.loading = false; });
      },
    },
  };
</script>
