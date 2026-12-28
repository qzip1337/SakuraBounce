<script lang="ts">
    import {onDestroy, onMount} from "svelte";
    import QRCode from "qrcode";
    import {
        createLoginQr,
        isMusicHost,
        logout,
        music,
        next,
        playTrack,
        pollLogin,
        previous,
        refreshStatus,
        restoreSession,
        search,
        seek,
        setShowTranslation,
        setVolume,
        startControlSync,
        stopControlSync,
        toggle
    } from "../../../integration/music";

    let query = $state<string>("");
    let qrKey = $state<string>("");
    let qrImage = $state<string>("");
    let loginHint = $state<string>("Scan with the NetEase Cloud Music app");
    let pollTimer: number | null = null;
    let lyricBox: HTMLDivElement | undefined = $state(undefined);

    const track = $derived($music.index >= 0 && $music.index < $music.queue.length ? $music.queue[$music.index] : null);

    function stopPolling() {
        if (pollTimer !== null) {
            window.clearInterval(pollTimer);
            pollTimer = null;
        }
    }

    async function startLogin() {
        stopPolling();
        loginHint = "Requesting QR code...";

        try {
            const qr = await createLoginQr();
            qrKey = qr.key;
            qrImage = await QRCode.toDataURL(qr.url, {
                margin: 1,
                width: 200,
                color: {dark: "#ffffff", light: "#00000000"}
            });
            loginHint = "Scan with the NetEase Cloud Music app";

            pollTimer = window.setInterval(async () => {
                if (!qrKey) {
                    return;
                }

                try {
                    const poll = await pollLogin(qrKey);

                    if ($music.loggedIn) {
                        stopPolling();
                        loginHint = "Logged in";
                    } else if (poll.code === 803) {
                        stopPolling();
                        loginHint = "Scan accepted, but no session cookie arrived - click refresh";
                    } else if (poll.code === 802) {
                        loginHint = "Scanned - confirm on your phone";
                    } else if (poll.code === 800) {
                        stopPolling();
                        loginHint = "QR code expired, click refresh";
                    } else if (poll.code === 801) {
                        loginHint = "Waiting for you to scan...";
                    }
                } catch (error) {
                    stopPolling();
                    loginHint = String(error);
                }
            }, 2000);
        } catch (error) {
            loginHint = String(error);
        }
    }

    onMount(() => {
        void refreshStatus();

        if (isMusicHost) {
            void restoreSession();
        } else {
            startControlSync();
        }
    });

    onDestroy(() => {
        stopPolling();
        stopControlSync();
    });

    $effect(() => {
        if ($music.loggedIn) {
            stopPolling();
        }
    });

    $effect(() => {
        if ($music.line >= 0 && lyricBox) {
            const active = lyricBox.querySelector<HTMLElement>(".lyric-line.active");
            active?.scrollIntoView({block: "center", behavior: "smooth"});
        }
    });

    function formatTime(ms: number): string {
        const total = Math.max(0, Math.floor(ms / 1000));
        const minutes = Math.floor(total / 60);
        const seconds = total % 60;
        return `${minutes}:${seconds.toString().padStart(2, "0")}`;
    }

    async function submitSearch() {
        await search(query);
    }

    function onSeek(event: Event) {
        const target = event.currentTarget as HTMLInputElement;
        seek(Number(target.value));
    }
</script>

