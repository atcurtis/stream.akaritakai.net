<template>
  <div class="text-left">
    <div class="d-flex mb-2">
      <b-button variant="outline-secondary" class="mr-2" @click="refresh()">Refresh</b-button>
      <b-button variant="primary" class="mr-2" @click="openScriptJob">New script job</b-button>
      <b-button variant="outline-primary" @click="openAdvanced">New job (advanced)</b-button>
    </div>
    <b-table small striped hover head-variant="light" :fields="fields" :items="jobs" :busy="loading"
             show-empty empty-text="No jobs" primary-key="id">
      <template #cell(job)="data">{{ data.item.id }}</template>
      <template #cell(clazz)="data">{{ shortClass(data.value) }}</template>
      <template #cell(jobDataMap)="data">
        <span class="monospace small">{{ dataText(data.value) }}</span>
      </template>
      <template #cell(running)="data">
        <b-badge v-if="data.item.running" variant="info">running</b-badge>
      </template>
      <template #cell(actions)="data">
        <b-button size="sm" variant="outline-primary" class="mr-1" @click="openRun(data.item)">Run</b-button>
        <b-button size="sm" variant="outline-secondary" class="mr-1"
                  @click="act('/quartz/job/pause', data.item, 'Paused')">Pause</b-button>
        <b-button size="sm" variant="outline-success" class="mr-1"
                  @click="act('/quartz/job/resume', data.item, 'Resumed')">Resume</b-button>
        <b-button v-if="data.item.interruptible" size="sm" variant="outline-warning" class="mr-1"
                  @click="interrupt(data.item)">Interrupt</b-button>
        <b-button size="sm" variant="outline-danger" @click="remove(data.item)">Delete</b-button>
      </template>
    </b-table>

    <b-modal ref="run" :title="`Run ${runJob ? runJob.id : ''} now`" ok-title="Run" @ok="run">
      <p class="small text-muted">Optional job data for this run. {{ jobDataHint }}</p>
      <div v-for="(row, index) in runData" :key="index" class="d-flex mb-1">
        <b-form-input v-model="row.key" placeholder="key" class="mr-1"/>
        <textarea v-model="row.value" placeholder="value" :rows="valueRows(row.value)" v-fit-content class="form-control mr-1"></textarea>
        <b-button variant="outline-danger" @click="runData.splice(index, 1)">✕</b-button>
      </div>
      <b-button size="sm" variant="outline-secondary" @click="runData.push({key: '', value: ''})">Add</b-button>
    </b-modal>

    <b-modal ref="scriptJob" title="New script job" ok-title="Create" @ok="createScriptJob">
      <p class="small text-muted">Runs a saved script. The job takes the script's group and name.</p>
      <b-form-select v-model="scriptChoice" :options="scriptOptions"/>
      <b-form-group label="Description" class="mt-2">
        <b-form-input v-model="scriptDescription"/>
      </b-form-group>
    </b-modal>

    <b-modal ref="advanced" title="New job" ok-title="Create" @ok="createAdvanced">
      <b-form-group label="Class">
        <b-form-select v-model="advanced.jobClass" :options="jobClasses"/>
      </b-form-group>
      <b-form-row>
        <b-col><b-form-group label="Name"><b-form-input v-model="advanced.name"/></b-form-group></b-col>
        <b-col><b-form-group label="Group"><b-form-input v-model="advanced.group" placeholder="DEFAULT"/></b-form-group></b-col>
      </b-form-row>
      <b-form-group label="Description"><b-form-input v-model="advanced.description"/></b-form-group>
      <b-form-checkbox v-model="advanced.durable" class="mb-2">Durable (keep the job when it has no triggers)</b-form-checkbox>
      <b-form-group label="Job data" :description="jobDataHint">
        <div v-for="(row, index) in advanced.data" :key="index" class="d-flex mb-1">
          <b-form-input v-model="row.key" placeholder="key" class="mr-1"/>
          <textarea v-model="row.value" placeholder="value" :rows="valueRows(row.value)" v-fit-content class="form-control mr-1"></textarea>
          <b-button variant="outline-danger" @click="advanced.data.splice(index, 1)">✕</b-button>
        </div>
        <b-button size="sm" variant="outline-secondary" @click="advanced.data.push({key: '', value: ''})">Add</b-button>
      </b-form-group>
    </b-modal>
  </div>
</template>

