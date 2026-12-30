/// <reference types="vite/client" />

interface ImportMetaEnv {
  readonly VITE_IMAGERY_MODE?: string;
  readonly VITE_IMAGERY_URL_TEMPLATE?: string;
  readonly VITE_TERRAIN_URL?: string;
}

interface ImportMeta {
  readonly env: ImportMetaEnv;
}
