<script lang="ts">
    import {onMount} from "svelte";
    import {flushSession, isMusicHost, restoreSession, startHostLoop} from "../../integration/music";

    /**
     * This route is never shown. MusicPlayerHost loads it in a hidden browser that stays alive for the whole
     * game session, so playback continues on the title screen and while other screens are open.
     */
    onMount(() => {
        if (!isMusicHost) {
            return;
        }

        startHostLoop();
        void restoreSession();

        const flush = () => flushSession();

        window.addEventListener("pagehide", flush);

        return () => {
            window.removeEventListener("pagehide", flush);
            flush();
        };
    });
</script>

<div class="music-host"></div>

<style>
    .music-host {
        position: fixed;
        width: 0;
        height: 0;
        overflow: hidden;
        opacity: 0;
        pointer-events: none;
    }
</style>
