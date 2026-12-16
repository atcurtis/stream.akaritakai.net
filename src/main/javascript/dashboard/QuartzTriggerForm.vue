<template>
  <b-modal ref="modal" :title="editing ? 'Edit trigger' : 'New trigger'" :ok-title="editing ? 'Save' : 'Create'"
           size="lg" @ok="save">
    <b-form-row>
      <b-col>
        <b-form-group label="Trigger name" label-for="trigger-name">
          <b-form-input v-if="form.when === 'event'" id="trigger-name" :value="form.event" readonly/>
          <b-form-input v-else id="trigger-name" v-model="form.name" :readonly="editing" required/>
        </b-form-group>
      </b-col>
      <b-col>
        <b-form-group label="Group" label-for="trigger-group">
          <b-form-input v-if="form.when === 'event'" id="trigger-group" :value="eventGroup" readonly/>
          <b-form-input v-else id="trigger-group" v-model="form.group" :readonly="editing" placeholder="DEFAULT"/>
        </b-form-group>
      </b-col>
    </b-form-row>

    <b-form-group label="Job" label-for="trigger-job"
                  :description="editing ? 'A trigger\'s name, group and job can\'t be changed: delete it and create a new one.' : ''">
      <b-form-select id="trigger-job" v-model="jobId" :options="jobOptions" :disabled="editing"/>
    </b-form-group>

    <b-form-group v-if="form.when === 'keep'" label="When"
                  description="The form can't change this kind of schedule, so saving keeps it.">
      <b-form-input :value="keptSchedule" readonly/>
    </b-form-group>
    <b-form-group v-else label="When">
      <b-form-radio-group v-model="form.when" :options="whenOptions"/>
    </b-form-group>

    <b-form-group v-if="form.when === 'event'" label="Event" label-for="trigger-event"
                  description="Each event can have one trigger, which takes the event's name.">
      <b-form-select id="trigger-event" v-model="form.event" :options="events"/>
    </b-form-group>

    <b-form-row v-if="form.when !== 'keep' && form.when !== 'event'">
      <b-col v-if="form.when === 'once'">
        <b-form-group label="Date" label-for="trigger-date">
          <b-form-input id="trigger-date" type="date" v-model="form.date"/>
        </b-form-group>
      </b-col>
      <b-col v-if="form.when !== 'cron'">
        <b-form-group label="Time" label-for="trigger-time">
          <b-form-input id="trigger-time" type="time" v-model="form.time"/>
        </b-form-group>
      </b-col>
      <b-col v-if="form.when === 'cron'">
        <b-form-group label="Cron expression" label-for="trigger-cron"
                      description="Quartz format: sec min hour day-of-month month day-of-week, e.g. 0 0 17 ? * THU">
          <b-form-input id="trigger-cron" v-model="form.cron" class="monospace"/>
        </b-form-group>
      </b-col>
      <b-col>
        <b-form-group label="Time zone" label-for="trigger-zone">
          <b-form-select id="trigger-zone" v-model="form.timeZone" :options="timeZones"/>
        </b-form-group>
      </b-col>
    </b-form-row>

    <b-form-group v-if="form.when === 'weekly'" label="Days">
      <b-form-checkbox-group v-model="form.days" :options="days"/>
    </b-form-group>

    <b-form-group label="Job data" :description="(isSetVariables
        ? 'Each row sets a variable when the trigger fires. Use __delete__ as the value to remove one. ' : '')
        + jobDataHint">
      <div v-for="(row, index) in form.data" :key="index" class="d-flex mb-1">
        <b-form-input v-model="row.key" placeholder="key" class="mr-1"/>
        <textarea v-model="row.value" placeholder="value" :rows="valueRows(row.value)" v-fit-content class="form-control mr-1"></textarea>
        <b-button variant="outline-danger" @click="form.data.splice(index, 1)">✕</b-button>
      </div>
      <b-button size="sm" variant="outline-secondary" @click="form.data.push({key: '', value: ''})">Add</b-button>
    </b-form-group>

    <b-form-group label="Description" label-for="trigger-description">
      <b-form-input id="trigger-description" v-model="form.description"/>
    </b-form-group>

    <b-alert :show="nearbyWarning !== ''" variant="warning">{{ nearbyWarning }}</b-alert>
    <b-alert :show="formError !== ''" variant="danger">{{ formError }}</b-alert>
  </b-modal>
</template>

