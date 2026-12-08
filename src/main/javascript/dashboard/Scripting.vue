<template>
  <b-form v-if="!needApiKey" @submit.stop.prevent="alwaysTrue"><div class="form-group">
    <div class="d-flex mb-2 align-items-center">
      <b-form-input v-model="group" placeholder="Group (DEFAULT)" class="mr-1" style="max-width: 12rem"/>
      <b-form-input v-model="name" placeholder="Script name" class="mr-2" style="max-width: 16rem"/>
      <b-button variant="primary" class="mr-1" @click="doSave">Save</b-button>
      <b-form-select v-model="loadChoice" :options="scriptOptions" class="mr-1" style="max-width: 20rem"
                     @change="doLoad"/>
      <b-button variant="outline-secondary" class="mr-1" @click="refreshScripts">↻</b-button>
      <b-button variant="outline-danger" class="mr-1" @click="doDelete" :disabled="!name">Delete</b-button>
      <b-button variant="outline-secondary" @click="doNew">New</b-button>
    </div>
    <VueCodeEditor
        v-model="content"
        @init="editorInit"
        lang="javascript"
        theme="monokai"
        width="100%"
        height="200px"
        :options="{
            //enableBasicAutocompletion: true,
            //enableLiveAutocompletion: false,
            fontSize: 14,
            highlightActiveLine: true,
            //enableSnippets: false,
            showLineNumbers: true,
            tabSize: 2,
            showPrintMargin: false,
            showGutter: true,
        }"
        :commands="editorCommands"
    />
    <button type="submit" class="btn btn-primary" @click="doClearScript">Clear Script</button>
    <button type="submit" class="btn btn-primary" @click="doClearOutput">Clear Output</button>
    <button type="submit" class="btn btn-primary" @click="doExecute" v-if="!inProgress">Execute Script</button>
    <button type="submit" class="btn btn-primary" v-if="inProgress" disabled>
      <b-spinner small/> Stopping...
    </button>
    <output-viewer v-if="!needApiKey" :log="output"/>
  </div></b-form>
</template>

