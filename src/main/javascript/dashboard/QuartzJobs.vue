<template>
  <div class="text-left">
    <div class="d-flex mb-2">
      <b-button variant="outline-secondary" class="mr-2" @click="refresh()">Refresh</b-button>
      <b-button variant="primary" class="mr-2" @click="openScriptJob">New script job</b-button>
      <b-button variant="outline-primary" @click="openAdvanced">New job (advanced)</b-button>
    </div>
    <b-table small striped hover head-variant="light" :fields="fields" :items="jobs" :busy="loading"
             show-empty empty-text="No jobs" primary-key="id">
      <template #cell(job)="data">
        <b-link @click="data.toggleDetails">{{ data.item.id }}</b-link>
      </template>
      <template #cell(clazz)="data">
        <b-badge v-if="data.item.error" variant="danger" :title="data.item.error">unavailable</b-badge>
        <template v-else>{{ shortClass(data.value) }}</template>
      </template>
      <template #cell(running)="data">
        <b-badge v-if="data.item.running" variant="info">running</b-badge>
      </template>
      <template #cell(actions)="data">
        <template v-if="!data.item.error">
          <b-button size="sm" variant="outline-primary" class="mr-1" @click="openRun(data.item)">Run</b-button>
          <b-button size="sm" variant="outline-secondary" class="mr-1"
                    @click="act('/quartz/job/pause', data.item, 'Paused')">Pause</b-button>
          <b-button size="sm" variant="outline-success" class="mr-1"
                    @click="act('/quartz/job/resume', data.item, 'Resumed')">Resume</b-button>
          <b-button v-if="data.item.interruptible" size="sm" variant="outline-warning" class="mr-1"
                    @click="interrupt(data.item)">Interrupt</b-button>
          <b-button size="sm" variant="outline-primary" class="mr-1" @click="openEdit(data.item)">Edit</b-button>
        </template>
        <b-button size="sm" variant="outline-danger" @click="remove(data.item)">Delete</b-button>
      </template>
      <template #row-details="data">
        <p v-if="data.item.error" class="mb-0 small">
          {{ data.item.error }}, so the job can't run. Upgrade the server, or delete the job and its triggers.
        </p>
        <dl v-else class="row mb-0 small">
          <dt class="col-sm-2">Description</dt><dd class="col-sm-10 keep-lines">{{ data.item.description || '—' }}</dd>
          <dt class="col-sm-2">Job data</dt>
          <dd class="col-sm-10 monospace">{{ JSON.stringify(data.item.jobDataMap || {}) }}</dd>
          <dt class="col-sm-2">Options</dt><dd class="col-sm-10">{{ jobOptions(data.item) }}</dd>
        </dl>
      </template>
    </b-table>

    <b-modal ref="run" :title="`Run ${runJob ? runJob.id : ''} now`" ok-title="Run" @ok="run">
      <p class="small text-muted keep-lines">Optional job data for this run. {{ jobDataHint }}</p>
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

    <b-modal ref="advanced" :title="editingJob ? `Edit job ${editingJob.id}` : 'New job'"
             :ok-title="editingJob ? 'Save' : 'Create'" @ok="saveAdvanced">
      <b-form-group label="Class">
        <b-form-input v-if="editingJob" :value="shortClass(advanced.jobClass)" readonly/>
        <b-form-select v-else v-model="advanced.jobClass" :options="jobClasses"/>
      </b-form-group>
      <b-form-row>
        <b-col><b-form-group label="Name"><b-form-input v-model="advanced.name" :readonly="!!editingJob"/></b-form-group></b-col>
        <b-col><b-form-group label="Group">
          <b-form-input v-model="advanced.group" :readonly="!!editingJob" placeholder="DEFAULT"/>
        </b-form-group></b-col>
      </b-form-row>
      <p v-if="editingJob" class="small text-muted">
        A job's name, group and class can't be changed: delete it and create a new one. Saving keeps its triggers.
      </p>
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
  import {jobRows, keepExpanded, toJobDataMap, toJobForm, toUpdateJobRequest} from './scheduling/schedule.js';

  const JOB_PACKAGE = 'net.akaritakai.stream.scheduling.jobs.';
  const BUILT_IN_JOBS = ['ChatEnable', 'ChatDisable', 'ChatSend', 'ChatCommand', 'StreamPlay', 'StreamStop',
    'StreamPrefetch', 'SetVariables'];
  const JOB_CLASSES = ['ChatCommandJob', 'ChatDisableJob', 'ChatEnableJob', 'ChatSendJob', 'DoesNothing',
    'ProcessJob', 'ScriptJob', 'SetVariablesJob', 'StreamPlayJob', 'StreamPrefetchJob', 'StreamStopJob'];

  function keyText(key) {
    return key ? `${key.group || 'DEFAULT'}.${key.name}` : '';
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
        /** The job the advanced form is editing, or null for a new one. */
        editingJob: null,
        jobClasses: JOB_CLASSES.map(c => ({value: JOB_PACKAGE + c, text: c})),
        fields: [
          {key: 'job'},
          {key: 'clazz', label: 'Class'},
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
      /** The job's flags, for its details. */
      jobOptions(job) {
        return [job.durable ? 'durable' : 'not durable', job.concurrent ? 'may run concurrently' : 'one run at a time',
          job.persist ? 'keeps job data changes' : null, job.recoverable ? 'recovers after a crash' : null,
          job.interruptible ? 'interruptible' : null].filter(Boolean).join(', ');
      },
      showResult(success, message) {
        this.$emit('showResult', {success, message});
      },
      /** quiet: a background refresh, which neither shows the busy state nor reports errors. */
      refresh({quiet = false} = {}) {
        this.loading = !quiet;
        return Promise.all([post(this.$store, '/quartz/jobs'), post(this.$store, '/quartz/current')])
          .then(([jobData, current]) => {
            this.jobs = keepExpanded(this.jobs, jobRows(jobData.jobs, current.jobs));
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
        return post(this.$store, '/quartz/job/trigger', {jobKey: job.key, jobDataMap: toJobDataMap(this.runData)})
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
        this.editingJob = null;
        this.advanced = {jobClass: JOB_PACKAGE + 'ScriptJob', name: '', group: '', description: '', durable: true, data: []};
        this.$refs.advanced.show();
      },
      openEdit(job) {
        this.editingJob = job;
        this.advanced = toJobForm(job);
        this.$refs.advanced.show();
      },
      saveAdvanced(event) {
        if (this.editingJob) {
          const request = toUpdateJobRequest(this.editingJob, this.advanced);
          return post(this.$store, '/quartz/job/create', request)
            .then(() => this.showResult(true, `Saved job ${keyText(request.jobKey)}`))
            .catch(error => this.showResult(false, errorMessage(error)))
            .finally(() => this.refresh());
        }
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
          jobDataMap: toJobDataMap(this.advanced.data),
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
