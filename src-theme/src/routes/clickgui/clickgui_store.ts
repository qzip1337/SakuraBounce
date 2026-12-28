import {type Writable, writable} from "svelte/store";

export interface TDescription {
    description: string;
    anchor: "left" | "right",
    x: number;
    y: number;
}

export const os: Writable<string | null> = writable<string | null>(null);

export const description: Writable<TDescription | null> = writable(null);

export const maxPanelZIndex: Writable<number> = writable(0);

export const highlightModuleName: Writable<string | null> = writable(null);

export const scaleFactor: Writable<number> = writable(2);

export const showGrid: Writable<boolean> = writable(false);

export const snappingEnabled: Writable<boolean> = writable(true);

export const gridSize: Writable<number> = writable(10);

export const darken = writable(true);

/** Set to 0 (ClickGUI) or 1 (HUD Editor) to make TabbedClickGui switch its active tab. */
export const clickGuiTabRequest: Writable<number | null> = writable(null);