<script>
  import {post, errorMessage} from './scheduling/api.js';
  import {JOB_DATA_HINT, valueRows, fitContent} from './jobDataHint.js';
  import {toCreateTriggerRequest, toTriggerForm, describeSchedule, sameMinuteWarning, todayIn, keyId, jobLabel, DAYS,
    DEFAULT_TIME_ZONE, EVENT_GROUP, EVENTS, SET_VARIABLES} from './scheduling/schedule.js';

  function emptyForm() {
    return {
      name: '', group: '', description: '', when: 'once', date: todayIn(DEFAULT_TIME_ZONE), time: '17:00', days: [], cron: '',
      timeZone: DEFAULT_TIME_ZONE, event: EVENTS[0].value, data: [{key: '', value: ''}],
    };
  }

  export default {
    name: 'quartz-trigger-form',
    props: {
      jobs: {type: Array, default: () => []},
      triggers: {type: Array, default: () => []},
    },
    directives: {fitContent},
    data() {
      return {
        form: emptyForm(),
        /** The trigger being edited, or null for a new one. */
        editing: null,
        jobDataHint: JOB_DATA_HINT,
        jobId: keyId({name: SET_VARIABLES, group: 'DEFAULT'}),
        formError: '',
        days: DAYS,
        eventGroup: EVENT_GROUP,
        events: EVENTS.map(({value, text}) => ({value, text: `${text} (${value})`})),
        whenOptions: [
          {value: 'once', text: 'Once'},
          {value: 'daily', text: 'Every day'},
          {value: 'weekly', text: 'Every week'},
          {value: 'cron', text: 'Cron'},
          {value: 'event', text: 'On an event'},
        ],
        timeZones: typeof Intl.supportedValuesOf === 'function'
          ? Intl.supportedValuesOf('timeZone') : [DEFAULT_TIME_ZONE, 'UTC'],
      };
    },
    computed: {
      jobOptions() {
        return this.jobs.map(job => ({value: keyId(job.key), text: jobLabel(job), disabled: !!job.error}));
      },
      selectedJob() {
        if (this.editing) {
          return this.editing.job;
        }
        const job = this.jobs.find(j => keyId(j.key) === this.jobId);
        return job ? job.key : {name: SET_VARIABLES, group: 'DEFAULT'};
      },
      isSetVariables() {
        return this.selectedJob.name === SET_VARIABLES;
      },
      request() {
        try {
          return toCreateTriggerRequest({...this.form, job: this.selectedJob});
        } catch {
          return null;
        }
      },
      keptSchedule() {
        return this.editing ? describeSchedule(this.editing) : '';
      },
      nearbyWarning() {
        if (!this.request || this.request.startAt == null) {
          return '';
        }
        return sameMinuteWarning(this.request.startAt, this.selectedJob.name, this.triggers, this.request.triggerKey);
      },
    },
    methods: {
      valueRows,
      /** Opens the form; prefill may give {job: {name, group}, data: [{key, value}]}. */
      open(prefill) {
        this.form = emptyForm();
        this.editing = null;
        this.formError = '';
        if (prefill && prefill.job) {
          this.jobId = keyId(prefill.job);
        }
        if (prefill && prefill.data) {
          this.form.data = prefill.data.map(row => ({...row}));
        }
        this.$refs.modal.show();
      },
      /** Opens the form on an existing trigger (as /quartz/triggers reports it), to edit it in place. */
      edit(trigger) {
        this.form = toTriggerForm(trigger).form;
        this.editing = trigger;
        this.jobId = keyId(trigger.job);
        this.formError = '';
        this.$refs.modal.show();
      },
      save(event) {
        event.preventDefault();
        let request;
        try {
          request = toCreateTriggerRequest({...this.form, job: this.selectedJob});
        } catch (e) {
          this.formError = e.message;
          return;
        }
        this.formError = '';
        const editing = !!this.editing;
        post(this.$store, editing ? '/quartz/trigger/update' : '/quartz/trigger/create', request)
          .then(response => {
            let message = `${editing ? 'Saved' : 'Created'} trigger ${request.triggerKey.name}`;
            const warning = sameMinuteWarning(response.firstFireTime, this.selectedJob.name, this.triggers,
              request.triggerKey);
            if (warning) {
              message += `. ${warning}`;
            }
            this.$emit('showResult', {success: true, message});
            this.$emit('saved');
            this.$refs.modal.hide();
          })
          .catch(error => { this.formError = errorMessage(error); });
      },
    },
  };
</script>
