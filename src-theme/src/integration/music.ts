import {get, writable} from "svelte/store";
import {REST_BASE} from "./host";

const BASE = `${REST_BASE}/api/v1/client/music`;
const SESSION_KEY = "acault.music.session";

/**
 * The playback logic only runs inside the persistent `#/music` document (see MusicPlayerHost).
 * Every other document (the ClickGUI panel) drives it through REST commands instead of owning an audio element.
 */
export const isMusicHost = typeof window !== "undefined" && window.location.hash.startsWith("#/music");


export type Track = {
    id: number;
    name: string;
    artists: string;
    album: string;
    duration: number;
    fee: number;
};

export type LyricLine = {
    time: number;
    text: string;
    translation: string | null;
};

export type MusicState = {
    loggedIn: boolean;
    nickname: string | null;
    busy: boolean;
    error: string;
    tracks: Track[];
    queue: Track[];
    index: number;
    trackId: number;
    playing: boolean;
    position: number;
    duration: number;
    lyrics: LyricLine[];
    line: number;
    volume: number;
    showTranslation: boolean;
};

const initialState: MusicState = {
    loggedIn: false,
    nickname: null,
    busy: false,
    error: "",
    tracks: [],
    queue: [],
    index: -1,
    trackId: 0,
    playing: false,
    position: 0,
    duration: 0,
    lyrics: [],
    line: -1,
    volume: 0.6,
    showTranslation: true
};

export const music = writable<MusicState>(initialState);

let audio: HTMLAudioElement | null = null;
let ticker: number | null = null;
let lyricToken = 0;
let lastPublish = 0;
let lastSave = 0;
let restored = false;

function patch(changes: Partial<MusicState>) {
    music.update(state => ({...state, ...changes}));
}

function state(): MusicState {
    return get(music);
}

async function request<T>(path: string): Promise<T> {
    const response = await fetch(BASE + path);

    if (!response.ok) {
        const detail = await response.text().catch(() => "");
        throw new Error(`request failed (${response.status}) ${detail}`.trim());
    }

    return await response.json() as T;
}

function ensureAudio(): HTMLAudioElement {
    if (audio) {
        return audio;
    }

    audio = new Audio();
    audio.volume = state().volume;
    audio.preload = "auto";

    audio.addEventListener("ended", () => next());
    audio.addEventListener("play", () => {
        patch({playing: true});
        publishState(true);
    });
    audio.addEventListener("pause", () => {
        patch({playing: false});
        publishState(true);
    });
    audio.addEventListener("loadedmetadata", () => {
        patch({duration: Math.round((audio?.duration ?? 0) * 1000)});
    });

    return audio;
}

function startTicker() {
    if (ticker !== null) {
        return;
    }

    ticker = window.setInterval(() => {
        if (!audio) {
            return;
        }

        const position = Math.round(audio.currentTime * 1000);
        const lyrics = state().lyrics;
        const now = Date.now();

        patch({position, line: currentLine(lyrics, position)});
        publishState();

        if (now - lastSave > 1000) {
            lastSave = now;
            saveSession();
        }
    }, 100);
}

/**
 * The HUD lives in a different browser document, so it cannot see this store.
 * Publishing the current line keeps the HUD element in sync.
 */
function publishState(force = false) {
    if (!isMusicHost) {
        return;
    }

    const snapshot = state();
    const now = Date.now();

    if (!force && now - lastPublish < 200) {
        return;
    }

    lastPublish = now;

    const track = snapshot.index >= 0 && snapshot.index < snapshot.queue.length
        ? snapshot.queue[snapshot.index]
        : null;
    const line = snapshot.line >= 0 && snapshot.line < snapshot.lyrics.length
        ? snapshot.lyrics[snapshot.line]
        : null;
    const following = snapshot.line >= 0
        ? snapshot.lyrics.slice(snapshot.line + 1, snapshot.line + 3)
            .map(item => item.text)
            .filter(text => text.trim() !== "")
        : [];

    void fetch(BASE + "/state", {
        method: "POST",
        headers: {"Content-Type": "application/json"},
        body: JSON.stringify({
            title: track?.name ?? "",
            artists: track?.artists ?? "",
            trackId: track?.id ?? 0,
            line: line?.text ?? "",
            translation: line?.translation ?? "",
            following,
            playing: snapshot.playing,
            position: snapshot.position,
            duration: snapshot.duration,
            index: snapshot.index,
            queue: snapshot.queue,
            volume: snapshot.volume,
            showTranslation: snapshot.showTranslation
        })
    }).catch(() => undefined);
}

/**
 * Control mode: the ClickGUI panel has no audio element of its own, so every action is forwarded to the host.
 */
function command(action: string, payload: Record<string, unknown> = {}) {
    void fetch(BASE + "/command", {
        method: "POST",
        headers: {"Content-Type": "application/json"},
        body: JSON.stringify({action, ...payload})
    }).catch(() => undefined);
}

let controlTimer: number | null = null;
let lastLyricTrack = 0;

export function startControlSync() {
    if (isMusicHost || controlTimer !== null) {
        return;
    }

    void pullState();
    controlTimer = window.setInterval(() => void pullState(), 400);
}

