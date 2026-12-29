// Between opencode, which speaks the usual chat API, and the engine on the phone, which reads and writes numbers.
// The engine is another program on this phone. One line each way:
//   > ENGINE1 secret                          < HELLO {"model": ..., "context": ...}
//   > GEN most shared t=1 p=0.95 k=20 id ... < READ done total | WORDS id id ... | DONE stop|length|loop|stopped {...} | FAIL why
//   > STOP
//   > WAKE                                      < LOAD seconds usual
//   > REST seconds                              the engine may leave after so long
//   > ROOM mib                                  it shall leave this much of the phone's memory to other apps
// The engine takes most of the phone's memory and leaves when nobody has asked for a while. It loads again when a question comes,
// and WAKE says that one is about to. REST says that the user has gone to another app, which needs that memory.
// `shared` tokens at the start are the same for every chat, so the engine keeps its state after them. t, p, k, m and a say how it
// draws the words: temperature, top-p, top-k, min-p and presence penalty.
//
// An engine may also say in its HELLO that it speaks the chat API itself, as {"chat": address, "key": ...}. Then these lines are
// only about when it runs, and chats go to that address, see plain.ts:
//   > HOLD model                                < LOAD seconds usual, then READY | FAIL why
//   > FREE                                      the question is answered
import { connect, type Socket } from "node:net"
import { Parser } from "./parse"
import { plain } from "./plain"
import { json, render, type Effort, type Message, type Tool } from "./template"
import type { Tokenizer } from "./tokenizer"

export type Status = {
  engine: "off" | "ready"
  state: "idle" | "loading" | "reading" | "writing" // While it loads, read and total are the seconds so far and those it usually takes.
  model?: string
  context?: number
  read?: number
  total?: number
  kept?: number // Of `total`, what the engine still knew and need not read.
  words?: number
  rate?: number
  why?: string
}
type Reply = { load: (seconds: number, usual: number) => void; read: (done: number, total: number) => void; words: (ids: number[]) => void }

class Engine {
  private socket: Socket | undefined
  private lines: ((line: string | undefined) => void) | undefined
  private rest = ""
  hello: { model?: string; context?: number; chat?: string; key?: string } | undefined
  constructor(private readonly host: string, private readonly port: number, private readonly secret: string) {}

  // Whoever asks while it opens waits for the same connection. Two at once would each throw the other's answer away.
  private opening: Promise<void> | undefined
  open() {
    if (this.socket) return Promise.resolve()
    return (this.opening ??= this.connect().finally(() => { this.opening = undefined }))
  }
  private async connect() {
    this.rest = ""
    await new Promise<void>((ok, bad) => {
      const s = connect({ host: this.host, port: this.port, timeout: 4000 })
      const fail = (e?: Error) => { s.destroy(); if (this.socket === s) { this.socket = undefined; this.hello = undefined; this.lines?.(undefined) } bad(e ?? new Error("The engine closed the connection")) }
      s.setEncoding("latin1").on("error", fail).on("close", () => fail()).on("timeout", () => { if (!this.hello) fail(new Error("The engine does not answer")) })
      s.on("data", (d: string | Buffer) => {
        const all = (this.rest + d).split("\n"); this.rest = all.pop()!
        for (const line of all) {
          if (line.startsWith("HELLO ")) { this.hello = JSON.parse(line.slice(6)); this.socket = s; s.setTimeout(0); ok() }
          else this.lines?.(line)
        }
      })
      s.write(`ENGINE1 ${this.secret}\n`)
    })
  }
  stop() { this.socket?.write("STOP\n") }
  async wake(model: string) { await this.open(); this.socket?.write(`WAKE ${model}`.trimEnd() + "\n") }
  async tell(line: string) { await this.open(); this.socket?.write(line + "\n") }
  /** Have it loaded, and keep it so until `FREE`. */
  async hold(model: string, load: Reply["load"], signal: AbortSignal) {
    await this.open()
    return new Promise<void>((ok, bad) => {
      const end = () => { this.lines = undefined; signal.removeEventListener("abort", gone) }
      const gone = () => { end(); bad(new Error("Stopped")) }
      signal.addEventListener("abort", gone)
      this.lines = (line) => {
        if (line === undefined) { end(); bad(new Error("The engine stopped")); return }
        const [what, ...rest] = line.split(" ")
        if (what === "LOAD") load(Number(rest[0]), Number(rest[1]))
        else if (what === "READY") { end(); ok() }
        else if (what === "FAIL") { end(); bad(new Error(rest.join(" "))) }
      }
      if (signal.aborted) gone(); else this.socket!.write(`HOLD ${model}\n`)
    })
  }
  async run(ids: number[], shared: number, most: number, taste: string, reply: Reply) {
    await this.open()
    return new Promise<{ reason: string; [k: string]: unknown }>((ok, bad) => {
      const end = () => { this.lines = undefined }
      this.lines = (line) => {
        if (line === undefined) { end(); bad(new Error("The engine stopped")); return }
        const [what, ...rest] = line.split(" ")
        if (what === "LOAD") reply.load(Number(rest[0]), Number(rest[1]))
        else if (what === "READ") reply.read(Number(rest[0]), Number(rest[1]))
        else if (what === "WORDS") reply.words(rest.map(Number))
        else if (what === "DONE") { end(); ok({ reason: rest[0]!, ...JSON.parse(rest.slice(1).join(" ") || "{}") }) }
        else if (what === "FAIL") { end(); bad(new Error(rest.join(" "))) }
      }
      this.socket!.write(`GEN ${most} ${shared} ${taste} ${ids.join(" ")}\n`)
    })
  }
}

