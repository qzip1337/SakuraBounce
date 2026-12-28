<script lang="ts">
    import {onMount, tick} from "svelte";
    import type {Module} from "../../../integration/types";
    import {getModules} from "../../../integration/rest";
    import {listen} from "../../../integration/ws";
    import {getTextWidth} from "../../../integration/text_measurement";
    import {flip} from "svelte/animate";
    import {fly} from "svelte/transition";
    import {convertToSpacedString, spaceSeperatedNames} from "../../../theme/theme_config";
    import type {HudArrayListSettings} from "../components";

    export let settings: { [name: string]: any };

    let cSettings = settings as HudArrayListSettings;

    let enabledModules: Module[] = [];

    function moduleIcon(category: string | undefined): string {
        return location.origin + location.pathname + "img/clickgui/icon-" + (category || "misc").toLowerCase() + ".svg";
    }

    async function updateEnabledModules() {
        const modules = await getModules();
        const visibleModules = modules.filter(m => m.enabled && !m.hidden);

        const modulesWithWidths = visibleModules.map(module => {
            const formattedName = $spaceSeperatedNames ? convertToSpacedString(module.name) : module.name;
            const fullName = module.tag == null || !cSettings.showTags
                ? formattedName
                : formattedName + " " + module.tag;

            return {
                ...module,
                width: getTextWidth(fullName, '12px "Rise"')
            };
        });

        modulesWithWidths.sort((a, b) => cSettings.order === "Ascending" ? a.width - b.width : b.width - a.width);

        enabledModules = modulesWithWidths;
        await tick();
    }

    $: if (cSettings !== settings) {
        cSettings = settings as HudArrayListSettings;
        updateEnabledModules();
    }

    spaceSeperatedNames.subscribe(async () => {
        await updateEnabledModules();
    });

    listen("moduleToggle", async () => {
        await updateEnabledModules();
    });

    listen("refreshArrayList", async () => {
        await updateEnabledModules();
    });

    onMount(() => {
        document.fonts.load('12px "Rise"').then(
            () => updateEnabledModules(),
            () => updateEnabledModules()
        );
    });
</script>

<div class="arraylist">
    {#each enabledModules as {name, tag, category} (name)}
        <div
                class="entry"
                style={cSettings.itemAlignment === "Left" ? "margin-right: auto;" : "margin-left: auto;"}
                animate:flip={{ duration: 200 }}
                transition:fly={{ x: 50, duration: 200 }}
        >
            <div class="name-card">
                <span class="name-text">
                    {$spaceSeperatedNames ? convertToSpacedString(name) : name}{#if tag && cSettings.showTags}
                        <span class="tag">{tag}</span>{/if}
                </span>
            </div>
            <div class="icon-card">
                <img src={moduleIcon(category)} alt=""/>
            </div>
        </div>
    {/each}
</div>

<style lang="scss">

  .entry {
    display: flex;
    align-items: stretch;
    gap: 4px;
    width: max-content;
    margin-bottom: 5px;
  }

  .name-card {
    width: fit-content;
    white-space: nowrap;
    padding: 3px 7px;
    border-radius: 7px;
    background: #ffffff14;
    backdrop-filter: blur(3px);
    -webkit-backdrop-filter: blur(3px);
    border: 1px solid rgba(255, 255, 255, 0.16);
    box-shadow: 0 2px 6px #00000028;
    color: var(--hud-accent-color, #ff7eb6);
    font-family: "Rise", "Inter", sans-serif;
    font-size: 12px;
    font-weight: 400;
  }

  .name-text {
    font-weight: 400;
    filter: drop-shadow(0 1px 2px rgba(0, 0, 0, 0.45));
  }

  .tag {
    opacity: 0.85;
    font-weight: 500;
  }

  .icon-card {
    width: 22px;
    min-width: 22px;
    display: flex;
    align-items: center;
    justify-content: center;
    border-radius: 7px;
    background: #ffffff14;
    backdrop-filter: blur(3px);
    -webkit-backdrop-filter: blur(3px);
    border: 1px solid rgba(255, 255, 255, 0.16);
    box-shadow: 0 2px 6px #00000028;
  }

  .icon-card img {
    width: 12px;
    height: 12px;
    filter: brightness(0) invert(1);
    opacity: 0.92;
  }
</style>
