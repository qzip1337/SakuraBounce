<script lang="ts">
    import {setModuleEnabled} from "../../integration/rest";
    import {convertToSpacedString, spaceSeperatedNames} from "../../theme/theme_config";

    export let name: string;
    export let enabled: boolean;
    export let description: string;
    export let aliases: string[] = [];
    export let favorite: boolean = false;
    export let onopen: (name: string) => void = () => {};
    export let onfavorite: (name: string) => void = () => {};

    $: displayName = $spaceSeperatedNames ? convertToSpacedString(name) : name;
    $: tooltip = aliases.length > 0
        ? `${description} (aka ${aliases.map(alias => $spaceSeperatedNames ? convertToSpacedString(alias) : alias).join(", ")})`
        : description;

    async function toggleModule() {
        await setModuleEnabled(name, !enabled);
    }
</script>

<!-- svelte-ignore a11y-no-static-element-interactions a11y-click-events-have-key-events -->
<div class="mod-card" title={tooltip}>
    <div
            class="upper"
            role="button"
            tabindex="0"
            onclick={() => onopen(name)}
            onkeydown={(e) => (e.key === "Enter" || e.key === " ") && onopen(name)}
    >
        <span class="card-name">{displayName}</span>
    </div>

    <div class="lower" class:active={enabled}>
        <button
                class="toggle-area"
                type="button"
                onclick={toggleModule}
                aria-label="Toggle {displayName}"
        >
            {displayName}
        </button>

        <button
                class="favorite"
                class:on={favorite}
                type="button"
                aria-label="Favorite {displayName}"
                onclick={(event) => {
                    event.stopPropagation();
                    onfavorite(name);
                }}
        >
            <svg viewBox="0 0 24 24" width="18" height="18">
                <path
                        d="M12 20.5c-.3 0-.6-.1-.8-.3C6.6 16.4 3 13.3 3 9.4 3 6.7 5.1 4.5 7.7 4.5c1.6 0 3.2.8 4.3 2.2 1.1-1.4 2.7-2.2 4.3-2.2C18.9 4.5 21 6.7 21 9.4c0 3.9-3.6 7-8.2 10.8-.2.2-.5.3-.8.3z"
                        fill={favorite ? "#ffffff" : "none"}
                        stroke="#ffffff"
                        stroke-width="1.6"
                        stroke-linejoin="round"
                />
            </svg>
        </button>
    </div>
</div>

<style lang="scss">
  .mod-card {
    width: 244px;
    display: flex;
    flex-direction: column;
    user-select: none;
    font-family: "Inter", "Segoe UI", sans-serif;
  }

  .upper {
    height: 87px;
    display: flex;
    align-items: center;
    justify-content: center;
    background-color: #313338;
    border-radius: 12px 12px 0 0;
    border-bottom: 2px solid #494f5c;
    cursor: pointer;
    transition: background-color 0.18s ease;
    overflow: hidden;

    &:hover {
      background-color: #373b45;
    }
  }

  .card-name {
    font-size: 16px;
    font-weight: 700;
    color: #ffffff;
    letter-spacing: 0.02em;
    padding: 0 10px;
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
    max-width: 100%;
  }

  .lower {
    height: 32px;
    display: flex;
    align-items: center;
    background-color: #313338;
    border-radius: 0 0 12px 12px;
    transition: background-color 0.18s ease;

    &:hover:not(.active) {
      background-color: #373b45;
    }

    &.active {
      background-color: #1452cc;

      &:hover {
        background-color: #1247b2;
      }
    }
  }

  .toggle-area {
    flex: 1;
    height: 100%;
    min-width: 0;
    padding: 0 0 0 12px;
    border: none;
    background: transparent;
    color: #ffffff;
    font-family: inherit;
    font-size: 14px;
    font-weight: 500;
    text-align: left;
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
    cursor: pointer;
  }

  .favorite {
    width: 32px;
    height: 32px;
    flex-shrink: 0;
    display: flex;
    align-items: center;
    justify-content: center;
    border: none;
    background: transparent;
    cursor: pointer;
    padding: 0;
    opacity: 0.75;
    transition: opacity 0.15s ease;

    &:hover {
      opacity: 1;
    }

    &.on {
      opacity: 1;
    }
  }
</style>
