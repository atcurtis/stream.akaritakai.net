<template>
  <div class="text-start">
    <div class="d-flex mb-2">
      <b-form-input v-model="filter" placeholder="Filter by name" class="me-2" style="max-width: 20rem"/>
      <b-button variant="outline-secondary" class="me-2" @click="refresh">Refresh</b-button>
      <b-button variant="primary" @click="openAdd">Add</b-button>
    </div>
    <b-table small striped hover head-variant="light" primary-key="name"
             :fields="fields" :items="variables" :filter="filter" :filterable="['name']"
             :busy="loading" show-empty empty-text="No variables">
      <template #cell(value)="data">
        <span class="monospace variable-value">{{ data.value }}</span>
        <b-badge v-if="!data.item.editable" variant="secondary" class="ms-1">read-only</b-badge>
      </template>
      <template #cell(actions)="data">
        <b-button v-if="data.item.editable" size="sm" variant="outline-primary" class="me-1"
                  @click="openEdit(data.item)">Edit</b-button>
        <b-button size="sm" variant="outline-danger" @click="remove(data.item)">Delete</b-button>
      </template>
    </b-table>

    <b-modal ref="editor" :title="editing ? 'Edit variable' : 'Add variable'" ok-title="Save"
             @ok="save">
      <b-form-group label="Name" label-for="variable-name">
        <b-form-input id="variable-name" v-model="form.name" :disabled="editing" required/>
      </b-form-group>
      <b-form-group label="Type" label-for="variable-type">
        <b-form-select id="variable-type" v-model="form.type" :options="types"/>
      </b-form-group>
      <b-form-group label="Value" label-for="variable-value" :state="validation.ok ? null : false"
                    :invalid-feedback="validation.message">
        <b-form-textarea v-if="form.type === 'json'" id="variable-value" v-model="form.value" rows="6"
                         class="monospace"/>
        <b-form-select v-else-if="form.type === 'boolean'" id="variable-value" v-model="form.value"
                       :options="['true', 'false']"/>
        <b-form-input v-else id="variable-value" v-model="form.value"/>
      </b-form-group>
    </b-modal>
  </div>
</template>

<script>
  import {post, errorMessage} from './scheduling/api.js';
  import {validateVariable, VARIABLE_TYPES} from './scheduling/variables.js';
  import {useConfirm} from './confirm.js';

  export default {
    name: 'quartz-variables',
    compatConfig: {MODE: 2}, // Vue 2 behaviour for our own code; the dashboard defaults to Vue 3 (#290)
    setup() {
      // replaces this.$bvModal.msgBoxConfirm (#290)
      return {confirm: useConfirm()};
    },
    data() {
      return {
        variables: [],
        loading: false,
        filter: '',
        editing: false,
        form: {name: '', type: 'string', value: ''},
        types: VARIABLE_TYPES,
        fields: [
          {key: 'name', sortable: true},
          {key: 'type', sortable: true},
          {key: 'value'},
          {key: 'actions', label: ''},
        ],
      };
    },
    computed: {
      validation() {
        return validateVariable(this.form.type, this.form.value);
      },
    },
    mounted() {
      this.refresh();
    },
    methods: {
      showResult(success, message) {
        this.$emit('showResult', {success, message});
      },
      refresh() {
        this.loading = true;
        return post(this.$store, '/state/list')
          .then(data => { this.variables = data.variables || []; })
          .catch(error => this.showResult(false, errorMessage(error)))
          .finally(() => { this.loading = false; });
      },
      openAdd() {
        this.editing = false;
        this.form = {name: '', type: 'string', value: ''};
        this.$refs.editor.show();
      },
      openEdit(item) {
        this.editing = true;
        this.form = {name: item.name, type: item.type, value: item.value};
        this.$refs.editor.show();
      },
      save(event) {
        if (!this.form.name.trim()) {
          event.preventDefault();
          this.showResult(false, 'Enter a variable name');
          return;
        }
        if (!this.validation.ok) {
          event.preventDefault();
          return;
        }
        post(this.$store, '/state/set', {name: this.form.name.trim(), type: this.form.type, value: this.form.value})
          .then(() => this.showResult(true, `Saved ${this.form.name}`))
          .catch(error => this.showResult(false, errorMessage(error)))
          .finally(() => this.refresh());
      },
      remove(item) {
        this.confirm(`Delete variable ${item.name}?`, {okVariant: 'danger', okTitle: 'Delete'})
          .then(confirmed => {
            if (!confirmed) {
              return;
            }
            return post(this.$store, '/state/delete', {name: item.name})
              .then(() => this.showResult(true, `Deleted ${item.name}`))
              .catch(error => this.showResult(false, errorMessage(error)))
              .finally(() => this.refresh());
          });
      },
    },
  };
</script>

<style scoped>
  .variable-value {
    white-space: pre-wrap;
    word-break: break-all;
  }
</style>
