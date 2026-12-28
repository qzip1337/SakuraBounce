<script lang="ts">
    import {onMount} from "svelte";
    import {getModuleSettings, setModuleEnabled, setModuleSettings} from "../../integration/rest";
    import type {ConfigurableSetting, ModuleSetting} from "../../integration/types";
    import GenericSetting from "./setting/common/GenericSetting.svelte";

    export let name: string;
    export let enabled: boolean;
    export let description: string = "";
    export let aliases: string[] = [];
    export let searchQuery: string = "";

    let configurable: ConfigurableSetting | undefined = undefined;
    let loading = true;
    let loadFailed = false;

    const path = `clickgui.${name}`;

    const WIDE_TYPES = new Set([
        "TOGGLEABLE",
        "CONFIGURABLE",
        "MUTABLE_LIST",
        "ITEM_LIST",
        "REGISTRY_LIST",
        "REGISTRY_MUTABLE_LIST",
        "CURVE",
        "COLOR",
        "VECTOR3_I",
        "VECTOR3_D",
    ]);

    onMount(() => {
        void loadSettings();
    });

    async function loadSettings() {
        loading = true;
        loadFailed = false;

        try {
            configurable = await getModuleSettings(name);
        } catch {
            loadFailed = true;
        } finally {
            loading = false;
        }
    }

    let saveTimer: number | null = null;

    function updateModuleSettings() {
        if (!configurable) {
            return;
        }

        if (saveTimer !== null) {
            clearTimeout(saveTimer);
        }

        saveTimer = window.setTimeout(() => {
            saveTimer = null;

            if (configurable) {
                void setModuleSettings(name, configurable);
            }
        }, 150);
    }

    function toggleModule() {
        void setModuleEnabled(name, !enabled);
    }

    function isWide(setting: ModuleSetting): boolean {
        return WIDE_TYPES.has(setting.valueType);
    }

    function matchesSearch(setting: ModuleSetting): boolean {
        const query = searchQuery.trim().toLowerCase();

        if (query === "") {
            return true;
        }

        return setting.name.toLowerCase().includes(query)
            || (setting.description ?? "").toLowerCase().includes(query);
    }

    let visibleSettings: ModuleSetting[] = [];
    $: visibleSettings = configurable ? configurable.value.filter((setting: ModuleSetting) => matchesSearch(setting)) : [];
</script>

<div class="config-page">
    <div class="module-head">
        <div class="head-info">
            <p class="head-desc">{description}</p>
            {#if aliases.length > 0}
                <p class="head-aliases">aka {aliases.join(", ")}</p>
            {/if}
        </div>

        <button
                class="head-toggle"
                class:on={enabled}
                type="button"
                aria-label="Toggle {name}"
                onclick={toggleModule}
        >
            <span class="head-thumb"></span>
        </button>
    </div>

    {#if configurable}
        {#if visibleSettings.length === 0}
            <p class="hint">No settings match the search.</p>
        {:else}
            <div class="option-card">
                {#each visibleSettings as setting, index (setting.name + index)}
                    <div class="option-frame" class:wide={isWide(setting)}>
                        <GenericSetting {path} bind:setting on:change={updateModuleSettings}/>
                    </div>
                {/each}
            </div>
        {/if}
    {:else if loading}
        <p class="hint">Loading settings...</p>
    {:else if loadFailed}
        <p class="hint hint-error">Failed to load settings</p>
    {:else}
        <p class="hint">No settings</p>
    {/if}
</div>

<style lang="scss">
  .config-page {
    padding: 16px 16px 32px;
    color: #ffffff;
    overflow-y: auto;
    flex: 1;

    &::-webkit-scrollbar {
      width: 6px;
    }

    &::-webkit-scrollbar-thumb {
      background: #494f5c;
      border-radius: 8px;
    }
  }

  .module-head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 16px;
    padding: 0 8px 16px;
  }

  .head-info {
    min-width: 0;
  }

  .head-desc {
    margin: 0;
    font-size: 15px;
    font-weight: 500;
    color: rgba(255, 255, 255, 0.92);
  }

  .head-aliases {
    margin: 4px 0 0;
    font-size: 12px;
    color: rgba(255, 255, 255, 0.5);
  }

  .head-toggle {
    position: relative;
    width: 40px;
    height: 22px;
    flex-shrink: 0;
    border: none;
    border-radius: 12px;
    background-color: #313338;
    cursor: pointer;
    transition: background-color 0.18s ease;

    .head-thumb {
      position: absolute;
      top: 3px;
      left: 3px;
      width: 16px;
      height: 16px;
      border-radius: 50%;
      background: #ffffff;
      transition: transform 0.18s ease;
    }

    &.on {
      background-color: #1452cc;

      .head-thumb {
        transform: translateX(18px);
      }
    }
  }

  .option-card {
    display: grid;
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 8px 16px;
    padding: 16px;
    background-color: #0d0e0f;
    border-radius: 20px;
    max-width: 1024px;
    margin: 0 auto;
  }

  .option-frame {
    min-width: 0;
    padding: 4px 8px;

    &.wide {
      grid-column: span 2;
    }
  }

  .hint {
    margin: 8px;
    font-size: 14px;
    color: rgba(255, 255, 255, 0.6);
  }

  .hint-error {
    color: #fd9b9b;
  }
</style>