<div class="music">
    <div class="account">
        <div class="identity">
            <div class="avatar">{($music.nickname ?? "?").slice(0, 1).toUpperCase()}</div>
            <div class="who">
                <span class="name">{$music.nickname ?? "Not logged in"}</span>
                <span class="sub">{$music.loggedIn ? "NetEase Cloud Music" : "Login required"}</span>
            </div>
        </div>

        {#if $music.loggedIn}
            <button class="ghost" on:click={() => logout()}>Logout</button>
        {/if}
    </div>

    {#if !$music.loggedIn}
        <div class="login">
            {#if qrImage}
                <img class="qr" src={qrImage} alt="NetEase login QR"/>
            {:else}
                <div class="qr placeholder">QR</div>
            {/if}

            <div class="login-side">
                <p class="hint">{loginHint}</p>
                <button class="primary" on:click={startLogin}>Refresh QR</button>
                <p class="tiny">Song playback is limited to tracks NetEase allows for streaming.</p>
            </div>
        </div>
    {:else}
        <div class="search-row">
            <input
                    class="search"
                    type="text"
                    placeholder="Search songs..."
                    bind:value={query}
                    on:keydown={(event) => event.key === "Enter" && submitSearch()}
            />
            <button class="primary" on:click={submitSearch}>Search</button>
        </div>

        {#if $music.error}
            <div class="error">{$music.error}</div>
        {/if}

        <div class="body">
            <div class="results">
                {#each $music.tracks as result (result.id)}
                    <button
                            class="row"
                            class:playing={track?.id === result.id}
                            on:click={() => playTrack(result, $music.tracks)}
                    >
                        <span class="title">{result.name}</span>
                        <span class="meta">{result.artists}</span>
                    </button>
                {/each}

                {#if $music.tracks.length === 0}
                    <div class="empty">Search for a song to get started</div>
                {/if}
            </div>

            <div class="side">
                <div class="player">
                    <div class="now">
                        <span class="title">{track?.name ?? "Nothing playing"}</span>
                        <span class="meta">{track?.artists ?? ""}</span>
                    </div>

                    <div class="progress-row">
                        <span class="time">{formatTime($music.position)}</span>
                        <input
                                class="progress"
                                type="range"
                                min="0"
                                max={Math.max($music.duration, 1)}
                                value={$music.position}
                                on:input={onSeek}
                        />
                        <span class="time">{formatTime($music.duration)}</span>
                    </div>

                    <div class="controls">
                        <button class="ghost" on:click={previous}>⏮</button>
                        <button class="primary round" on:click={toggle}>{$music.playing ? "⏸" : "▶"}</button>
                        <button class="ghost" on:click={next}>⏭</button>

                        <input
                                class="volume"
                                type="range"
                                min="0"
                                max="1"
                                step="0.01"
                                value={$music.volume}
                                on:input={(event) => setVolume(Number((event.currentTarget as HTMLInputElement).value))}
                        />
                    </div>
                </div>

                <div class="lyrics" bind:this={lyricBox}>
                    <label class="toggle">
                        <input
                                type="checkbox"
                                checked={$music.showTranslation}
                                on:change={(event) => setShowTranslation((event.currentTarget as HTMLInputElement).checked)}
                        />
                        Show translation
                    </label>

                    {#each $music.lyrics as lyric, index (index)}
                        <div class="lyric-line" class:active={index === $music.line}>
                            <span class="text">{lyric.text}</span>
                            {#if $music.showTranslation && lyric.translation}
                                <span class="translation">{lyric.translation}</span>
                            {/if}
                        </div>
                    {/each}

                    {#if $music.lyrics.length === 0}
                        <div class="empty">No lyrics for this track</div>
                    {/if}
                </div>
            </div>
        </div>
    {/if}
</div>

<style lang="scss">
  .music {
    display: flex;
    flex-direction: column;
    gap: 10px;
    height: 100%;
    padding: 10px;
    color: #fff;
    font-size: 12px;
  }

  .account {
    display: flex;
    align-items: center;
    justify-content: space-between;
    padding: 8px 10px;
    border: 1px solid var(--clickgui-border-color);
    border-radius: 10px;
    background: var(--clickgui-base-85-color);
  }

  .identity {
    display: flex;
    align-items: center;
    gap: 9px;
  }

  .avatar {
    width: 26px;
    height: 26px;
    display: grid;
    place-items: center;
    border-radius: 8px;
    font-size: 12px;
    font-weight: 600;
    background: color-mix(in srgb, var(--accent-color) 80%, transparent);
  }

  .who {
    display: flex;
    flex-direction: column;
    line-height: 1.2;

    .name {
      font-size: 12.5px;
      font-weight: 600;
    }

    .sub {
      font-size: 10.5px;
      opacity: .55;
    }
  }

  button {
    border: none;
    cursor: pointer;
    font: inherit;
    border-radius: 8px;
    padding: 6px 12px;
    transition: background .18s ease, color .18s ease, transform .12s ease;
  }

  .primary {
    background: color-mix(in srgb, var(--accent-color) 85%, transparent);
    color: #fff;

    &:hover {
      background: var(--accent-color);
    }

    &.round {
      width: 34px;
      height: 34px;
      padding: 0;
      border-radius: 50%;
    }
  }

  .ghost {
    background: rgba(255, 255, 255, .06);
    color: rgba(255, 255, 255, .78);

    &:hover {
      background: rgba(255, 255, 255, .12);
    }
  }

  .login {
    display: flex;
    gap: 16px;
    align-items: center;
    padding: 14px;
    border: 1px solid var(--clickgui-border-color);
    border-radius: 10px;
    background: var(--clickgui-base-85-color);
  }

  .qr {
    width: 168px;
    height: 168px;
    border-radius: 10px;
    background: #0b0b0e;
    object-fit: contain;

    &.placeholder {
      display: grid;
      place-items: center;
      color: rgba(255, 255, 255, .3);
    }
  }

  .login-side {
    display: flex;
    flex-direction: column;
    gap: 8px;
    align-items: flex-start;
  }

  .hint {
    margin: 0;
    font-size: 12px;
    color: rgba(255, 255, 255, .85);
  }

  .tiny {
    margin: 0;
    font-size: 10.5px;
    opacity: .45;
    max-width: 260px;
  }

  .search-row {
    display: flex;
    gap: 8px;
  }

  .search {
    flex: 1;
    padding: 8px 12px;
    border-radius: 9px;
    border: 1px solid var(--clickgui-border-color);
    background: var(--clickgui-base-85-color);
    color: #fff;
    font: inherit;
    outline: none;

    &:focus {
      border-color: color-mix(in srgb, var(--accent-color) 60%, transparent);
    }
  }

  .error {
    padding: 6px 10px;
    border-radius: 8px;
    background: color-mix(in srgb, #ff3b3b 20%, transparent);
    color: #ffb3b3;
    font-size: 11px;
  }

  .body {
    display: grid;
    grid-template-columns: minmax(0, 1fr) minmax(0, 1.05fr);
    gap: 10px;
    min-height: 0;
    flex: 1;
  }

  .results {
    overflow-y: auto;
    display: flex;
    flex-direction: column;
    gap: 3px;
    padding-right: 2px;
    min-height: 0;
  }

  .row {
    display: flex;
    flex-direction: column;
    align-items: flex-start;
    gap: 2px;
    padding: 6px 9px;
    border-radius: 8px;
    background: rgba(255, 255, 255, .03);
    color: #fff;
    text-align: left;

    &:hover {
      background: rgba(255, 255, 255, .08);
    }

    &.playing {
      background: color-mix(in srgb, var(--accent-color) 26%, transparent);
    }

    .title {
      font-size: 12px;
      font-weight: 500;
    }

    .meta {
      font-size: 10.5px;
      opacity: .5;
    }
  }

  .side {
    display: flex;
    flex-direction: column;
    gap: 8px;
    min-height: 0;
  }

  .player {
    display: flex;
    flex-direction: column;
    gap: 7px;
    padding: 10px;
    border-radius: 10px;
    border: 1px solid var(--clickgui-border-color);
    background: var(--clickgui-base-85-color);
  }

  .now {
    display: flex;
    flex-direction: column;
    gap: 2px;

    .title {
      font-size: 12.5px;
      font-weight: 600;
    }

    .meta {
      font-size: 10.5px;
      opacity: .55;
    }
  }

  .progress-row {
    display: flex;
    align-items: center;
    gap: 7px;

    .time {
      font-size: 10px;
      opacity: .6;
      min-width: 30px;
      text-align: center;
    }
  }

  input[type=range] {
    -webkit-appearance: none;
    appearance: none;
    height: 3px;
    border-radius: 3px;
    background: rgba(255, 255, 255, .16);
    outline: none;
    flex: 1;

    &::-webkit-slider-thumb {
      -webkit-appearance: none;
      width: 9px;
      height: 9px;
      border-radius: 50%;
      background: var(--accent-color);
      cursor: pointer;
    }
  }

  .controls {
    display: flex;
    align-items: center;
    gap: 6px;

    .volume {
      max-width: 70px;
    }
  }

  .lyrics {
    flex: 1;
    overflow-y: auto;
    min-height: 0;
    padding: 8px 10px;
    border-radius: 10px;
    border: 1px solid var(--clickgui-border-color);
    background: var(--clickgui-base-85-color);
    display: flex;
    flex-direction: column;
    gap: 5px;
  }

  .toggle {
    display: flex;
    align-items: center;
    gap: 6px;
    font-size: 10.5px;
    opacity: .6;
    margin-bottom: 2px;
  }

  .lyric-line {
    display: flex;
    flex-direction: column;
    gap: 1px;
    font-size: 11.5px;
    color: rgba(255, 255, 255, .38);
    transition: color .2s ease, transform .2s ease;

    .translation {
      font-size: 10.5px;
      opacity: .65;
    }

    &.active {
      color: #fff;
      font-weight: 600;
      transform: translateX(2px);

      .translation {
        color: color-mix(in srgb, var(--accent-color) 70%, #fff);
      }
    }
  }

  .empty {
    padding: 12px;
    text-align: center;
    font-size: 11px;
    opacity: .35;
  }
</style>
