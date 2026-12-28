import {defineConfig} from 'vite'
import {svelte} from '@sveltejs/vite-plugin-svelte'

// https://vitejs.dev/config/
export default defineConfig({
    plugins: [svelte()],
    base: "",
    // The project lives inside a cloud-synced folder, which occasionally keeps a handle open on dist/assets.
    // Emptying the output folder then fails with EPERM; hashed file names make stale assets harmless.
    build: {
        emptyOutDir: false
    },
    css: {
        preprocessorOptions: {
            scss: {
                api: "modern"
            }
        }
    }
})