export function stopControlSync() {
    if (controlTimer !== null) {
        window.clearInterval(controlTimer);
        controlTimer = null;
    }
}

async function pullState() {
    try {
        const snapshot = await request<{
            playing: boolean; position: number; duration: number; index: number;
            queue: Track[]; trackId: number; volume: number; showTranslation: boolean;
        }>("/state");

        const queue = Array.isArray(snapshot.queue) ? snapshot.queue : [];
        const index = typeof snapshot.index === "number" ? snapshot.index : -1;
        const trackId = snapshot.trackId ?? 0;
        const lyrics = trackId === lastLyricTrack ? state().lyrics : [];

        if (trackId > 0 && trackId !== lastLyricTrack) {
            lastLyricTrack = trackId;
            void loadLyrics(trackId);
        }

        patch({
            queue,
            index,
            trackId,
            playing: Boolean(snapshot.playing),
            position: snapshot.position ?? 0,
            duration: snapshot.duration ?? 0,
            volume: typeof snapshot.volume === "number" ? snapshot.volume : state().volume,
            showTranslation: Boolean(snapshot.showTranslation),
            lyrics,
            line: currentLine(lyrics, snapshot.position ?? 0)
        });
    } catch {
        // The host document may not be up yet; the next poll will retry.
    }
}

/**
 * Host mode: polls REST commands enqueued by the ClickGUI panel and executes them on the local audio element.
 */
export function startHostLoop() {
    if (!isMusicHost) {
        return;
    }

    window.setInterval(() => {
        void request<Record<string, unknown>[]>("/commands").then(commands => {
            commands.forEach(executeCommand);
        }).catch(() => undefined);
    }, 250);
}

function executeCommand(order: Record<string, unknown>) {
    const action = typeof order.action === "string" ? order.action : "";

    switch (action) {
        case "play":
            void playTrack(order.track as Track, order.queue as Track[] | undefined, Number(order.startAt ?? 0));
            break;
        case "toggle":
            toggle();
            break;
        case "next":
            next();
            break;
        case "previous":
            previous();
            break;
        case "stop":
            stop();
            break;
        case "seek":
            seek(Number(order.value ?? 0));
            break;
        case "volume":
            setVolume(Number(order.value ?? 0.6));
            break;
        case "translation":
            setShowTranslation(Boolean(order.value));
            break;
        default:
            break;
    }
}

function saveSession() {
    const snapshot = state();

    if (snapshot.queue.length === 0 || snapshot.index < 0) {
        return;
    }

    try {
        window.localStorage.setItem(SESSION_KEY, JSON.stringify({
            queue: snapshot.queue,
            index: snapshot.index,
            position: snapshot.position,
            volume: snapshot.volume,
            showTranslation: snapshot.showTranslation
        }));
    } catch {
        // Storage can be full or disabled; playback simply will not survive a reload.
    }
}

/**
 * The theme document is reloaded when a world (or sub-server) is joined, which kills the audio element.
 * Restoring the saved queue lets the player pick up where it left off instead of losing the song.
 */
export async function restoreSession() {
    if (!isMusicHost || restored) {
        return;
    }

    restored = true;

    let saved: { queue?: Track[]; index?: number; position?: number; volume?: number; showTranslation?: boolean } | null;

    try {
        const raw = window.localStorage.getItem(SESSION_KEY);
        saved = raw ? JSON.parse(raw) : null;
    } catch {
        saved = null;
    }

    if (!saved?.queue || saved.queue.length === 0) {
        return;
    }

    const index = Math.max(0, Math.min(saved.index ?? 0, saved.queue.length - 1));
    const track = saved.queue[index];

    patch({
        queue: saved.queue,
        index,
        duration: track.duration,
        volume: saved.volume ?? state().volume,
        showTranslation: saved.showTranslation ?? state().showTranslation
    });

    await playTrack(track, saved.queue, saved.position ?? 0);
}

/**
 * Captures the playback position before the document is torn down by a server transfer.
 */
export function flushSession() {
    saveSession();
}

function currentLine(lyrics: LyricLine[], position: number): number {
    if (lyrics.length === 0) {
        return -1;
    }

    let index = -1;

    for (let i = 0; i < lyrics.length; i++) {
        if (lyrics[i].time <= position) {
            index = i;
        } else {
            break;
        }
    }

    return index;
}

export async function refreshStatus() {
    try {
        const status = await request<{ loggedIn: boolean; nickname: string | null }>("/status");
        patch({loggedIn: status.loggedIn, nickname: status.nickname});
    } catch (error) {
        patch({error: String(error)});
    }
}

export async function createLoginQr(): Promise<{ key: string; url: string }> {
    const result = await request<{ key: string; url: string }>("/login/qr");
    return {key: result.key, url: result.url};
}

export async function pollLogin(qrKey: string): Promise<{ code: number; message: string }> {
    const result = await request<{ code: number; message: string; loggedIn: boolean; nickname: string | null }>(
        `/login/poll?key=${encodeURIComponent(qrKey)}`
    );

    if (result.loggedIn) {
        patch({loggedIn: true, nickname: result.nickname});
    }

    return {code: result.code, message: result.message ?? ""};
}

