import { expect, test } from "bun:test"
import { createServer } from "node:net"
import { gateway } from "./gateway"
import { CUT } from "./parse"
import { circles, ending } from "./plain"

// An engine that speaks the chat API: the lines about when it runs, and a server that answers with what `reply` gives.
async function engine(reply: (body: any) => object[] | Response) {
  const heard: string[] = [], bodies: any[] = []
  let gone = 0
  const http = Bun.serve({ port: 0, hostname: "127.0.0.1", async fetch(r) {
    expect(r.headers.get("authorization")).toBe("Bearer k")
    const body = await r.json(); bodies.push(body)
    const some = reply(body); if (some instanceof Response) return some
    r.signal.addEventListener("abort", () => gone++)
    return new Response(new ReadableStream({ async start(c) { try { for (const o of some) { c.enqueue(new TextEncoder().encode(`data: ${JSON.stringify(o)}\n\n`)); await Bun.sleep(1) } c.enqueue(new TextEncoder().encode("data: [DONE]\n\n")); c.close() } catch {} } }), { headers: { "content-type": "text/event-stream" } })
  } })
  const lines = createServer((s) => { s.on("error", () => {}).on("data", (d) => { for (const l of String(d).split("\n").filter(Boolean)) {
    heard.push(l.split(" ")[0]!)
    if (l.startsWith("ENGINE1")) s.write(`HELLO ${JSON.stringify({ model: "Small", context: 32768, chat: `http://127.0.0.1:${http.port}/v1`, key: "k" })}\n`)
    if (l === "HOLD m") s.write("LOAD 0 5\nLOAD 1 5\nREADY\n")
  } }) }).listen(0, "127.0.0.1")
  await new Promise((ok) => lines.on("listening", ok))
  const port = 5000 + Math.floor(Math.random() * 900)
  const g = gateway({ tokenizer: () => { throw new Error("not needed") }, port, secret: "x", engine: { host: "127.0.0.1", port: (lines.address() as any).port, secret: "" } })
  const ask = (body: object, more: object = {}) => fetch(`http://127.0.0.1:${port}/v1/chat/completions`, { method: "POST", headers: { authorization: "Bearer x" }, body: JSON.stringify({ model: "m", ...body }), ...more })
  return { ask, heard, bodies, port, gone: () => gone, end: () => { g.stop(); http.stop(true); lines.close() } }
}
const say = (delta: object, finish: string | null = null) => ({ choices: [{ index: 0, delta, finish_reason: finish }], timings: { predicted_n: 9, predicted_per_second: 38 } })
const USAGE = { choices: [], usage: { prompt_tokens: 50, completion_tokens: 9, total_tokens: 59, prompt_tokens_details: { cached_tokens: 40 } } }

test("a chat goes through, with its calls, its state and its numbers", async () => {
  const e = await engine(() => [{ prompt_progress: { processed: 40, total: 50, cache: 40 } }, { prompt_progress: { processed: 50, total: 50, cache: 40 } }, say({ role: "assistant", content: null }), say({ content: "Let me " }), say({ content: "look." }),
    say({ tool_calls: [{ index: 0, id: "c1", type: "function", function: { name: "read", arguments: "{" } }] }), say({ tool_calls: [{ index: 0, function: { arguments: '"path": "a.py"}' } }] }), say({}, "tool_calls"), USAGE])
  const seen: any[] = []
  const stream = (await fetch(`http://127.0.0.1:${e.port}/status/stream`, { headers: { authorization: "Bearer x" } })).body!.pipeThrough(new TextDecoderStream())
  void (async () => { for await (const part of stream as any as AsyncIterable<string>) for (const l of part.split("\n")) if (l.startsWith("data: ")) seen.push(JSON.parse(l.slice(6))) })().catch(() => {}) // It breaks when the test ends.
  const r: any = await (await e.ask({ messages: [{ role: "user", content: "Hi" }], reasoning_effort: "high" })).json()
  expect(r.choices[0]).toEqual({ index: 0, finish_reason: "tool_calls", message: { role: "assistant", content: "Let me look.", tool_calls: [{ id: "c1", type: "function", function: { name: "read", arguments: '{"path": "a.py"}' } }] } })
  expect(r.usage.prompt_tokens_details.cached_tokens).toBe(40)
  expect(e.bodies[0].chat_template_kwargs).toEqual({ enable_thinking: true, preserve_thinking: true })
  expect(e.bodies[0].reasoning_effort).toBeUndefined()
  await Bun.sleep(50) // The line that frees the engine may come a moment after the answer.
  expect(e.heard).toEqual(["ENGINE1", "HOLD", "FREE"])
  const states = seen.filter((s) => s.type === "status").map((s) => s.state)
  expect(states.filter((s, i) => s !== states[i - 1] && s !== "idle")).toEqual(["loading", "reading", "writing"])
  expect(seen.filter((s) => s.state === "reading" && s.total).map((s) => [s.read, s.total, s.kept])).toEqual([[40, 50, 40], [50, 50, 40]])
  expect(seen.filter((s) => s.type === "arguments").map((s) => s.text).join("")).toBe('{"path": "a.py"}')
  e.end()
})

test("the engine can send CRLF lines and omit the space after data:", async () => {
  const text = [say({ content: "Hello" }), say({}, "stop"), USAGE].map((o) => `data:${JSON.stringify(o)}\r\n\r\n`).join("")
  const e = await engine(() => new Response(text + "data: [DONE]\r\n\r\n", { headers: { "content-type": "text/event-stream" } }))
  try {
    const r = await e.ask({ messages: [{ role: "user", content: "Hi" }] })
    expect(r.status).toBe(200)
    const body: any = await r.json()
    expect(body.choices[0].message.content).toBe("Hello")
    expect(body.choices[0].finish_reason).toBe("stop")
    expect(body.usage).toEqual(USAGE.usage)
  } finally { e.end() }
})

test("a circle is cut, the call stays whole JSON, and is read back once", async () => {
  const line = "    # pi = sum of 10^k over k^3, no, that is wrong\\n"
  const e = await engine((b) => b.messages.length > 1 ? [say({ content: "ok" }), say({}, "stop"), USAGE] : [say({ tool_calls: [{ index: 0, id: "c1", type: "function", function: { name: "write", arguments: '{"path": "pi.py", "content": "def pi():\\n' } }] }),
    ...Array.from({ length: 200 }, () => say({ tool_calls: [{ index: 0, function: { arguments: line } }] })), say({}, "tool_calls"), USAGE])
  const m = (await (await e.ask({ messages: [{ role: "user", content: "Hi" }] })).json() as any).choices[0].message
  const args = JSON.parse(m.tool_calls[0].function.arguments)
  expect(args.path).toBe("pi.py"); expect(args.content.endsWith(CUT)).toBe(true); expect(args.content.length).toBeLessThan(3500)
  await Bun.sleep(100); expect(e.gone()).toBe(1)
  await e.ask({ messages: [{ role: "user", content: "Hi" }, m, { role: "tool", tool_call_id: "c1", content: "no" }] })
  expect(JSON.parse(e.bodies[1].messages[1].tool_calls[0].function.arguments).content.split("pi = sum").length).toBe(2)
  e.end()
})

test("a chat that is too long, and a user who stops", async () => {
  const e = await engine((b) => b.messages[0].content === "long" ? Response.json({ error: { type: "exceed_context_size_error", n_prompt_tokens: 40000, n_ctx: 32768, message: "x" } }, { status: 400 }) : Array.from({ length: 3000 }, (_, i) => say({ content: `${i} ` })))
  const long = await e.ask({ messages: [{ role: "user", content: "long" }] })
  expect(long.status).toBe(400); expect(((await long.json()) as any).error.code).toBe("context_length_exceeded")
  const own = new AbortController(), r = await e.ask({ messages: [{ role: "user", content: "count" }], stream: true }, { signal: own.signal })
  await r.body!.getReader().read(); await Bun.sleep(100); own.abort(); await Bun.sleep(200)
  expect(e.gone()).toBe(1); expect(e.heard.filter((h) => h === "FREE").length).toBe(2)
  e.end()
})

test("what is a circle, and what makes JSON whole", () => {
  expect(circles("abc def\n".repeat(80))).toBe(false)
  expect(circles("abc def\n".repeat(300))).toBe(true)
  expect(circles(Array.from({ length: 200 }, (_, i) => `row ${i} | value\n`).join(""))).toBe(false)
  expect(circles("x".repeat(500) + "This line is longer than forty letters, and comes again.\n".repeat(12))).toBe(true)
  for (const s of ['{"a": "b\\n', '{"a": "b\\', '{"a": "\\u00', '{"a": "\\u00e6', '{"a": "\\\\', '{"a": {"b": [1, 2', '{"a":', '{"a": "b"', ""]) {
    expect(() => JSON.parse(s + ending(s, "!"))).not.toThrow()
  }
})