<script>
  import {post, errorMessage} from './scheduling/api.js';
  import {JOB_DATA_HINT, valueRows, fitContent} from './jobDataHint.js';
  import {followSchedulerEvents} from './scheduling/events.js';

  const JOB_PACKAGE = 'net.akaritakai.stream.scheduling.jobs.';
  const BUILT_IN_JOBS = ['ChatEnable', 'ChatDisable', 'ChatSend', 'StreamPlay', 'StreamStop', 'StreamPrefetch',
    'SetVariables'];
  const JOB_CLASSES = ['ChatDisableJob', 'ChatEnableJob', 'ChatSendJob', 'DoesNothing', 'ProcessJob', 'ScriptJob',
    'SetVariablesJob', 'StreamPlayJob', 'StreamPrefetchJob', 'StreamStopJob'];

  function keyText(key) {
    return key ? `${key.group || 'DEFAULT'}.${key.name}` : '';
  }

  function dataMap(rows) {
    const map = {};
    for (const {key, value} of rows) {
      if ((key || '').trim()) {
        map[key.trim()] = value == null ? '' : String(value);
      }
    }
    return map;
  }

  export default {
    name: 'quartz-jobs',
    directives: {fitContent},
    data() {
      return {
        jobs: [],
        jobDataHint: JOB_DATA_HINT,
        loading: false,
        stopEvents: null,
        runJob: null,
        runData: [],
        scripts: [],
        scriptChoice: null,
        scriptDescription: '',
        advanced: {jobClass: JOB_PACKAGE + 'ScriptJob', name: '', group: '', description: '', durable: true, data: []},
        jobClasses: JOB_CLASSES.map(c => ({value: JOB_PACKAGE + c, text: c})),
        fields: [
          {key: 'job'},
          {key: 'clazz', label: 'Class'},
          {key: 'description'},
          {key: 'jobDataMap', label: 'Job data'},
          {key: 'running'},
          {key: 'actions', label: ''},
        ],
      };
    },
    computed: {
      scriptOptions() {
        return [{value: null, text: 'Pick a saved script', disabled: true}]
          .concat(this.scripts.map(s => ({value: s, text: keyText(s)})));
      },
    },
    mounted() {
      this.refresh();
      // Refresh whenever the scheduler reports a change, such as a job starting or finishing.
      this.stopEvents = followSchedulerEvents(this.$store, () => this.refresh({quiet: true}));
    },
    beforeDestroy() {
      if (this.stopEvents) {
        this.stopEvents();
      }
    },
    methods: {
      valueRows,
      shortClass(name) {
        return (name || '').replace(JOB_PACKAGE, '');
      },
      dataText(map) {
        return map && Object.keys(map).length ? JSON.stringify(map) : '';
      },
      showResult(success, message) {
        this.$emit('showResult', {success, message});
      },
      /** quiet: a background refresh, which neither shows the busy state nor reports errors. */
      refresh({quiet = false} = {}) {
        this.loading = !quiet;
        return Promise.all([post(this.$store, '/quartz/jobs'), post(this.$store, '/quartz/current')])
          .then(([jobData, current]) => {
            const running = new Set((current.jobs || []).map(j => keyText(j.jobDetail && j.jobDetail.key)));
            this.jobs = (jobData.jobs || [])
              .map(job => ({...job, id: keyText(job.key), running: running.has(keyText(job.key))}))
              .sort((a, b) => a.id.localeCompare(b.id));
          })
          .catch(error => {
            if (!quiet) {
              this.showResult(false, errorMessage(error));
            }
          })
          .finally(() => { this.loading = false; });
      },
      act(path, job, verb) {
        return post(this.$store, path, {jobKeys: [job.key]})
          .then(result => this.showResult(result === 'OK', `${verb} ${job.id}` + (result === 'OK' ? '' : `: ${result}`)))
          .catch(error => this.showResult(false, errorMessage(error)))
          .finally(() => this.refresh());
      },
      interrupt(job) {
        return post(this.$store, '/quartz/job/interrupt', {jobKey: job.key})
          .then(result => this.showResult(result === 'OK', `Interrupt ${job.id}: ${result}`))
          .catch(error => this.showResult(false, errorMessage(error)))
          .finally(() => this.refresh());
      },
      remove(job) {
        const builtIn = (job.key.group || 'DEFAULT') === 'DEFAULT' && BUILT_IN_JOBS.includes(job.key.name);
        const message = `Delete job ${job.id} and all its triggers?`
          + (builtIn ? ' It is a built-in job and will be re-created when the server restarts.' : '');
        this.$bvModal.msgBoxConfirm(message, {okVariant: 'danger', okTitle: 'Delete'})
          .then(confirmed => confirmed && this.act('/quartz/job/delete', job, 'Deleted'));
      },
      openRun(job) {
        this.runJob = job;
        this.runData = [{key: '', value: ''}];
        this.$refs.run.show();
      },
      run() {
        const job = this.runJob;
        return post(this.$store, '/quartz/job/trigger', {jobKey: job.key, jobDataMap: dataMap(this.runData)})
          .then(() => this.showResult(true, `Started ${job.id}`))
          .catch(error => this.showResult(false, errorMessage(error)))
          .finally(() => this.refresh());
      },
      openScriptJob() {
        this.scriptChoice = null;
        this.scriptDescription = '';
        post(this.$store, '/script/list')
          .then(data => {
            this.scripts = data.scripts || [];
            this.$refs.scriptJob.show();
          })
          .catch(error => this.showResult(false, errorMessage(error)));
      },
      createScriptJob(event) {
        if (!this.scriptChoice) {
          event.preventDefault();
          return;
        }
        this.createJob({
          jobKey: {name: this.scriptChoice.name, group: this.scriptChoice.group || 'DEFAULT'},
          jobClass: JOB_PACKAGE + 'ScriptJob',
          description: this.scriptDescription || undefined,
          durability: true,
        });
      },
      openAdvanced() {
        this.advanced = {jobClass: JOB_PACKAGE + 'ScriptJob', name: '', group: '', description: '', durable: true, data: []};
        this.$refs.advanced.show();
      },
      createAdvanced(event) {
        if (!this.advanced.name.trim()) {
          event.preventDefault();
          this.showResult(false, 'Enter a job name');
          return;
        }
        this.createJob({
          jobKey: {name: this.advanced.name.trim(), group: this.advanced.group.trim() || 'DEFAULT'},
          jobClass: this.advanced.jobClass,
          description: this.advanced.description || undefined,
          durability: this.advanced.durable,
          jobDataMap: dataMap(this.advanced.data),
        });
      },
      createJob(request) {
        return post(this.$store, '/quartz/job/create', request)
          .then(() => this.showResult(true, `Created job ${keyText(request.jobKey)}`))
          .catch(error => this.showResult(false, errorMessage(error)))
          .finally(() => this.refresh());
      },
    },
  };
</script>
