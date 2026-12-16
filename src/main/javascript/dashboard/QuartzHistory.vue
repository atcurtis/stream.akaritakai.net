<template>
  <div class="text-left">
    <div class="d-flex align-items-center mb-2">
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
  import {followSchedulerEvents} from './scheduling/events.js';

  export default {
    name: 'quartz-history',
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
      // Refresh whenever the scheduler reports a change, while the tab is open.
      this.stopEvents = followSchedulerEvents(this.$store, () => this.refresh({quiet: true}));
    },
    beforeDestroy() {
      if (this.stopEvents) {
        this.stopEvents();
      }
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
