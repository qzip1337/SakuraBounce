<script lang="ts">
    import {onMount} from "svelte";
    import {getClientInfo} from "../../../integration/rest";
    import {listen} from "../../../integration/ws";
    import type {IslandStatusEvent, NotificationEvent, NotificationSeverity} from "../../../integration/events";
    import type {HudDynamicIslandSettings} from "../../components";

    export let settings: { [name: string]: any };

    let cSettings: HudDynamicIslandSettings;
    $: cSettings = settings as HudDynamicIslandSettings;

    type IslandMode = "idle" | "notice" | "breaking" | "scaffold";

    let mode: IslandMode = "idle";
    let verb = "";
    let detail = "";
    let severity: NotificationSeverity = "INFO";
    let animationKey = 0;

    let fps = 0;
    let breaking = {progress: 0, title: "", rate: 0};
    let scaffold = {remaining: 0, total: 0};

    let noticeUntil = 0;
    let collapseTimer: ReturnType<typeof setTimeout> | undefined = undefined;

    function refreshFps() {
        getClientInfo()
            .then((info) => fps = info.fps ?? 0)
            .catch(() => fps = 0);
    }

    onMount(() => {
        refreshFps();
        const interval = setInterval(() => {
            refreshFps();
            resolveMode();
        }, 1000);
        return () => clearInterval(interval);
    });

    function resolveMode() {
        if (breaking.progress > 0 || breaking.title !== "") {
            mode = "breaking";
        } else if (Date.now() < noticeUntil) {
            mode = "notice";
        } else if (scaffold.total > 0 && scaffold.remaining > 0) {
            mode = "scaffold";
        } else {
            mode = "idle";
        }
    }

    listen("islandStatus", (e: IslandStatusEvent) => {
        breaking = e.breaking
            ? {progress: e.progress, title: e.title, rate: e.rate}
            : {progress: 0, title: "", rate: 0};
        scaffold = e.scaffold
            ? {remaining: e.remaining, total: e.total}
            : {remaining: 0, total: 0};

        if (Date.now() < noticeUntil) {
            mode = breaking.progress > 0 ? "breaking" : "notice";
        } else {
            resolveMode();
        }
    });

    listen("notification", (e: NotificationEvent) => {
        if (e.severity !== "ENABLED" && e.severity !== "DISABLED") {
            return;
        }

        verb = e.severity === "ENABLED" ? "Enabled" : "Disabled";
        detail = e.message;
        severity = e.severity;
        animationKey++;

        noticeUntil = Date.now() + (cSettings.stayTime ?? 3000);
        mode = "notice";

        if (collapseTimer !== undefined) {
            clearTimeout(collapseTimer);
        }

        collapseTimer = setTimeout(resolveMode, cSettings.stayTime ?? 3000);
    });

    $: notice = mode === "notice";
    $: breakActive = mode === "breaking";
    $: scaffoldActive = mode === "scaffold";

    $: width = notice || breakActive || scaffoldActive
            ? (cSettings.expandedWidth ?? 210)
            : (cSettings.collapsedWidth ?? 100);
    $: height = breakActive ? 48 : scaffoldActive ? 50 : notice ? (cSettings.expandedHeight ?? 36) : (cSettings.collapsedHeight ?? 23);
    $: radius = mode === "idle" ? height / 2 : 8.5;
    $: enabled = severity === "ENABLED";

    $: breakPercent = Math.round(breaking.progress * 100);
    $: scaffoldFraction = scaffold.total > 0 ? Math.min(1, scaffold.remaining / scaffold.total) : 0;
</script>

<div
        class="island"
        style="width: {width}px; height: {height}px; border-radius: {radius}px;"
