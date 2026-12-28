// Build the app's server for Android (or for this machine with TARGET=host).
//   bun build.ts arm64|x64|host
import path from "node:path"
import type { BunPlugin } from "bun"

const here = import.meta.dirname
const oc = path.resolve(here, "../ref/opencode")
const { discoverPluginRuntimeSpecifiers, pluginRuntimeLoaderCode } = await import(`${oc}/packages/plugin/src/runtime-modules`)
const { bundledModelsSnapshot, modelsSnapshotPlugin } = await import(`${oc}/packages/core/script/models-snapshot`)
const arch = (process.argv[2] ?? "host") as "arm64" | "x64" | "host" | "musl"
const version = (await Bun.file(`${oc}/packages/cli/package.json`).json()).version

const entries = discoverPluginRuntimeSpecifiers()
const modules = [
  "export const resolveHostPackageRoots = () => []",
  "const modules = {",
  ...[...entries.keys()].map((s: string) => `  ${JSON.stringify(s)}: ${pluginRuntimeLoaderCode(s, entries)},`),
  "}",
  "export const loadRuntimeModules = () => modules",
].join("\n")

// What opencode ships as native code has no build for Android. Each of these modules says how the server does without it.
const without: BunPlugin = {
  name: "palmwright",
  setup(build) {
    const say = (filter: RegExp, contents: string) => build.onLoad({ filter }, () => ({ loader: "ts", contents }))
    say(/persistent-pty[/\\]pty-binding\.ts$/, "export default undefined")
    say(/ripgrep[/\\]bundled\.ts$/, "export default undefined")
    say(/filesystem[/\\]watcher-binding\.ts$/, "export default () => { throw new Error('no native watcher') }")
    say(/machine[/\\]iroh-binding\.ts$/, "export default async () => undefined")
    say(/plugin[/\\]src[/\\]runtime-modules\.ts$/, modules)
    say(/cli[/\\]src[/\\]app-assets\.ts$/, "import { Effect } from 'effect'\nexport const load = () => Effect.succeed({ files: { 'index.html': '' }, brotli: undefined, immutable: false })")
    say(/[/\\]internal[/\\]httpApi(?:Scalar|Swagger)\.js$/, "export const css = ''; export const javascript = ''")
    say(/platform-node-shared[/\\]dist[/\\]NodeWS\.js$/, 'export { createWebSocketStream, extension, Receiver, Sender, subprotocol, WebSocket, WebSocketServer } from "ws"')
  },
}

const outfile = path.resolve(here, `../build/server/${arch}/opencode`)
const bun = { arm64: "bun-linux-aarch64-android", x64: "bun-linux-x64-android-baseline", host: "", musl: "bun-linux-x64-musl-baseline" }[arch]
const result = await Bun.build({
  entrypoints: [`${here}/main.ts`],
  tsconfig: `${oc}/packages/cli/tsconfig.json`,
  plugins: [without, modelsSnapshotPlugin(await bundledModelsSnapshot())],
  external: ["node-gyp"],
  format: "esm",
  minify: true,
  bytecode: true,
  splitting: true,
  compile: {
    autoloadBunfig: false,
    autoloadDotenv: false,
    autoloadTsconfig: true,
    autoloadPackageJson: true,
    ...(bun ? { executablePath: path.resolve(here, `../build/bun/${bun}/bun`) } : {}),
    outfile,
    execArgv: ["--smol", `--user-agent=opencode/latest/${version}/palmwright`, "--no-warnings", "--"],
  } as never,
  define: {
    OPENCODE_VERSION: `'${version}'`,
    OPENCODE_CLI_NAME: "'opencode'",
    OPENCODE_CHANNEL: "'latest'",
    OPENCODE_ARTIFACT: "'cli'",
    OPENCODE_LIBC: "'musl'",
    FFF_LIBC: "'musl'",
  },
})
if (!result.success) {
  for (const log of result.logs) console.error(log)
  process.exit(1)
}
console.log(outfile, (Bun.file(outfile).size / 2 ** 20).toFixed(1), "MiB")
