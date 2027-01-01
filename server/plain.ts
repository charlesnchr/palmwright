// The way to an engine that speaks the chat API itself: llama.cpp's server, see run/Llama.kt. It has the
// model's own chat format, so this only passes things on, says how far it is, and ends a reply that goes round in circles.
import { CUT } from "./parse"
import { once } from "./template"

/** Whether a text ends in a circle: the same 4 times or more, over 600 letters at least. Short pieces, as in a table, need 2,000. */
export function circles(s: string): boolean {
  const over = (each: number, all: number) => s.length >= all && s.slice(-(all - each)) === s.slice(-all, -each)
  for (let each = 1; each <= 1200; ++each) if (over(each, Math.max(4 * each, 600))) return each >= 40 || over(each, 2000)
  return false
}

/** What is missing behind the first part of a JSON text to make it whole, with `say` at the end of the text it broke off in. */
export function ending(s: string, say = ""): string {
  const open: string[] = []
  let inside = false, escape = false, hex = 0 // Letters of a \u that are still to come.
  for (const c of s) {
    if (escape) { escape = false; hex = c === "u" ? 4 : 0; continue }
    if (hex) { --hex; continue }
    if (inside) { if (c === "\\") escape = true; else if (c === '"') inside = false }
    else if (c === '"') inside = true
    else if (c === "{" || c === "[") open.push(c === "{" ? "}" : "]")
    else if (c === "}" || c === "]") open.pop()
  }
  if (!s.trim()) return "{}"
  const last = s.trimEnd().at(-1)
  return (escape ? "n" : "0".repeat(hex)) + (inside ? JSON.stringify(say).slice(1, -1) + '"' : last === ":" ? JSON.stringify(say) : "") + open.reverse().join("")
}

/** Messages with every circle in them once. Twenty copies of a line ask for one more. */
const tidy = (m: any) => {
  const all = (v: any): any => (typeof v === "string" ? once(v) : v)
  if (m.role !== "assistant") return m
  return { ...m, content: all(m.content), ...(m.reasoning_content ? { reasoning_content: all(m.reasoning_content) } : {}), ...(m.tool_calls ? { tool_calls: m.tool_calls.map((c: any) => {
    try { return { ...c, function: { ...c.function, arguments: JSON.stringify(Object.fromEntries(Object.entries(JSON.parse(c.function.arguments || "{}")).map(([k, v]) => [k, all(v)]))) } } } catch { return { ...c, function: { ...c.function, arguments: "{}" } } }
  }) } : {}) }
}

export type Watch = { read: (done: number, total: number, kept: number) => void; words: (count: number, rate?: number) => void; call: (id: string, name: string) => void; part: (id: string, text: string) => void }

export async function plain(to: { chat: string; key?: string }, body: any, thinks: boolean, signal: AbortSignal, send: (delta: any, finish?: string, usage?: any) => void, watch: Watch) {
  const { reasoning_effort, stream, stream_options, messages, ...rest } = body
  const own = new AbortController(), stop = () => own.abort()
  signal.addEventListener("abort", stop)
  if (signal.aborted) own.abort()
  const calls: { id: string; text: string }[] = []
  let kind = "", tail = "", looked = 0, words = 0, finish = "", usage: any, times: any, loop = false
  const grown = (what: string, text: string) => {
    if (what !== kind) { kind = what; tail = ""; looked = 0 }
    tail += text; looked += text.length
    if (tail.length > 12_000) tail = tail.slice(-6000)
    if (looked >= 200) { looked = 0; loop = circles(tail) }
  }
  try {
    const r = await fetch(`${to.chat}/chat/completions`, { method: "POST", signal: own.signal, headers: { "content-type": "application/json", ...(to.key ? { authorization: `Bearer ${to.key}` } : {}) },
      body: JSON.stringify({ ...rest, messages: messages.map(tidy), stream: true, stream_options: { include_usage: true }, return_progress: true, timings_per_token: true, chat_template_kwargs: { enable_thinking: thinks, preserve_thinking: true } }) }) // LFM3's format needs the second to leave earlier answers as they were. Qwen3.5 has a format of ours, see Llama.kt.
    if (!r.ok) {
      const text = await r.text()
      let e: any; try { e = JSON.parse(text).error } catch {}
      const full = e?.type === "exceed_context_size_error"
      throw Object.assign(new Error(full ? `This chat holds ${e.n_prompt_tokens} tokens and the model has room for ${e.n_ctx}. Compact it or start a new thread.` : e?.message ?? text.slice(0, 300)), full ? { status: 400, code: "context_length_exceeded" } : {})
    }
    let left = ""
    reading: for await (const part of r.body!.pipeThrough(new TextDecoderStream() as any) as any as AsyncIterable<string>) {
      const lines = (left + part).split(/\r\n?|\n/); left = lines.pop()!
      for (const line of lines) {
        if (!line.startsWith("data:")) continue
        const data = line.slice(5).trim()
        if (!data || data === "[DONE]") continue
        const o = JSON.parse(data)
        if (o.error) throw new Error(o.error.message ?? "The engine failed")
        if (o.prompt_progress) { watch.read(o.prompt_progress.processed, o.prompt_progress.total, o.prompt_progress.cache ?? 0); continue }
        if (o.usage) usage = o.usage
        if (o.timings) times = o.timings
        const choice = o.choices?.[0], d = choice?.delta
        if (!choice) continue
        if (choice.finish_reason) finish = choice.finish_reason
        if (d?.reasoning_content) { send({ reasoning_content: d.reasoning_content }); grown("thinking", d.reasoning_content) }
        if (d?.content) { send({ content: d.content }); grown("text", d.content) }
        for (const c of d?.tool_calls ?? []) {
          if (c.id) { calls[c.index] = { id: c.id, text: "" }; watch.call(c.id, c.function.name) }
          send({ tool_calls: [c] })
          const text = c.function?.arguments
          if (text) { calls[c.index]!.text += text; watch.part(calls[c.index]!.id, text); grown(`call ${c.index}`, text) }
        }
        if (d && Object.keys(d).some((k) => k !== "role" && d[k])) watch.words(o.timings?.predicted_n ?? ++words, o.timings?.predicted_per_second)
        if (loop) break reading
      }
    }
    if (loop) {
      own.abort()
      if (kind.startsWith("call")) { const i = Number(kind.slice(5)), end = ending(calls[i]!.text, CUT); send({ tool_calls: [{ index: i, function: { arguments: end } }] }); watch.part(calls[i]!.id, end) }
      else send(kind === "thinking" ? { reasoning_content: CUT } : { content: CUT })
    } else if (!finish) throw new Error("The engine stopped")
    send({}, loop ? (calls.length ? "tool_calls" : "length") : finish, usage)
    const kept = times?.cache_n ?? usage?.prompt_tokens_details?.cached_tokens
    return { chat: usage?.prompt_tokens ?? (times?.prompt_n ?? 0) + (kept ?? 0), kept, wrote: times?.predicted_n ?? words, readMs: times?.prompt_ms, writeMs: times?.predicted_ms, end: loop ? "loop" : finish }
  } finally { signal.removeEventListener("abort", stop); own.abort() }
}