const name = (v: unknown) => (typeof v === "string" && /^[\w.-]+$/.test(v) ? v : "")
const EFFORT = new Set(["off", "low", "high", "xhigh"])

// How the words are drawn, if whoever asks does not say. These are the values of the model's makers for a reply with thinking and
// without. For the latter they also name a presence penalty of 1.5, which is left out: code has to repeat its names.
export const taste = (body: any, thinks: boolean) => {
  const n = (v: unknown, otherwise: number) => (typeof v === "number" && Number.isFinite(v) ? v : otherwise)
  const some = { t: n(body.temperature, thinks ? 1 : 0.7), p: n(body.top_p, thinks ? 0.95 : 0.8), k: n(body.top_k, 20), m: n(body.min_p, 0), a: n(body.presence_penalty, 0) }
  return Object.entries(some).filter(([k, v]) => v || k === "t").map(([k, v]) => `${k}=${Number(v.toFixed(4))}`).join(" ")
}

type At = { host: string; port: number; secret: string }
/** The model that has an engine of its own, see run/Dimensity.kt. */
const BIG = "qwen4"
/** `big` is a second engine, for that model only. `first` says that it also answers for names that nobody here knows. */
export function gateway(options: { tokenizer: () => Tokenizer; port: number; secret: string; engine: At; big?: At & { first?: boolean } }) {
  const main = new Engine(options.engine.host, options.engine.port, options.engine.secret)
  const big = options.big && new Engine(options.big.host, options.big.port, options.big.secret), engines = big ? [main, big] : [main]
  const of = (model: string) => (big && (model === BIG || (options.big!.first && !/^(qwen3|lfm)/.test(model))) ? big : main)
  let seconds = 600 // How long an engine may stay without a question, as the app last said.
  /** Have the one for this model answer. The phone has no room for both, so the other one leaves soon. */
  const turn = async (model: string) => {
    const engine = of(model), other = engines.find((e) => e !== engine)
    if (other?.hello) { await other.tell("REST 1").catch(() => {}); await engine.tell(`REST ${seconds}`) }
    return engine
  }
  let status: Status = { engine: "off", state: "idle" }
  // Whoever watches gets the state, and the arguments of a tool while the model writes them: opencode reports those only once
  // they are complete, which for a long file is late.
  const watchers = new Set<(o: object) => void>()
  const show = (o: object) => { for (const w of watchers) w(o) }
  const tell = (s: Partial<Status>) => { status = { ...status, ...s }; show({ type: "status", ...status }) }
  const look = async () => {
    if (status.state !== "idle") return
    const all = await Promise.allSettled(engines.map((e) => e.open()))
    const engine = (options.big?.first && big?.hello ? big : undefined) ?? engines.find((e) => e.hello)
    if (engine) tell({ engine: "ready", model: engine.hello?.model, context: engine.hello?.context, why: undefined })
    else tell({ engine: "off", why: (all[0] as PromiseRejectedResult).reason?.message })
  }
  const timer = setInterval(() => { if (engines.some((e) => !e.hello) || status.engine === "off") void look() }, 3000)
  void look()

  // What the model wrote, as its own numbers. Written again from the text they could differ, and then the engine would have to
  // read the whole chat anew.
  const own = new Map<string, readonly number[]>()
  const key = (m: { content?: string; calls?: string[] }) => (m.calls?.length ? m.calls.join() : (m.content ?? "").trim())
  const remember = (k: string, ids: readonly number[]) => { if (!k) return; own.delete(k); own.set(k, ids); if (own.size > 400) own.delete(own.keys().next().value!) }
  const written = (m: Message) => own.get(key({ content: typeof m.content === "string" ? m.content : "", calls: (m.tool_calls ?? []).flatMap((c) => c.id ?? []) }))

  // One line for each answer, which the app keeps in a file: only numbers, nothing of the chat.
  const note = (n: { model?: string; chat?: number; kept?: number; wrote?: number; readMs?: number; writeMs?: number; loadMs?: number; end?: string }) => console.log(`TURN ${JSON.stringify(n, (_, v) => (typeof v === "number" ? Math.round(v) : v))}`)

  let last: Promise<unknown> = Promise.resolve()
  const inTurn = <T>(run: () => Promise<T>) => { const next = last.then(run, run); last = next.catch(() => {}); return next }

  const chat = async (body: any, signal: AbortSignal, send: (delta: any, finish?: string, usage?: any) => void) => {
    const tools: Tool[] = body.tools ?? []
    const effort: Effort = EFFORT.has(body.reasoning_effort) ? body.reasoning_effort : "off"
    const engine = await turn(name(body.model))
    await engine.open()
    const asked = performance.now()
    if (engine.hello?.chat) {
      try {
        await engine.hold(name(body.model), (read, total) => tell({ state: "loading", read, total, words: 0, rate: undefined }), signal)
        const loadMs = performance.now() - asked
        tell({ state: "reading", read: 0, total: 0, kept: 0, words: 0, rate: undefined })
        const n = await plain({ chat: engine.hello.chat, key: engine.hello.key }, body, effort !== "off", signal, send, {
          read: (read, total, kept) => tell({ state: "reading", read, total, kept }),
          words: (words, rate) => tell({ state: "writing", words, rate: words > 8 ? rate : status.rate }),
          call: (id, name) => show({ type: "call", id, name }), part: (id, text) => show({ type: "arguments", id, text }),
        })
        note({ model: name(body.model), ...n, loadMs })
      } finally { await engine.tell("FREE").catch(() => {}); tell({ state: "idle", read: undefined, total: undefined, kept: undefined }) }
      return
    }
    const t = options.tokenizer()
    const { ids, shared } = render(t, body.messages, tools, effort, written)
    const context = engine.hello?.context ?? 16384
    const most = Math.min(body.max_completion_tokens ?? body.max_tokens ?? 4096, context - ids.length)
    if (most < 16) throw Object.assign(new Error(`This chat holds ${ids.length} tokens and the model has room for ${context}. Compact it or start a new thread.`), { status: 400, code: "context_length_exceeded" })
    const parser = new Parser(t, tools, effort !== "off")
    const all: number[] = [], callIds: string[] = []
    let said = "", first = 0, kept: number | undefined // The engine first says how much it still knows.
    const stop = () => engine.stop()
    signal.addEventListener("abort", stop)
    const pass = (pieces: ReturnType<Parser["add"]>) => {
      for (const p of pieces) {
        if (p.type === "thinking") send({ reasoning_content: p.text })
        else if (p.type === "text") { said += p.text; send({ content: p.text }) }
        else if (p.type === "call") { callIds.push(p.id); show({ type: "call", id: p.id, name: p.name }); send({ tool_calls: [{ index: p.index, id: p.id, type: "function", function: { name: p.name, arguments: "" } }] }) }
        else { show({ type: "arguments", id: callIds[p.index], text: p.text }); send({ tool_calls: [{ index: p.index, function: { arguments: p.text } }] }) }
      }
    }
    try {
      tell({ state: "reading", read: 0, total: ids.length, kept: 0, words: 0, rate: undefined })
      const done = await engine.run(ids, shared, most, taste(body, effort !== "off"), {
        load: (read, total) => tell({ state: "loading", read, total }),
        read: (read, total) => tell({ state: "reading", read, total, kept: (kept ??= read) }),
        words: (more) => {
          first ||= performance.now()
          all.push(...more); pass(parser.add(more))
          const s = (performance.now() - first) / 1000
          tell({ state: "writing", words: all.length, rate: s > 0.3 ? all.length / s : status.rate })
        },
      })
      pass(parser.end(done.reason === "loop"))
      note({ model: name(body.model), chat: ids.length, kept: Number(done.kept ?? kept ?? 0), wrote: all.length, readMs: (first || performance.now()) - asked, writeMs: first ? performance.now() - first : 0, end: done.reason })
      while (all.at(-1) === 248046 || all.at(-1) === 248044) all.pop()
      const thinking = effort === "off" ? [248068, 248069] : [248068]
      if (done.reason === "stop") remember(key({ content: said, calls: callIds }), [...thinking, ...all])
      send({}, parser.calls ? "tool_calls" : done.reason === "length" || done.reason === "loop" ? "length" : "stop", {
        prompt_tokens: ids.length, completion_tokens: all.length, total_tokens: ids.length + all.length,
        prompt_tokens_details: { cached_tokens: Number(done.kept ?? 0) },
      })
    } finally {
      signal.removeEventListener("abort", stop)
      tell({ state: "idle", read: undefined, total: undefined, kept: undefined })
    }
  }

  // Other apps on this phone may use the model too, if the user says so: at a port that stays the same, with a key of its own, and
  // only the chat API. What the app itself asks for, such as to unload the model, is not theirs to say.
  let open: ReturnType<typeof Bun.serve> | undefined
  const share = async (port: number, key: string) => {
    await open?.stop(true); open = undefined
    if (port) open = Bun.serve({ port, hostname: "127.0.0.1", idleTimeout: 0, fetch: (request) => answer(request, key, false) })
  }

  const answer = async (request: Request, secret: string, own: boolean): Promise<Response> => {
    if (request.headers.get("authorization") !== `Bearer ${secret}`) return Response.json({ error: { message: "Wrong or missing key", type: "invalid_request_error", code: "invalid_api_key" } }, { status: 401 })
    const { pathname } = new URL(request.url)
    if (!own && !pathname.startsWith("/v1/")) return Response.json({ error: { message: "There is only /v1/models and /v1/chat/completions", type: "invalid_request_error", code: null } }, { status: 404 })
    if (pathname === "/share" && request.method === "POST") {
      const { port, key }: any = await request.json()
      if (port && !(Number.isInteger(port) && port > 1023 && port < 65536 && typeof key === "string" && key.length >= 16)) return Response.json({ error: { message: "It needs a port and a key of 16 characters or more" } }, { status: 400 })
      try { await share(port, key) } catch (e: any) { return Response.json({ error: { message: `Port ${port} is taken by another app` } }, { status: 409 }) }
      return new Response(null, { status: 204 })
    }
    const encoder = new TextEncoder()
    const events = (start: (say: (o: unknown) => void, end: () => void) => void, stop?: () => void) =>
      new Response(new ReadableStream({ start: (c) => { let open = true; start((o) => { if (open) try { c.enqueue(encoder.encode(`data: ${typeof o === "string" ? o : JSON.stringify(o)}\n\n`)) } catch { open = false } }, () => { if (open) { open = false; try { c.close() } catch {} } }) }, cancel: stop }), { headers: { "content-type": "text/event-stream", "cache-control": "no-store" } })
    if (pathname === "/status") return Response.json(status)
    if (pathname === "/status/stream") { let w: (o: object) => void; return events((say) => { w = say; watchers.add(w); w({ type: "status", ...status }) }, () => watchers.delete(w)) }
    if (pathname === "/wake") { const model = name(new URL(request.url).searchParams.get("model")); await turn(model).then((e) => e.wake(model)).catch(() => {}); return new Response(null, { status: 204 }) }
    if (pathname === "/rest") {
      const said = new URL(request.url).searchParams, lines = (["room", "seconds"] as const).flatMap((k) => (/^\d+$/.test(said.get(k) ?? "") ? `${k === "room" ? "ROOM" : "REST"} ${said.get(k)}` : []))
      if (said.get("seconds")) seconds = Number(said.get("seconds")) || seconds
      if (lines.length) await Promise.allSettled(engines.filter((e) => e.hello || e === main).map((e) => e.tell(lines.join("\n"))))
      return new Response(null, { status: 204 })
    }
    if (pathname === "/v1/models") return Response.json({ object: "list", data: engines.filter((e) => e.hello || e === main).map((e) => ({ id: e.hello?.model ?? "none", object: "model" })) })
    if (pathname !== "/v1/chat/completions" || request.method !== "POST") return new Response("Not here", { status: 404 })
    const body: any = await request.json()
    const id = `chatcmpl-${crypto.randomUUID()}`, created = Math.floor(Date.now() / 1000), model = body.model
    const gone = new AbortController()
    request.signal.addEventListener("abort", () => gone.abort())
    const failed = (e: any) => ({ error: { message: e?.message ?? String(e), type: e?.code ?? "engine_error", code: e?.code ?? null } })
    if (!body.stream) {
      const message: any = { role: "assistant", content: "" }; let finish = "stop", usage: any
      try {
        await inTurn(() => chat(body, gone.signal, (d, f, u) => {
          if (d.content) message.content += d.content
          if (d.reasoning_content) message.reasoning_content = (message.reasoning_content ?? "") + d.reasoning_content
          for (const c of d.tool_calls ?? []) { message.tool_calls ??= []; if (c.id) message.tool_calls[c.index] = { id: c.id, type: "function", function: { ...c.function } }; else message.tool_calls[c.index].function.arguments += c.function.arguments }
          if (f) { finish = f; usage = u }
        }))
      } catch (e: any) { return Response.json(failed(e), { status: e?.status ?? 503 }) }
      return Response.json({ id, object: "chat.completion", created, model, choices: [{ index: 0, message, finish_reason: finish }], usage })
    }
    return events((say, end) => {
      const chunk = (delta: any, finish?: string, usage?: any) => say({ id, object: "chat.completion.chunk", created, model, choices: [{ index: 0, delta, finish_reason: finish ?? null }], ...(usage ? { usage } : {}) })
      chunk({ role: "assistant", content: "" })
      // opencode gives up on a reply that is silent for some minutes, and to load the model and read a long chat can take that long.
      const alive = setInterval(() => chunk({}), 15_000), over = () => { clearInterval(alive); end() }
      inTurn(async () => { if (!gone.signal.aborted) await chat(body, gone.signal, chunk) }).then(() => { say("[DONE]"); over() }, (e) => { say(failed(e)); over() })
    }, () => gone.abort())
  }
  const server = Bun.serve({ port: options.port, hostname: "127.0.0.1", idleTimeout: 0, fetch: (request) => answer(request, options.secret, true) })
  return { port: server.port, stop: () => { clearInterval(timer); for (const e of engines) e.stop(); void open?.stop(true); void server.stop(true) } }
}
