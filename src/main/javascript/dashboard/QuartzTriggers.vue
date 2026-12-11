<template>
  <div class="text-start">
    <div class="d-flex mb-2">
      <b-button variant="outline-secondary" class="me-2" @click="refresh()">Refresh</b-button>
      <b-button variant="primary" @click="openForm()">New trigger</b-button>
    </div>
    <b-table small striped hover head-variant="light" :fields="fields" :items="triggers" :busy="loading"
             show-empty empty-text="No triggers" primary-key="id"
             v-model:expanded-items="expanded">
      <template #cell(trigger)="data">
        <b-link @click="data.toggleExpansion">{{ keyText(data.item.key) }}</b-link>
      </template>
      <template #cell(job)="data">{{ keyText(data.item.job) }}</template>
      <template #cell(schedule)="data">{{ describeSchedule(data.item) }}</template>
      <template #cell(nextFireTime)="data">{{ formatLocal(data.value) }}</template>
      <template #cell(state)="data">
        <b-badge :variant="stateVariant(data.value)">{{ data.value }}</b-badge>
        <b-badge v-if="data.item.running && data.value !== 'RUNNING'" variant="info" class="ms-1">running</b-badge>
      </template>
      <template #cell(actions)="data">
        <b-button v-if="data.item.state === 'NORMAL'" size="sm" variant="outline-secondary" class="me-1"
                  @click="act('/quartz/trigger/pause', data.item, 'Paused')">Pause</b-button>
        <b-button v-if="data.item.state === 'PAUSED'" size="sm" variant="outline-success" class="me-1"
                  @click="act('/quartz/trigger/resume', data.item, 'Resumed')">Resume</b-button>
        <b-button v-if="data.item.state === 'ERROR'" size="sm" variant="outline-warning" class="me-1"
                  @click="reset(data.item)">Reset</b-button>
        <b-button v-if="data.item.canInterrupt" size="sm" variant="outline-warning" class="me-1"
                  @click="interrupt(data.item)">Interrupt</b-button>
        <b-button v-if="data.item.canDelete" size="sm" variant="outline-danger" @click="remove(data.item)">Delete</b-button>
      </template>
      <template #row-expansion="data">
        <dl class="row mb-0 small">
          <dt class="col-sm-2">Description</dt><dd class="col-sm-10">{{ data.item.description || '—' }}</dd>
          <dt class="col-sm-2">Job data</dt>
          <dd class="col-sm-10 monospace">{{ JSON.stringify(data.item.jobDataMap || {}) }}</dd>
          <dt class="col-sm-2">Start / end</dt>
          <dd class="col-sm-10">{{ formatLocal(data.item.startTime) }} – {{ formatLocal(data.item.endTime) || '—' }}</dd>
          <dt class="col-sm-2">Previous fire</dt>
          <dd class="col-sm-10">{{ formatLocal(data.item.previousFireTime) || '—' }}</dd>
          <dt class="col-sm-2">Misfire</dt><dd class="col-sm-10">{{ data.item.misfireInstruction }}</dd>
        </dl>
      </template>
    </b-table>

    <quartz-trigger-form ref="form" :jobs="jobs" :triggers="triggers"
                         v-on:created="refresh()" v-on:showResult="r => $emit('showResult', r)"/>
    <quartz-history ref="history" v-on:showResult="r => $emit('showResult', r)"/>
  </div>
</template>

<script>
  import {post, errorMessage} from './scheduling/api.js';
  import {describeSchedule, formatLocal, triggerRows} from './scheduling/schedule.js';
  import {followSchedulerEvents} from './scheduling/events.js';
  import {useConfirm} from './confirm.js';
  import QuartzTriggerForm from './QuartzTriggerForm.vue';
  import QuartzHistory from './QuartzHistory.vue';

  export default {
    name: 'quartz-triggers',
    compatConfig: {MODE: 2}, // Vue 2 behaviour for our own code; the dashboard defaults to Vue 3 (#290)
    components: {QuartzTriggerForm, QuartzHistory},
    setup() {
      // replaces this.$bvModal.msgBoxConfirm (#290)
      return {confirm: useConfirm()};
    },
    data() {
      return {
        triggers: [],
        expanded: [], // ids of the triggers whose details are open
        jobs: [],
        loading: false,
        stopEvents: null,
        fields: [
          {key: 'trigger'},
          {key: 'job'},
          {key: 'schedule'},
          {key: 'nextFireTime', label: 'Next fire (local)', sortable: true},
          {key: 'state'},
          {key: 'actions', label: ''},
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
      describeSchedule,
      formatLocal,
      keyText(key) {
        return key ? `${key.group}.${key.name}` : '';
      },
      stateVariant(state) {
        return {NORMAL: 'success', PAUSED: 'secondary', ERROR: 'danger', BLOCKED: 'warning', RUNNING: 'info'}[state]
          || 'light';
      },
      showResult(success, message) {
        this.$emit('showResult', {success, message});
      },
      /** quiet: a background refresh, which neither shows the busy state nor reports errors. */
      refresh({quiet = false} = {}) {
        this.loading = !quiet;
        return Promise.all([post(this.$store, '/quartz/triggers'), post(this.$store, '/quartz/jobs'),
          post(this.$store, '/quartz/current')])
          .then(([triggerData, jobData, current]) => {
            const rows = triggerRows(triggerData.triggers || [], current.jobs, jobData.jobs)
              .map(t => ({...t, id: this.keyText(t.key)}))
              .sort((a, b) => (a.nextFireTime || Infinity) - (b.nextFireTime || Infinity));
            this.triggers = rows; // expanded rows are kept by id in `expanded`
            this.jobs = (jobData.jobs || []).sort((a, b) => this.keyText(a.key).localeCompare(this.keyText(b.key)));
          })
          .catch(error => {
            if (!quiet) {
              this.showResult(false, errorMessage(error));
            }
          })
          .finally(() => {
            this.loading = false;
            if (this.$refs.history) {
              this.$refs.history.refresh({quiet});
            }
          });
      },
      /** Opens the new-trigger form; prefill may give {job: {name, group}, data: [{key, value}]}. */
      openForm(prefill) {
        this.$refs.form.open(prefill);
      },
      act(path, trigger, verb) {
        return post(this.$store, path, {triggerKeys: [trigger.key]})
          .then(result => this.showResult(result === 'OK',
            `${verb} ${trigger.key.name}` + (result === 'OK' ? '' : `: ${result} (it may no longer exist)`)))
          .catch(error => this.showResult(false, errorMessage(error)))
          .finally(() => this.refresh());
      },
      interrupt(trigger) {
        return post(this.$store, '/quartz/job/interrupt', {jobKey: trigger.job})
          .then(result => this.showResult(result === 'OK', result === 'OK'
            ? `Interrupted ${trigger.job.name}` : `${trigger.job.name} is no longer running`))
          .catch(error => this.showResult(false, errorMessage(error)))
          .finally(() => this.refresh());
      },
      reset(trigger) {
        return post(this.$store, '/quartz/trigger/reset', {triggerKey: trigger.key})
          .then(() => this.showResult(true, `Reset ${trigger.key.name}`))
          .catch(error => this.showResult(false, errorMessage(error)))
          .finally(() => this.refresh());
      },
      remove(trigger) {
        this.confirm(`Delete trigger ${trigger.key.name}?`, {okVariant: 'danger', okTitle: 'Delete'})
          .then(confirmed => confirmed && this.act('/quartz/trigger/delete', trigger, 'Deleted'));
      },
    },
  };
</script>
