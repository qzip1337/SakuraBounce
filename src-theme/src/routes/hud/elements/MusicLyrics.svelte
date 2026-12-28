<script lang="ts">
    import {onMount} from "svelte";
    import {REST_BASE} from "../../../integration/host";

    type Playback = {
        title: string;
        artists: string;
        line: string;
        translation: string;
        following: string[];
        playing: boolean;
        position: number;
    };

    const EMPTY: Playback = {
        title: "",
        artists: "",
        line: "",
        translation: "",
        following: [],
        playing: false,
        position: 0
    };

    let playback = $state<Playback>(EMPTY);

    onMount(() => {
        let disposed = false;

        const poll = async () => {
            try {
                const response = await fetch(`${REST_BASE}/api/v1/client/music/state`);

                if (response.ok && !disposed) {
                    const data = await response.json() as Playback;
                    playback = {...EMPTY, ...data, following: data.following ?? []};
                }
            } catch {
                // The interop server can be briefly unavailable while a world loads; just keep the last snapshot.
            }
        };

        void poll();
        const timer = window.setInterval(poll, 250);

        return () => {
            disposed = true;
            window.clearInterval(timer);
        };
    });

    let hasLine = $derived(playback.line.trim() !== "");
    let hasTrack = $derived(playback.title.trim() !== "");
</script>

{#if hasLine}
    <div class="music-lyrics">
        <div class="current">{playback.line}</div>

        {#if playback.translation}
            <div class="translation">{playback.translation}</div>
        {/if}

        {#if playback.following.length > 0}
            <div class="next">
                {#each playback.following as line, i (i)}
                    <span>{line}</span>
                {/each}
            </div>
        {/if}
    </div>
{:else if hasTrack}
    <div class="music-lyrics idle">
        <div class="current">{playback.playing ? "♪" : "❙❙"} {playback.title}</div>

        {#if playback.artists}
            <div class="translation">{playback.artists}</div>
        {/if}
    </div>
{/if}

<style lang="scss">
  .music-lyrics {
    display: flex;
    flex-direction: column;
    align-items: center;
    gap: 2px;
    max-width: 520px;
    text-align: center;
    text-shadow: 0 1px 4px rgba(0, 0, 0, .55);
  }

  .current {
    font-size: 18px;
    font-weight: 600;
    color: var(--music-lyrics-color, #ffffff);
    letter-spacing: .2px;
    transition: opacity .2s ease;
  }

  .translation {
    font-size: 12px;
    color: var(--music-lyrics-translation-color, rgba(255, 255, 255, .72));
  }

  .next {
    display: flex;
    flex-direction: column;
    gap: 1px;
    margin-top: 3px;
    font-size: 12px;
    color: rgba(255, 255, 255, .38);

    span {
      white-space: nowrap;
    }
  }

  .idle .current {
    color: rgba(255, 255, 255, .8);
  }
</style>
