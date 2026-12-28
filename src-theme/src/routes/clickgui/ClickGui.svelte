<script lang="ts">
    import type {Module, ModuleCategory} from "../../integration/types";
    import GlobalSettings from "./GlobalSettings.svelte";
    import Description from "./Description.svelte";
    import {fade} from "svelte/transition";
    import {onMount} from "svelte";
    import {deleteScreen, getCategories, getModules} from "../../integration/rest";
    import {
        clickGuiTabRequest,
        gridSize,
        highlightModuleName,
        showGrid
    } from "./clickgui_store";
    import ScaledClickGuiContent from "./ScaledClickGuiContent.svelte";
    import ModuleCard from "./ModuleCard.svelte";
    import ModuleConfig from "./ModuleConfig.svelte";
    import MusicPanel from "./music/MusicPanel.svelte";
    import {listen} from "../../integration/ws";
    import type {ModuleToggleEvent} from "../../integration/events";

    const FAVORITES_KEY = "clickgui.favorites";
    const WINDOW_WIDTH = 1280;
    const WINDOW_HEIGHT = 800;
    const WINDOW_SCALE = 0.8;

    type Page =
        | { kind: "mods"; category: string }
        | { kind: "module"; name: string }
        | { kind: "settings" }
        | { kind: "music" };

    let modules = $state<Module[]>([]);
    let categories = $state<ModuleCategory[]>([]);
    let icons = $state<Record<string, string>>({});
    let searchQuery = $state("");
    let history = $state<Page[]>([]);
    let historyIndex = $state(0);
    let favorites = $state<string[]>([]);
    let stageWidth = $state(0);
    let stageHeight = $state(0);

    let tabs = $derived(
        categories.length > 0
            ? categories.map(category => category.name)
            : Array.from(new Set(modules.map(module => module.category)))
    );

    let page = $derived<Page | null>(history.length > 0 ? history[historyIndex] : null);

    let fit = $derived(
        stageWidth > 0 && stageHeight > 0
            ? Math.min(WINDOW_SCALE, (stageWidth - 24) / WINDOW_WIDTH, (stageHeight - 24) / WINDOW_HEIGHT)
            : WINDOW_SCALE
    );

    let currentModule = $derived.by(() => {
        const p = page;
        if (!p || p.kind !== "module") {
            return null;
        }
        return modules.find(module => module.name === p.name) ?? null;
    });

    let searchActive = $derived(searchQuery.trim() !== "" && page?.kind !== "module");

    let pageTitle = $derived.by(() => {
        if (searchActive) {
            return "Search";
        }
        const p = page;
        if (!p) {
            return "";
        }
        switch (p.kind) {
            case "mods":
                return p.category;
            case "module":
                return p.name;
            case "settings":
                return "Preferences";
            case "music":
                return "Music";
        }
    });

    let visibleModules = $derived.by(() => {
        const query = searchQuery.trim().toLowerCase();

        if (query !== "" && page?.kind !== "module") {
            return sortFavorites(modules.filter(module =>
                module.name.toLowerCase().includes(query)
                || module.description.toLowerCase().includes(query)
                || (module.aliases ?? []).some(alias => alias.toLowerCase().includes(query))
            ));
        }

        const p = page;
        if (!p || p.kind !== "mods") {
            return [];
        }

        return sortFavorites(modules.filter(module => module.category === p.category));
    });

    onMount(async () => {
        const stored = window.localStorage.getItem(FAVORITES_KEY);
        if (stored) {
            try {
                const parsed = JSON.parse(stored);
                if (Array.isArray(parsed)) {
                    favorites = parsed.filter(item => typeof item === "string");
                }
            } catch {
                favorites = [];
            }
        }

        const loadedCategories = await getCategories();
        categories = loadedCategories;
        icons = Object.fromEntries(
            loadedCategories
                .filter(category => category.icon)
                .map(category => [category.name, category.icon!])
        );

        modules = await getModules();

        const first = tabs[0];
        history = [first ? {kind: "mods", category: first} : {kind: "settings"}];
        historyIndex = 0;
    });

    listen("moduleToggle", (e: ModuleToggleEvent) => {
        const target = modules.find(m => m.name === e.moduleName);
        if (!target || target.enabled === e.enabled) {
            return;
        }
        target.enabled = e.enabled;
    });

    highlightModuleName.subscribe((highlighted) => {
        if (!highlighted) {
            return;
        }
        const owner = modules.find(module => module.name === highlighted);
        if (owner) {
            searchQuery = "";
            openPage({kind: "mods", category: owner.category});
        }
    });

    function sortFavorites(list: Module[]): Module[] {
        const favoriteSet = new Set(favorites);
        const starred = list.filter(module => favoriteSet.has(module.name));
        const rest = list.filter(module => !favoriteSet.has(module.name));
        return [...starred, ...rest];
    }

    function openPage(next: Page) {
        const current = page;
        const same = current !== null
            && current.kind === next.kind
            && (current.kind !== "mods" || (next.kind === "mods" && current.category === next.category))
            && (current.kind !== "module" || (next.kind === "module" && current.name === next.name));

        if (same) {
            return;
        }

        history = [...history.slice(0, historyIndex + 1), next];
        historyIndex = history.length - 1;
        searchQuery = "";
    }

    function goBack() {
        if (historyIndex > 0) {
            historyIndex -= 1;
        }
    }

    function goForward() {
        if (historyIndex < history.length - 1) {
            historyIndex += 1;
        }
    }

    function toggleFavorite(name: string) {
        favorites = favorites.includes(name)
            ? favorites.filter(item => item !== name)
            : [...favorites, name];
        window.localStorage.setItem(FAVORITES_KEY, JSON.stringify(favorites));
    }

    function openModule(name: string) {
        openPage({kind: "module", name});
    }

    async function closeScreen() {
        await deleteScreen();
    }

    function iconFor(category: string): string {
        return icons[category] ?? `img/clickgui/icon-${category.toLowerCase()}.svg`;
    }

    function isCategoryActive(category: string): boolean {
        return page?.kind === "mods" && page.category === category;
    }

    let brandIcon = $derived(icons["Client"] ?? "img/clickgui/icon-client.svg");
