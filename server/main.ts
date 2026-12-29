// The app's server: opencode's own server process without the terminal interface, and the way from it to the engine.
import { NodeRuntime } from "@effect/platform-node"
import { Effect } from "effect"
import { ServerProcess } from "../ref/opencode/packages/cli/src/server-process"
import { gateway } from "./gateway"
import { Tokenizer } from "./tokenizer"

const env = process.env
const take = (name: string) => { const v = env[name]; delete env[name]; return v }
const secret = env.OPENCODE_PASSWORD ?? "", words = take("PALMWRIGHT_WORDS"), port = take("PALMWRIGHT_GATEWAY_PORT"), engine = take("PALMWRIGHT_ENGINE") ?? "127.0.0.1:4190", key = take("PALMWRIGHT_ENGINE_SECRET") ?? "", [big, bigKey] = (take("PALMWRIGHT_BIG") ?? "").split(" "), first = take("PALMWRIGHT_BIG_FIRST") === "1"
if (port && words) {
  env.PALMWRIGHT_GATEWAY = `http://127.0.0.1:${port}/v1` // for opencode's settings
  let t: Tokenizer | undefined
  const place = (address: string, secret: string) => { const [host, at] = address.split(":"); return { host: host!, port: Number(at), secret } }
  gateway({ tokenizer: () => (t ??= new Tokenizer(words)), port: Number(port), secret, engine: place(engine, key), ...(big ? { big: { ...place(big, bigKey!), first } } : {}) })
}
// The app holds the other end of this pipe. It closes when the app wants the server to end, or is gone itself.
process.stdin.on("end", () => process.exit(0)).on("close", () => process.exit(0)).resume()

NodeRuntime.runMain(Effect.scoped(ServerProcess.run({ mode: "default", hostname: "127.0.0.1", port: Number(take("PALMWRIGHT_PORT") ?? 4096) })) as Effect.Effect<void>)
