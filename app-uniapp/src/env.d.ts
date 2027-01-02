/// <reference types="vite/client" />

declare module '*.vue' {
  import type { DefineComponent } from 'vue'
  const component: DefineComponent<object, object, unknown>
  export default component
}

declare module 'json-bigint' {
  interface JsonBigOptions {
    storeAsString?: boolean
    alwaysParseAsBig?: boolean
    useNativeBigInt?: boolean
    protoAction?: 'error' | 'ignore' | 'preserve'
    constructorAction?: 'error' | 'ignore' | 'preserve'
  }
  interface JsonBigParser {
    parse(text: string): unknown
  }
  function JSONBig(options?: JsonBigOptions): JsonBigParser
  export default JSONBig
}

interface ImportMetaEnv {
  readonly VITE_API_BASE_URL?: string
}

interface ImportMeta {
  readonly env: ImportMetaEnv
}