</script>

<ScaledClickGuiContent>
    <div
            class="clickgui"
            class:grid={$showGrid}
            style="background-size: {$gridSize}px {$gridSize}px;"
            transition:fade|global={{duration: 140}}
    >
        <Description/>

        <div
                class="oneconfig"
                bind:clientWidth={stageWidth}
                bind:clientHeight={stageHeight}
        >
            <div class="window" style="transform: scale({fit});">
                <div class="sidebar">
                    <div class="brand">
                        <img src={brandIcon} alt="Client">
                        <span>SakuraBounce</span>
                    </div>

                    <div class="section-label">MOD CONFIG</div>

                    <div class="categories">
                        {#each tabs as category (category)}
                            <button
                                    class="cat-btn"
                                    class:active={isCategoryActive(category)}
                                    type="button"
                                    onclick={() => openPage({kind: "mods", category})}
                            >
                                <img class="icon" src={iconFor(category)} alt="">
                                <span>{category}</span>
                            </button>
                        {/each}
                    </div>

                    <div class="section-label">PERSONALIZATION</div>

                    <button
                            class="cat-btn"
                            class:active={page?.kind === "settings"}
                            type="button"
                            onclick={() => openPage({kind: "settings"})}
                    >
                        <img class="icon" src={iconFor("Client")} alt="">
                        <span>Preferences</span>
                    </button>

                    <div class="sidebar-bottom">
                        <button
                                class="cat-btn"
                                class:active={page?.kind === "music"}
                                type="button"
                                onclick={() => openPage({kind: "music"})}
                        >
                            <svg class="icon icon-white" viewBox="0 0 24 24" fill="none" stroke="#ffffff"
                                 stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
                                <path d="M9 18V5l10-2v13"/>
                                <circle cx="6" cy="18" r="3"/>
                                <circle cx="16" cy="16" r="3"/>
                            </svg>
                            <span>Music</span>
                        </button>

                        <button
                                class="cat-btn"
                                type="button"
                                onclick={() => clickGuiTabRequest.set(1)}
                        >
                            <svg class="icon icon-white" viewBox="0 0 24 24" fill="none" stroke="#ffffff"
                                 stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
                                <rect x="3" y="3" width="18" height="18" rx="2"/>
                                <path d="M3 9h18M9 21V9"/>
                            </svg>
                            <span>Edit HUD</span>
                        </button>

                        <button
                                class="cat-btn destructive"
                                type="button"
                                onclick={closeScreen}
                        >
                            <svg class="icon icon-white" viewBox="0 0 24 24" fill="none" stroke="#ffffff"
                                 stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
                                <path d="M18 6 6 18M6 6l12 12"/>
                            </svg>
                            <span>Close</span>
                        </button>
                    </div>
                </div>

                <div class="main">
                    <div class="topbar">
                        <button
                                class="nav-btn"
                                type="button"
                                aria-label="Back"
                                disabled={historyIndex <= 0}
                                onclick={goBack}
                        >
                            <svg viewBox="0 0 24 24" width="18" height="18" fill="currentColor">
                                <path d="M15.41 7.41 14 6l-6 6 6 6 1.41-1.41L10.83 12z"/>
                            </svg>
                        </button>

                        <button
                                class="nav-btn"
                                type="button"
                                aria-label="Forward"
                                disabled={historyIndex >= history.length - 1}
                                onclick={goForward}
                        >
                            <svg viewBox="0 0 24 24" width="18" height="18" fill="currentColor">
                                <path d="M10 6 8.59 7.41 13.17 12l-4.58 4.59L10 18l6-6z"/>
                            </svg>
                        </button>

                        <p class="page-title">{pageTitle}</p>

                        <div class="search-box">
                            <img class="search-icon" src="img/menu/icon-search.svg" alt="">
                            <input
                                    type="text"
                                    placeholder="Search..."
                                    bind:value={searchQuery}
                            >
                        </div>
                    </div>

                    <div class="scroll">
                        {#if searchActive}
                            <div class="grid">
                                {#if visibleModules.length === 0}
                                    <p class="empty">Looks like there is nothing here. Try another category?</p>
                                {:else}
                                    {#each visibleModules as module (module.name)}
                                        <ModuleCard
                                                name={module.name}
                                                enabled={module.enabled}
                                                description={module.description}
                                                aliases={module.aliases ?? []}
                                                favorite={favorites.includes(module.name)}
                                                onopen={openModule}
                                                onfavorite={toggleFavorite}
                                        />
                                    {/each}
                                {/if}
                            </div>
                        {:else if page?.kind === "module"}
                            {#if currentModule}
                                {#key currentModule.name}
                                    <ModuleConfig
                                            name={currentModule.name}
                                            enabled={currentModule.enabled}
                                            description={currentModule.description}
                                            aliases={currentModule.aliases ?? []}
                                            {searchQuery}
                                    />
                                {/key}
                            {:else}
                                <p class="empty">Module not found</p>
                            {/if}
                        {:else if page?.kind === "settings"}
                            <div class="panel">
                                <GlobalSettings/>
                            </div>
                        {:else if page?.kind === "music"}
                            <div class="panel">
                                <MusicPanel/>
                            </div>
                        {:else}
                            <div class="grid">
                                {#if visibleModules.length === 0}
                                    <p class="empty">Looks like there is nothing here. Try another category?</p>
                                {:else}
                                    {#each visibleModules as module (module.name)}
                                        <ModuleCard
                                                name={module.name}
                                                enabled={module.enabled}
                                                description={module.description}
                                                aliases={module.aliases ?? []}
                                                favorite={favorites.includes(module.name)}
                                                onopen={openModule}
                                                onfavorite={toggleFavorite}
                                        />
                                    {/each}
                                {/if}
                            </div>
                        {/if}
                    </div>
                </div>
            </div>
        </div>
    </div>
</ScaledClickGuiContent>

<style lang="scss">
  .clickgui {
    position: absolute;
    inset: 0;

    &.grid {
      background-image: linear-gradient(to right, var(--clickgui-grid-color) 1px, transparent 1px),
      linear-gradient(to bottom, var(--clickgui-grid-color) 1px, transparent 1px);
    }
  }

  .oneconfig {
    width: 100%;
    height: 100%;
    display: flex;
    align-items: center;
    justify-content: center;
    overflow: hidden;
  }

  .window {
    width: 1280px;
    height: 800px;
    flex-shrink: 0;
    display: flex;
    border-radius: 20px;
    overflow: hidden;
    background: #151617;
    box-shadow: 0 20px 64px rgba(0, 0, 0, 0.5);
    color: #ffffff;
    font-family: Inter, "Segoe UI", sans-serif;
    transform-origin: center center;
    user-select: none;
  }

  .sidebar {
    width: 224px;
    flex-shrink: 0;
    display: flex;
    flex-direction: column;
    padding: 16px 16px 12px;
    background: rgba(21, 22, 23, 0.95);
    border-right: 1px solid #222326;
    overflow: hidden;
  }

  .brand {
    display: flex;
    align-items: center;
    gap: 8px;
    padding: 2px 8px 0;
    height: 44px;
    flex-shrink: 0;

    img {
      width: 40px;
      height: 40px;
    }

    span {
      font-size: 15px;
      font-weight: 800;
      letter-spacing: 0.04em;
      text-transform: uppercase;
      color: #ffffff;
      white-space: nowrap;
      overflow: hidden;
      text-overflow: ellipsis;
    }
  }

  .section-label {
    font-size: 12px;
    font-weight: 600;
    color: rgba(255, 255, 255, 0.5);
    padding: 14px 4px 8px;
    letter-spacing: 0.02em;
    flex-shrink: 0;
  }

  .categories {
    display: flex;
    flex-direction: column;
    gap: 4px;
    overflow-y: auto;
    scrollbar-width: none;

    &::-webkit-scrollbar {
      width: 0;
    }
  }

  .cat-btn {
    display: flex;
    align-items: center;
    gap: 10px;
    width: 100%;
    height: 36px;
    padding: 0 12px;
    border: none;
    border-radius: 12px;
    background: transparent;
    color: rgba(255, 255, 255, 0.8);
    font-size: 14px;
    font-weight: 600;
    text-align: left;
    cursor: pointer;
    flex-shrink: 0;
    transition: background-color 0.15s ease, color 0.15s ease;

    .icon {
      width: 16px;
      height: 16px;
      flex-shrink: 0;
      opacity: 0.8;
    }

    .icon.icon-white {
      opacity: 0.9;
    }

    &:hover {
      background: rgba(255, 255, 255, 0.1);
      color: #ffffff;
    }

    &.active {
      background: #1452cc;
      color: #ffffff;

      .icon {
        opacity: 1;
      }
    }

    &.destructive:hover {
      background: rgba(217, 32, 32, 0.8);
    }
  }

  .sidebar-bottom {
    margin-top: auto;
    display: flex;
    flex-direction: column;
    gap: 4px;
    padding-top: 12px;
    flex-shrink: 0;
  }

  .main {
    flex: 1;
    min-width: 0;
    display: flex;
    flex-direction: column;
    background: #151617;
  }

  .topbar {
    height: 72px;
    flex-shrink: 0;
    display: flex;
    align-items: center;
    gap: 10px;
    padding: 0 16px;
    border-bottom: 1px solid #222326;
  }

  .nav-btn {
    width: 40px;
    height: 40px;
    flex-shrink: 0;
    display: flex;
    align-items: center;
    justify-content: center;
    border: none;
    border-radius: 10px;
    background: rgba(255, 255, 255, 0.03);
    color: rgba(255, 255, 255, 0.8);
    cursor: pointer;
    transition: background-color 0.15s ease, color 0.15s ease;

    &:hover:not(:disabled) {
      background: rgba(255, 255, 255, 0.1);
      color: #ffffff;
    }

    &:disabled {
      opacity: 0.3;
      cursor: default;
    }
  }

  .page-title {
    flex: 1;
    margin: 0 0 0 6px;
    font-size: 18px;
    font-weight: 600;
    color: #ffffff;
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
  }

  .search-box {
    width: 248px;
    height: 40px;
    flex-shrink: 0;
    display: flex;
    align-items: center;
    gap: 8px;
    padding: 0 12px;
    border-radius: 12px;
    background: #222326;
    border: 1px solid transparent;
    transition: border-color 0.15s ease;

    &:focus-within {
      border-color: #1452cc;
    }

    .search-icon {
      width: 14px;
      height: 14px;
      opacity: 0.55;
      flex-shrink: 0;
    }

    input {
      width: 100%;
      background: none;
      border: none;
      outline: none;
      color: #ffffff;
      font-size: 13px;

      &::placeholder {
        color: rgba(255, 255, 255, 0.5);
      }
    }
  }

  .scroll {
    flex: 1;
    overflow-y: auto;
    padding: 16px;
    min-height: 0;

    &::-webkit-scrollbar {
      width: 6px;
    }

    &::-webkit-scrollbar-thumb {
      background: #494f5c;
      border-radius: 8px;
    }
  }

  .grid {
    display: grid;
    grid-template-columns: repeat(4, 244px);
    gap: 16px;
    justify-content: center;
    align-content: start;
  }

  .empty {
    grid-column: 1 / -1;
    margin: 0;
    padding: 40px 0;
    text-align: center;
    font-size: 14px;
    font-weight: 500;
    color: rgba(255, 255, 255, 0.6);
  }

  .panel {
    max-width: 1024px;
    margin: 0 auto;
  }
</style>