<script>
  import {mapState} from 'vuex';
  import axios from 'axios';
  import {post, errorMessage} from './scheduling/api.js';
  import {overwritesOtherScript} from './scheduling/scripts.js';
  import VueCodeEditor from 'vue2-code-editor';
  import LogViewer from '@femessage/log-viewer'

  export default {
    name: 'scripting',
    components: {
      VueCodeEditor,
      'output-viewer': LogViewer,
    },
    data () {
      return {
        inProgress: false,
        content: '',
        output: 'Empty',
        count: 0,
        group: 'DEFAULT',
        name: '',
        scripts: [],
        loadChoice: null,
        loadedKey: null,
        savedContent: '',
        editorCommands: [
          {
            name: 'save',
            bindKey: {win: 'Ctrl-s', mac: 'Command-s'},
            exec: () => this.doSave(),
            readOnly: true,
          },
        ],
      };
    },
    computed: {
      ...mapState('apiKey', ['apiKey']),
      needApiKey() {
        return this.apiKey == null || this.apiKey.length === 0;
      },
      scriptOptions() {
        return [{value: null, text: 'Load a saved script…', disabled: true}]
          .concat(this.scripts.map(s => ({value: s, text: `${s.group}.${s.name}`})));
      },
    },
    mounted() {
      if (!this.needApiKey) {
        this.refreshScripts();
      }
    },
    methods: {
      alwaysTrue() {
        return true;
      },
      doExecute() {
        console.log("doExecute")
        this.inProgress = true;
        this.output += "\nexecute...";
        axios.post('/quartz/execute', {
          key: this.apiKey,
          task: {
            name: this.name.trim() || "no-name-" + ++this.count,
            group: this.name.trim() ? (this.group.trim() || 'DEFAULT') : undefined,
            code: this.content,
          }
        }).then(response => {
          this.inProgress = false;
          if (response.data.result) {
            //console.log("response = " + JSON.stringify(response.data));
            this.output += "\nsuccess: " + response.data.result.success + "\n";
            if (response.data.result.success) {
              this.output += response.data.result.output;
            } else {
              this.output = JSON.stringify(response.data.result, null, 2);
            }
          } else {
            this.output += "unparsable: " + JSON.stringify(response.data, null, 2)
          }
          this.output += "\n";
        }).catch(error => {
          if (error.response) {
            this.output += "error: " + error.response.data + "\n";
            this.showResult(false, error.response.data);
          } else {
            this.output += "error: " + error.message + "\n";
            this.showResult(false, error.message);
          }
          this.inProgress = false;
        })

      },
      showResult(successValue, messageValue) {
        this.$emit("showResult", {
          message: messageValue,
          success: successValue
        });
      },
      scriptKey() {
        return {group: this.group.trim() || 'DEFAULT', name: this.name.trim()};
      },
      refreshScripts() {
        return post(this.$store, '/script/list')
          .then(data => { this.scripts = data.scripts || []; })
          .catch(error => this.showResult(false, errorMessage(error)));
      },
      /** Resolves true when there are no unsaved edits or the user agrees to discard them. */
      confirmDiscard() {
        if (this.content === this.savedContent) {
          return Promise.resolve(true);
        }
        return this.$bvModal.msgBoxConfirm('Discard unsaved changes to the script in the editor?',
          {okVariant: 'danger', okTitle: 'Discard'});
      },
      doSave() {
        const key = this.scriptKey();
        if (!key.name) {
          this.showResult(false, 'Enter a script name before saving');
          return;
        }
        const confirm = overwritesOtherScript(key, this.loadedKey, this.scripts)
          ? this.$bvModal.msgBoxConfirm(`Replace the saved script ${key.group}.${key.name}?`,
            {okVariant: 'danger', okTitle: 'Replace'})
          : Promise.resolve(true);
        return confirm.then(confirmed => {
          if (!confirmed) {
            return;
          }
          const code = this.content;
          return post(this.$store, '/script/save', {...key, code})
            .then(() => {
              this.loadedKey = key;
              this.savedContent = code;
              this.showResult(true, `Saved script ${key.group}.${key.name}`);
            })
            .catch(error => this.showResult(false, errorMessage(error)))
            .finally(() => this.refreshScripts());
        });
      },
      doLoad(choice) {
        if (!choice) {
          return;
        }
        return this.confirmDiscard()
          .then(confirmed => {
            if (!confirmed) {
              return;
            }
            return post(this.$store, '/script/load', {group: choice.group, name: choice.name})
              .then(task => {
                this.group = task.group || 'DEFAULT';
                this.name = task.name;
                this.content = task.code || '';
                this.savedContent = this.content;
                this.loadedKey = {group: this.group, name: this.name};
              });
          })
          .catch(error => this.showResult(false, errorMessage(error)))
          .finally(() => { this.loadChoice = null; });
      },
      doDelete() {
        const key = this.scriptKey();
        this.$bvModal.msgBoxConfirm(`Delete saved script ${key.group}.${key.name}?`,
          {okVariant: 'danger', okTitle: 'Delete'})
          .then(confirmed => {
            if (!confirmed) {
              return;
            }
            return post(this.$store, '/script/delete', key)
              .then(() => {
                this.showResult(true, `Deleted script ${key.group}.${key.name}`);
                this.clearEditor();
              })
              .catch(error => this.showResult(false, errorMessage(error)))
              .finally(() => this.refreshScripts());
          });
      },
      doNew() {
        return this.confirmDiscard().then(confirmed => confirmed && this.clearEditor());
      },
      clearEditor() {
        this.name = '';
        this.group = 'DEFAULT';
        this.content = '';
        this.savedContent = '';
        this.loadedKey = null;
      },
      doClearScript() {
        this.content = '';
      },
      doClearOutput() {
        this.output = '';
      },
      dataSubmit() {
      },
      editorInit: function () {
            require('brace/ext/language_tools') //language extension prerequsite...
            //require('brace/mode/html') //language
            require('brace/mode/javascript')
            //require('brace/mode/less')
            require('brace/theme/monokai')
            require('brace/snippets/javascript') //snippet
      },
    }
  }
</script>
