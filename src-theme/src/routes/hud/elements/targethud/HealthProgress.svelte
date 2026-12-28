<script lang="ts">
    export let maxHealth: number;
    export let health: number;

    const DAMAGE_DELAY = 500;

    let width = 0;
    let delayedWidth = 0;
    let damageTimeout: number | undefined;

    function update() {
        const next = Math.max(0, Math.min(100, Math.ceil(health / maxHealth * 100)));

        if (next < delayedWidth) {
            // Damage: the ghost bar keeps the old value for a moment, then catches up.
            width = next;
            clearTimeout(damageTimeout);
            damageTimeout = setTimeout(() => delayedWidth = next, DAMAGE_DELAY);
        } else {
            width = next;
            delayedWidth = next;
        }
    }

    $: if (maxHealth > 0) {
        health;
        maxHealth;
        update();
    }
</script>

<div class="health-progress">
    <div class="delayed-thumb" style="width: {delayedWidth}%;"></div>
    <div class="thumb" style="width: {width}%;"></div>
</div>

<style lang="scss">

    .health-progress {
        position: relative;
        width: 100%;
        height: 10px;
        border-radius: 10px;
        background-color: var(--targethud-health-bar-background-color, #000f1999);
        overflow: hidden;
    }

    .thumb,
    .delayed-thumb {
        position: absolute;
        top: 0;
        left: 0;
        height: 100%;
        border-radius: 10px;
    }

    .delayed-thumb {
        background-color: var(--targethud-health-bar-delayed-color, #ff3b3bb9);
        transition: width 0.1s ease-out;
    }

    .thumb {
        background-color: var(--targethud-health-bar-color, #ff3b3bb0);
        transition: width 0.2s ease-in-out;
    }
</style>
