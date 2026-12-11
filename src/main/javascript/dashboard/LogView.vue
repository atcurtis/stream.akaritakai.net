<template>
  <div ref="scroller" class="log-view" @scroll="onScroll">
    <div v-for="(line, index) in lines" :key="index" class="log-view-line">
      <span class="log-view-number">{{ index + 1 }}</span>
      <span class="log-view-text">{{ line }}</span>
    </div>
  </div>
</template>

<script>
  // Stand-in for @femessage/log-viewer, which cannot run on Vue 3 (#239 spike).
  // Same look: dark panel, numbered lines, keeps the newest line in view unless the
  // reader has scrolled up. It renders every line; a long log would need virtual
  // scrolling (for example vue-virtual-scroller) before this replaces the old viewer.
  export default {
    name: 'log-view',
    compatConfig: {MODE: 2}, // Vue 2 behaviour for our own code; the dashboard defaults to Vue 3 (#290)
    props: {
      log: { type: String, default: '' }
    },
    data () {
      return { followTail: true };
    },
    computed: {
      lines () {
        const text = this.log || '';
        const lines = text.split('\n');
        if (lines.length > 1 && lines[lines.length - 1] === '') {
          lines.pop();
        }
        return lines;
      }
    },
    watch: {
      log () {
        if (this.followTail) {
          this.$nextTick(() => {
            const el = this.$refs.scroller;
            if (el) {
              el.scrollTop = el.scrollHeight;
            }
          });
        }
      }
    },
    methods: {
      onScroll () {
        const el = this.$refs.scroller;
        this.followTail = el.scrollTop + el.clientHeight >= el.scrollHeight - 20;
      }
    }
  }
</script>

<style scoped>
  .log-view {
    height: 600px;
    overflow: auto;
    padding: 4px 0;
    background-color: #222;
    color: #f1f1f1;
    font-family: monospace;
    font-size: 12px;
    text-align: left;
  }
  .log-view-line {
    display: flex;
    line-height: 20px;
    white-space: pre-wrap;
  }
  .log-view-number {
    flex: 0 0 auto;
    min-width: 40px;
    padding: 0 8px;
    color: #666;
    text-align: right;
    user-select: none;
  }
  .log-view-text {
    flex: 1 1 auto;
    word-break: break-all;
  }
</style>
