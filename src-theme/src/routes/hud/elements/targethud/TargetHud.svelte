<script lang="ts">
    import {listen} from "../../../../integration/ws.js";
    import type {PlayerData} from "../../../../integration/types";
    import {REST_BASE} from "../../../../integration/host";
    import {itemTextureUrl} from "../../../../integration/rest";
    import {fly} from "svelte/transition";
    import HealthProgress from "./HealthProgress.svelte";
    import type {ClientPlayerDataEvent, TargetChangeEvent} from "../../../../integration/events";

    const HIDE_DELAY = 500;

    let target: PlayerData | null = null;
    let self: PlayerData | null = null;
    let visible = false;

    let hideTimeout: number;

    function startHideTimeout() {
        clearTimeout(hideTimeout);
        hideTimeout = setTimeout(() => visible = false, HIDE_DELAY);
    }

    listen("targetChange", (data: TargetChangeEvent) => {
        target = data.target;
        visible = true;
        startHideTimeout();
    });

    listen("clientPlayerData", (data: ClientPlayerDataEvent) => {
        self = data.playerData;
    });

    startHideTimeout();

    $: targetHealth = target != null ? target.actualHealth + target.absorption : 0;
    $: targetMaxHealth = target != null ? Math.max(target.maxHealth + target.absorption, 1) : 1;
    $: selfHealth = self != null ? self.actualHealth + self.absorption : 0;

    // W/L shows who would win the trade right now, based on the remaining effective health.
    $: outcome = target != null && self != null ? (selfHealth > targetHealth ? "W" : "L") : "";

    $: distance = target != null && self != null
        ? Math.hypot(self.position.x - target.position.x, self.position.z - target.position.z)
        : 0;

    $: hearts = targetHealth / targetMaxHealth * 20;

    $: armorItems = target != null ? [...target.armorItems].reverse().filter(stack => stack.count > 0) : [];

    function hasEnchantment(enchantments: { [name: string]: number } | undefined) {
        return enchantments != null && Object.keys(enchantments).length > 0;
    }
</script>

{#if visible && target != null}
    <div class="targethud" transition:fly={{ y: -10, duration: 200 }}>
        <div class="avatar">
            <img src="{REST_BASE}/api/v1/client/resource/skin?uuid={target.uuid}" alt="avatar" />
        </div>

        <div class="info">
            <div class="name-status">
                <span class="name">{target.username}</span>
                {#if outcome != ""}
                    <span class="outcome" class:win={outcome === "W"} class:lose={outcome === "L"}>{outcome}</span>
                {/if}
            </div>

            <HealthProgress maxHealth={targetMaxHealth} health={targetHealth} />

            <div class="stats-line">
                <div class="hp">
                    <span class="hp-value">{hearts.toFixed(1)}</span>
                    <span class="hp-heart">♥</span>
                </div>
                <span class="distance">{distance.toFixed(1)}m</span>
                <div class="armor-inventory">
                    {#each armorItems as itemStack}
                        <div class="armor-slot">
                            <img class="armor-icon" src={itemTextureUrl(itemStack.identifier)} alt={itemStack.identifier} />
                            {#if hasEnchantment(itemStack.enchantments)}
                                <div class="enchantment-glow"></div>
                            {/if}
                        </div>
                    {/each}
                </div>
            </div>
        </div>
    </div>
{/if}

<style lang="scss">

    .targethud {
        display: flex;
        align-items: center;
        gap: 5px;
        width: 260px;
        padding: 6.5px;
        border-radius: 15px;
        background-color: var(--targethud-background-color, #000000aa);
        box-shadow: 2px 2px 30px #000000bf;
        backdrop-filter: blur(10px);
        -webkit-backdrop-filter: blur(10px);
    }

    .avatar {
        position: relative;
        height: 55px;
        width: 55px;
        flex-shrink: 0;
        image-rendering: pixelated;
        background-image: url("/img/steve.png");
        background-repeat: no-repeat;
        background-size: cover;
        border-radius: 5px;
        overflow: hidden;

        // Face is the 8x8 square at (8, 8) of a 64-wide skin, at whatever resolution the texture has.
        img {
            position: absolute;
            width: 800%;
            left: -100%;
            top: -100%;
        }
    }

    .info {
        display: flex;
        flex: 1;
        flex-direction: column;
        justify-content: center;
        gap: 3px;
        min-width: 0;
    }

    .name-status {
        display: flex;
        align-items: center;
        justify-content: space-between;
        width: 100%;
        font-size: 16px;
        font-weight: 500;
        color: #fff;
    }

    .name {
        flex: 1;
        overflow: hidden;
        text-overflow: ellipsis;
        white-space: nowrap;
    }

    .outcome {
        margin-left: 4px;
        font-size: 16px;
        font-weight: 700;

        &.win {
            color: #00ff00;
        }

        &.lose {
            color: #ff0000;
        }
    }

    .stats-line {
        display: flex;
        align-items: center;
        gap: 10px;
        font-size: 14px;
        color: #fff;
    }

    .hp {
        display: flex;
        align-items: center;
        gap: 3px;
    }

    .hp-heart {
        color: #ff3b3b;
    }

    .armor-inventory {
        display: flex;
        gap: 2px;
        margin-left: auto;
    }

    .armor-slot {
        position: relative;
        display: flex;
        align-items: center;
        justify-content: center;
        width: 20px;
        height: 20px;
        border-radius: 3px;
        background-color: #0f0f0f80;
    }

    .armor-icon {
        width: 16px;
        height: 16px;
        image-rendering: pixelated;
    }

    .enchantment-glow {
        position: absolute;
        top: 0;
        left: 0;
        width: 100%;
        height: 100%;
        background: radial-gradient(circle, #7030a0cc, #ff69b400 70%);
        mix-blend-mode: screen;
        pointer-events: none;
    }
</style>
