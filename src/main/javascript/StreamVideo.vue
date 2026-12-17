<template>
  <div id="stream-video">
    <video ref="video" class="video-js" playsinline/>
  </div>
</template>

<script>
  import {mapGetters, mapState} from 'vuex';
  import videojs from 'video.js/core'; // we only need the core library because we are not including http-streaming
  import {ResyncCheck, expectedPosition, playbackOffset, shouldReload} from './playback.js';

  // video.js's http-streaming library is awful and broken. Fun unfixed bugs include:
  // - Being unable to play UHD content (or content with HLS segments that are too big)
  //   https://github.com/videojs/http-streaming/issues/192
  // - Hanging indefinitely on the play() API call in Chrome and reporting
  //   "NotSupportedError: MediaSource.addSourceBuffer: Can't play type"
  //   for an unknown reason (probably the first segment is too long, or has an atypical color palette)
  //
  // For these reasons and more, we use the better supported hls.js library. However, we still want video.js's skinning
  // and event listening functions. So, we make an effort to try to bind the libraries together by adding hls.js as a
  // source handler in video.js with some effort.
  import Hls from '../../../node_modules/hls.js/dist/hls.light.js'; // we don't need subs or alternate audio tracks
  function HlsJsHandler(source, tech) {
    const el = tech.el();
    let duration = null;
    const startPosition = source.startPosition ?? -1; // -1 lets hls.js choose
    const hls = this.hls = new Hls({
      debug: process.env.NODE_ENV === "development",
      enableWorker: true,
      maxBufferSize: 40*1000*1000,
      startPosition
    });

    this.dispose = () => {
      hls.destroy();
    };

    this.duration = () => duration || el.duration || 0;

    hls.on(Hls.Events.LEVEL_LOADED, (event, data) => {
      duration = data.details.live ? Infinity : data.details.totalduration;
    });

    Object.keys(Hls.Events).forEach(key => {
      const eventName = Hls.Events[key];
      hls.on(eventName, function(event, data) {
        tech.trigger(eventName, data);
      });
    });

    hls.loadSource(source.src);
    hls.attachMedia(el);
    hls.on(Hls.Events.ERROR, (event, data) => {
      if (data.details === Hls.ErrorDetails.BUFFER_FULL_ERROR) {
        hls.startLoad();
      } else {
        if (data.fatal) {
          switch (data.type) {
            case Hls.ErrorTypes.NETWORK_ERROR:
              // Nothing is at the current time yet if we were still loading the start
              hls.startLoad(el.currentTime > 0 ? -1 : startPosition);
              break;
            case Hls.ErrorTypes.MEDIA_ERROR:
              hls.recoverMediaError();
              break;
          }
        }
      }
    });
  }

  // Add the hls.js handler if the browser does not natively support HLS
  const isAppleDevice = navigator.platform && /iPad|iPhone|iPod/.test(navigator.platform);
  if (!isAppleDevice) {
    videojs.getTech('Html5').registerSourceHandler({
      canHandleSource(source) {
        if (/^application\/(x-mpegURL|vnd\.apple\.mpegURL)$/i.test(source.type)) {
          return 'probably';
        } else if (/\.m3u8/i.test(source.src)) {
          return 'maybe';
        } else {
          return '';
        }
      },
      handleSource(source, tech) {
        return new HlsJsHandler(source, tech);
      },
      canPlayType(type) {
        if (/^application\/(x-mpegURL|vnd\.apple\.mpegURL)$/i.test(type)) {
          return 'probably';
        } else {
          return '';
        }
      }
    }, 0);
  }

  const MAX_START_DRIFT_SECONDS = 0.5;
  const RESYNC_CHECK_MS = 1000;

  export default {
    name: 'stream-video',
    props: {
      // Until the stream has started, we only load it
      started: {
        type: Boolean,
        required: true
      }
    },
    computed: {
      ...mapState('stream', [
        'status',
        'playlist',
        'mediaName',
        'mediaDuration',
        'startTime',
        'endTime',
        'seekTime',
        'live'
      ]),
      ...mapState('prefs', ['volumePref', 'resyncPref']),
      ...mapGetters('time', ['now','offset'])
    },
    data() {
      return {
        player: null,
        state: 'STOPPED',
        userControllingVolume: false,
        loadFailed: false,
        loadBegan: null,
        placed: false // whether what we loaded has been put where the stream was
      }
    },
    watch: {
      // Guard against the video being paused
      now() {
        if (this.state === 'STARTED' && this.player.paused()) {
          this.playStream();
        }
      },
      started() {
        if (this.started) {
          if (shouldReload({
            buffered: this.player.bufferedEnd() > 0, // buffered() has an empty range when there is nothing
            failed: this.loadFailed,
            loadingMs: performance.now() - this.loadBegan
          })) {
            this.loadStream();
          }
          this.playStream();
        }
      },
      seekTime() {
        if (!this.started) {
          this.loadStream(); // what we have loaded is from the wrong place
        }
      }
    },
    mounted() {
      // Stream is running or about to start, and we have rendered our content

      // Create the video player
      this.player = videojs(this.$refs.video, {
        // Specifies the controls we want
        controls: true,
        bigPlayButton: false,
        preload: 'auto', // only native playback uses this: hls.js always loads
        autoplay: false, // we play the stream ourselves once it has started
        controlBar: {
          playToggle: false,
          progressControl: false,
          remainingTimeDisplay: false,
          pictureInPictureToggle: false
        }
      });
      this.player.fill(true);

      if (!this.live) {
        // Customize the control bar to our liking
        // Goal: [VOLUME -------------- DESCRIPTION DISPLAY -------------- FULLSCREEN]

        // Create a description display control
        const mediaName = this.mediaName;
        const TimeDisplay = videojs.getComponent('TimeDisplay');
        class DescriptionDisplay extends TimeDisplay {
          constructor(player, options) {
            super(player, options);
            this.on(player, 'durationchange', this.updateContent);
          }

          createEl() {
            const el = videojs.dom.createEl('div', {
              className: 'vjs-description-display'
            });
            videojs.dom.appendContent(el, mediaName);
            return el;
          }

          updateContent() {
            // Only called if the stream is pre-recorded
            const currentTime = this.player_.currentTime();
            const duration = this.player_.duration();
            const timeString = videojs.time.formatTime(currentTime, 1) + " / " + videojs.time.formatTime(duration, 1);
            videojs.dom.emptyEl(this.el());
            videojs.dom.appendContent(this.el(), mediaName + " - " + timeString);
          }
        }
        const descriptionDisplay = new DescriptionDisplay(this.player);

        // Insert it right before the fullscreen control (at the end of the bar)
        const controlBar = document.getElementsByClassName('vjs-control-bar')[0];
        const fullscreenControl = document.getElementsByClassName('vjs-fullscreen-control')[0];
        controlBar.insertBefore(descriptionDisplay.el(), fullscreenControl);
      }

      // Handle updating quality info
      this.player.on('progress', this.reportQuality);
      this.$root.$on('telemetry', this.reportQuality);
      this.player.on('volumechange', () => {
        if (this.started) {
          this.$store.dispatch('stream/updateMutedInfo', {
            muted: this.player.muted()
          });
        }
      });

      // Remember whether loading has failed, so that we can load again when the stream starts
      const tech = this.player.tech({ IWillNotUseThisInPlugins: true });
      tech.on(Hls.Events.ERROR, () => {
        this.loadFailed = true;
      });
      tech.on(Hls.Events.FRAG_BUFFERED, () => {
        this.loadFailed = false;
      });

      // Native playback has no start position, so we seek there. It ignores seeks before this event.
      this.player.on('loadedmetadata', () => {
        if (!this.started && Math.abs(this.streamPosition() - this.player.currentTime()) > MAX_START_DRIFT_SECONDS) {
          this.player.currentTime(this.streamPosition());
        }
      });

      // Handle drifts during playback (also fixes race conditions for play + seek on Android)
      if (!this.live) {
        this.player.on('durationchange', () => {
          // The stream can only be seeked if it is pre-recorded
          if (this.state === 'STARTED') {
            const seekTime = this.streamPosition();
            if (seekTime - this.player.currentTime() > 2) { // 2 second drift is too much
              this.player.currentTime(seekTime);
            }
          }
        });

        // Catch up if playback stalled for a while, or otherwise got out of place
        this.resyncCheck = new ResyncCheck();
        this.resyncTimer = setInterval(this.resyncStream, RESYNC_CHECK_MS);
      }

      // Handle iOS pausing the video when transitioning to/from fullscreen
      this.player.on('fullscreenchange', () => {
        this.playStream();
      });

      // Recover any errors that might occur
      this.player.on('error', () => {
        this.loadFailed = true;
        try {
          const hls = this.player.tech({ IWillNotUseThisInPlugins: true }).sourceHandler_.hls;
          hls.recoverMediaError();
          this.playStream();
        } catch (_) {
          this.playStream();
        }
      });

      // Load the user's desired volume and store any changes the user makes
      this.player.volume(this.volumePref);
      this.player.on('volumechange', () => {
        if (this.userControllingVolume) {
          this.$store.dispatch('prefs/setVolumePref', this.player.volume());
        }
      });
      this.userControllingVolume = true;

      console.log("src="+this.playlist);

      // Load the stream
      this.loadStream();

      // Start the stream and seek to the appropriate location, if it has started already
      this.playStream();
    },
    beforeDestroy() {
      this.$root.$off('telemetry', this.reportQuality);
      clearInterval(this.resyncTimer);

      // Stream is paused/stopped/not started yet, and our content is about to be disposed

      // Dispose of the player (causes the video to stop and the HTML video tag to be destroyed)
      if (this.player) {
        this.player.dispose();
      }
      this.$store.dispatch('stream/updateQualityInfo', {
        quality: null,
        bandwidth: null
      });
      this.$store.dispatch('stream/updateMutedInfo', {
        muted: null
      });
    },
    methods: {
      loadStream() {
        this.loadFailed = false;
        this.placed = false;
        this.loadBegan = performance.now();
        this.player.error(null);
        this.player.src({
          "type": "application/x-mpegURL",
          "src": this.playlist,
          // The stream can only be seeked if it is pre-recorded
          ...(this.live ? {} : {startPosition: this.streamPosition()})
        });
        this.player.load();
      },
      playStream() {
        if (!this.started || this.state === 'STARTING') {
          return;
        }
        this.state = 'STARTING';
        this.player.play().then(_ => {
          this.$store.dispatch('stream/updateMutedInfo', {
            muted: this.player.muted()
          });
          this.onStreamPlaying();
        }).catch(_ => {
          // Mute the player for the user so that autoplay can work
          this.userControllingVolume = false;
          this.player.muted(true);
          this.$store.dispatch('stream/updateMutedInfo', {
            muted: true
          });
          this.player.play().then(_ => {
            this.onStreamPlaying();
          });
        });
      },
      onStreamPlaying() {
        // Playing also resumes after interruptions, such as going full screen. A viewer who has turned off syncing
        // then carries on from where they were.
        if (this.resyncPref || !this.placed) {
          this.seekStream();
          this.placed = true;
        }
        this.userControllingVolume = true;
        this.state = 'STARTED';
        this.reportQuality(); // a full buffer may not progress for a while
      },
      seekStream() {
        // Seeks the stream to the appropriate location
        // Note: We assume the stream has already started and is running
        if (!this.live) { // The stream can only be seeked if it is pre-recorded
          const seekTime = this.streamPosition();
          if (Math.abs(seekTime - this.player.currentTime()) > MAX_START_DRIFT_SECONDS) {
            this.player.currentTime(seekTime);
          }
        }
      },
      resyncStream() {
        if (!this.resyncPref) {
          this.resyncCheck = new ResyncCheck(); // if it is turned on again, don't wait because of earlier jumps
          return;
        }
        const player = this.player;
        const seekTime = this.streamPosition();
        const offset = playbackOffset(this.$store.state.stream, player.currentTime(), this.streamNow());
        if (this.resyncCheck.shouldJump({
          offset,
          busy: this.state !== 'STARTED' || player.paused() || player.seeking()
            || player.readyState() < 3 // HAVE_FUTURE_DATA: it can't play on yet
            || seekTime >= player.duration(), // the video is over, as the stream can outlast it by a few seconds
          at: performance.now()
        })) {
          console.log("Resyncing: playback was " + offset.toFixed(1) + " s out");
          player.currentTime(seekTime);
        }
      },
      streamNow() {
        return new Date().getTime() + this.offset;
      },
      streamPosition() {
        return expectedPosition(this.$store.state.stream, this.streamNow());
      },
      reportQuality() {
        if (!this.started) {
          return;
        }
        try {
          const player = this.player;
          const hls = player.tech({ IWillNotUseThisInPlugins: true }).sourceHandler_.hls;
          const currentQuality = hls.levels[hls.currentLevel];
          const quality = () => {
            if (!currentQuality || !currentQuality.width || !currentQuality.height || !currentQuality.bitrate) {
              return null;
            } else {
              const width = Math.round(currentQuality.width);
              const height = Math.round(currentQuality.height);
              const kbps = Math.round(currentQuality.bitrate / 1000);
              return width + "x" + height + "@" + kbps + "k";
            }
          }
          const bandwidth = () => isNaN(hls.bandwidthEstimate) ? null : Math.round(hls.bandwidthEstimate)
          const position = () => player.currentTime();
          this.$store.dispatch('stream/updateQualityInfo', {
            quality: quality(),
            bandwidth: bandwidth(),
            position: position()
          });
        } catch (_) {
          // No support for hls.js
        }
      }
    }
  }
</script>

<style lang="scss">
  @import "../../../node_modules/video.js/dist/video-js.css";

  #stream-video {
    display: flex;
    flex-grow: 1;
    align-items: stretch;
  }

  // Cause the video.js element to fill the available space
  .vjs_video_3-dimensions {
    width: auto;
    height: auto;
    flex-grow: 1;
  }

  // Cause elements to space out evenly on the control bar
  .vjs-control-bar {
    align-items: stretch;
    display: flex;
    flex-wrap: nowrap;
    justify-content: space-between;
  }

  // Center content in the description display
  .vjs-description-display {
    align-content: center;
    align-items: center;
    display: flex;
    justify-content: center;
  }

  // Block touch event from pausing the stream
  .vjs-tech {
    pointer-events: none;
  }

  // Safari unnecessarily shows the subs button
  .vjs-subs-caps-button {
    display: none;
  }
</style>