>
    {#if breakActive}
        <div class="state-content">
            <div class="row">
                <div class="tile bed">
                    <svg viewBox="0 0 24 24" aria-hidden="true">
                        <path fill="currentColor"
                              d="M2 7h2v10H2V7zm3 6h14v4H5v-4zm0-5h4v4H5V8zm6 0h8v4h-8V8z"/>
                    </svg>
                </div>
                <div class="text">
                    <div class="title accent">Breaking</div>
                    <div class="detail">
                        {breakPercent}% · {breaking.rate.toFixed(1)} b/s
                    </div>
                </div>
            </div>
            <div class="bar">
                <span style="transform: scaleX({breaking.progress});"></span>
            </div>
        </div>
    {:else if scaffoldActive}
        <div class="state-content">
            <div class="row tight">
                <div class="tile cube">
                    <svg viewBox="0 0 24 24" aria-hidden="true">
                        <path fill="currentColor"
                              d="M12 2 3 7v10l9 5 9-5V7l-9-5zm0 2.3 6.6 3.7L12 11.7 5.4 8 12 4.3zM5 9.7l6 3.4v7.2l-6-3.3V9.7zm14 0v7.3l-6 3.3v-7.2l6-3.4z"/>
                    </svg>
                </div>
                <div class="text">
                    <div class="title accent">Scaffold</div>
                    <div class="detail">{scaffold.remaining} blocks left</div>
                </div>
            </div>
            <div class="bar thick">
                <span style="transform: scaleX({scaffoldFraction});"></span>
            </div>
        </div>
    {:else if notice}
        <div class="notice-content" key={animationKey}>
            <div class="notice-text">
                <div class="title">{verb}</div>
                <div class="detail">
                    <span class="status" class:on={enabled} class:off={!enabled}>●</span>
                    <span class="module">{detail}</span>
                </div>
            </div>
        </div>
    {:else}
        <div class="idle-content">
            <span class="brand">SakuraBounce</span>
            <span class="separator">·</span>
            <span class="fps">{fps} f</span>
        </div>
    {/if}
</div>

<style lang="scss">
    .island {
        position: relative;
        overflow: hidden;
        background: rgba(8, 8, 8, 0.69);
        box-shadow: 0 4px 12px rgba(0, 0, 0, 0.45);
        color: #e4e1e6;
        font: 8px "Inter", "Google Sans", sans-serif;
        transition:
                width 260ms cubic-bezier(0.2, 0.7, 0.2, 1),
                height 260ms cubic-bezier(0.2, 0.7, 0.2, 1),
                border-radius 250ms;
        will-change: width, height;
    }

    .idle-content {
        display: flex;
        align-items: center;
        gap: 3.5px;
        position: absolute;
        left: 9px;
        top: 0;
        height: 23px;
        white-space: nowrap;
        animation: fade-in 160ms ease-out;
    }

    .brand {
        color: var(--hud-accent-color);
        font-weight: 600;
    }

    .separator {
        color: rgba(228, 225, 230, 0.35);
    }

    .fps {
        color: rgba(228, 225, 230, 0.75);
    }

    .state-content {
        position: absolute;
        left: 0;
        top: 0;
        width: max-content;
        animation: appear 160ms ease-out;
    }

    .row {
        display: flex;
        align-items: center;
        height: 34px;
        padding: 0 8px 0 4px;
        gap: 5px;
    }

    .row.tight {
        height: 36px;
        padding: 0 7px 0 4px;
        gap: 6px;
    }

    .tile {
        flex: none;
        display: grid;
        place-items: center;
        border-radius: 7px;
        background: rgba(20, 22, 22, 0.78);
        color: var(--hud-accent-color);
    }

    .tile.bed {
        width: 27px;
        height: 27px;
    }

    .tile.bed svg {
        width: 20px;
        height: 20px;
    }

    .tile.cube {
        width: 28px;
        height: 28px;
    }

    .tile.cube svg {
        width: 100%;
        height: 100%;
    }

    .text {
        min-width: 0;
        white-space: nowrap;
    }

    .title {
        font-size: 10px;
        line-height: 13px;
        color: #fff;
        white-space: nowrap;
    }

    .title.accent {
        font-size: 9px;
        line-height: 12px;
        color: var(--hud-accent-color);
    }

    .detail {
        display: flex;
        align-items: center;
        gap: 4px;
        font-size: 8px;
        line-height: 12px;
        color: #fff;
        white-space: nowrap;
    }

    .bar {
        position: absolute;
        left: 4px;
        right: 4px;
        top: 35px;
        height: 7.5px;
        border-radius: 4px;
        background: rgba(52, 52, 61, 0.44);
        overflow: hidden;
    }

    .bar.thick {
        top: 37px;
        height: 8px;
        background: #343636;
    }

    .bar span {
        display: block;
        width: 100%;
        height: 100%;
        border-radius: inherit;
        background: var(--hud-accent-color);
        transform-origin: left center;
        transition: transform 0.16s linear;
    }

    .notice-content {
        position: absolute;
        left: 0;
        top: 0;
        width: max-content;
        animation: appear 160ms ease-out;
    }

    .notice-text {
        padding: 6.5px 9px 0 9px;
    }

    .notice-content .title {
        font-size: 10px;
        line-height: 13px;
    }

    .status {
        font-size: 7px;
    }

    .status.on {
        color: #55ff55;
    }

    .status.off {
        color: #ff5555;
    }

    .module {
        overflow: hidden;
        text-overflow: ellipsis;
        max-width: 170px;
        font-size: 9px;
        line-height: 11.5px;
    }

    @keyframes appear {
        0% {
            opacity: 0;
            transform: translateY(-3px);
        }
        100% {
            opacity: 1;
            transform: translateY(0);
        }
    }

    @keyframes fade-in {
        0% {
            opacity: 0;
        }
        100% {
            opacity: 1;
        }
    }
</style>
