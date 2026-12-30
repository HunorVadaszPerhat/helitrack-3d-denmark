/// <reference types="vite/client" />

interface ImportMetaEnv {
  readonly VITE_IMAGERY_MODE?: string;
  readonly VITE_IMAGERY_URL_TEMPLATE?: string;
}

interface ImportMeta {
  readonly env: ImportMetaEnv;
}