export async function logout() {
    await fetch(`${BASE}/logout`, {method: "POST"});
    stop();
    patch({loggedIn: false, nickname: null, tracks: [], queue: [], lyrics: [], index: -1});
}

export async function search(query: string, limit = 30) {
    if (query.trim().length === 0) {
        patch({tracks: []});
        return;
    }

    patch({busy: true, error: ""});

    try {
        const tracks = await request<Track[]>(`/search?query=${encodeURIComponent(query)}&limit=${limit}`);
        patch({tracks});
    } catch (error) {
        patch({error: String(error)});
    } finally {
        patch({busy: false});
    }
}

export async function playTrack(track: Track, queue?: Track[], startAt = 0) {
    if (!isMusicHost) {
        patch({busy: true, error: ""});
        command("play", {track, queue: queue ?? [track], startAt});
        return;
    }

    const player = ensureAudio();

    patch({busy: true, error: "", line: -1});

    try {
        const resolved = await request<{ url: string | null }>(`/url?id=${track.id}`);

        if (!resolved.url) {
            patch({error: "no stream available (VIP or region locked)"});
            return;
        }

        const previousQueue = state().queue;
        const nextQueue = queue ?? (previousQueue.some(item => item.id === track.id) ? previousQueue : [track]);

        if (!nextQueue.some(item => item.id === track.id)) {
            nextQueue.push(track);
        }

        const index = Math.max(0, nextQueue.findIndex(item => item.id === track.id));

        patch({queue: nextQueue, index, trackId: track.id, duration: track.duration, position: startAt, lyrics: []});

        player.src = resolved.url;

        if (startAt > 0) {
            player.currentTime = Math.min(startAt / 1000, Math.max(0, (track.duration - 1000) / 1000));
        }

        await player.play();

        startTicker();
        void loadLyrics(track.id);
        saveSession();
        publishState(true);
    } catch (error) {
        // Autoplay may be blocked right after a document reload: keep the track loaded so one click resumes it.
        patch({error: String(error)});
    } finally {
        patch({busy: false});
    }
}

export async function loadLyrics(trackId: number) {
    const token = ++lyricToken;

    try {
        const lyrics = await request<LyricLine[]>(`/lyric?id=${trackId}`);

        if (token === lyricToken) {
            patch({lyrics});
        }
    } catch {
        if (token === lyricToken) {
            patch({lyrics: []});
        }
    }
}

export function toggle() {
    if (!isMusicHost) {
        command("toggle");
        patch({playing: !state().playing});
        return;
    }

    const player = ensureAudio();

    if (!player.src) {
        return;
    }

    if (player.paused) {
        void player.play();
    } else {
        player.pause();
    }
}

export function stop() {
    if (!isMusicHost) {
        command("stop");
        patch({playing: false, position: 0, line: -1});
        return;
    }

    audio?.pause();

    if (audio) {
        audio.src = "";
    }

    if (ticker !== null) {
        window.clearInterval(ticker);
        ticker = null;
    }

    patch({playing: false, position: 0, line: -1});

    try {
        window.localStorage.removeItem(SESSION_KEY);
    } catch {
        // Ignore storage failures.
    }

    publishState(true);
}

export function next() {
    if (!isMusicHost) {
        command("next");
        return;
    }

    const snapshot = state();
    const nextIndex = snapshot.index + 1;

    if (nextIndex >= snapshot.queue.length) {
        stop();
        return;
    }

    void playTrack(snapshot.queue[nextIndex], snapshot.queue);
}

export function previous() {
    if (!isMusicHost) {
        command("previous");
        return;
    }

    const snapshot = state();

    if (snapshot.index <= 0) {
        seek(0);
        return;
    }

    void playTrack(snapshot.queue[snapshot.index - 1], snapshot.queue);
}

export function seek(position: number) {
    if (!isMusicHost) {
        command("seek", {value: Math.max(0, position)});
        patch({position: Math.max(0, position)});
        return;
    }

    if (!audio) {
        return;
    }

    audio.currentTime = Math.max(0, position) / 1000;
    patch({position: Math.max(0, position)});
}

export function setVolume(volume: number) {
    const clamped = Math.min(1, Math.max(0, volume));

    if (!isMusicHost) {
        command("volume", {value: clamped});
        patch({volume: clamped});
        return;
    }

    if (audio) {
        audio.volume = clamped;
    }

    patch({volume: clamped});
    publishState(true);
}

export function setShowTranslation(value: boolean) {
    if (!isMusicHost) {
        command("translation", {value});
    }

    patch({showTranslation: value});
    publishState(true);
}

export function currentTrack(): Track | null {
    const snapshot = state();
    return snapshot.index >= 0 && snapshot.index < snapshot.queue.length ? snapshot.queue[snapshot.index] : null;
}

if (typeof window !== "undefined") {
    window.addEventListener("pagehide", saveSession);
    window.addEventListener("beforeunload", saveSession);
}
