import { expect, test } from "bun:test"
import { createServer } from "node:net"
import { gateway, taste } from "./gateway"
import { CUT } from "./parse"
import { once } from "./template"
import { Tokenizer } from "./tokenizer"

test("one connection to the engine, however slowly it answers", async () => {
  let connections = 0
  const words = new Tokenizer(new URL("../build/words.bin", import.meta.url).pathname)
  const engine = createServer((s) => {
    connections++
    s.on("error", () => {}).on("data", (d) => {
      for (const line of String(d).split("\n")) {
        if (line.startsWith("ENGINE1")) setTimeout(() => s.write('HELLO {"model": "m", "context": 16384}\n'), 3500)
        if (line.startsWith("GEN ")) s.write("READ 0 9\nWORDS " + words.encode("Hello").join(" ") + "\nDONE stop {}\n")
      }
    })
  }).listen(0, "127.0.0.1")
  await new Promise((ok) => engine.on("listening", ok))
  const port = 4300 + Math.floor(Math.random() * 500)
  gateway({ tokenizer: () => words, port, secret: "x", engine: { host: "127.0.0.1", port: (engine.address() as { port: number }).port, secret: "" } })
  const ask = () => fetch(`http://127.0.0.1:${port}/v1/chat/completions`, { method: "POST", headers: { authorization: "Bearer x" }, body: JSON.stringify({ messages: [{ role: "user", content: "Hi" }] }) }).then((r) => r.json())
  const [a, b] = await Promise.all([ask(), ask()]) as any[]
  expect(a.choices[0].message.content).toBe("Hello")
  expect(b.choices[0].message.content).toBe("Hello")
  await Bun.sleep(3500)
  expect(connections).toBe(1)
}, 15000)

test("it passes on that the model loads, and that a question is about to come", async () => {
  const heard: string[] = [], rests: string[] = [], words = new Tokenizer(new URL("../build/words.bin", import.meta.url).pathname), port = 4800 + Math.floor(Math.random() * 100)
  const engine = createServer((s) => {
    s.on("error", () => {}).on("data", async (d) => {
      for (const line of String(d).split("\n").filter(Boolean)) {
        heard.push(line.split(" ")[0]!)
        if (/^(REST|ROOM)/.test(line)) rests.push(line)
        if (line.startsWith("ENGINE1")) s.write('HELLO {"model": "m", "context": 32768}\n')
        if (line.startsWith("GEN ")) { s.write("LOAD 0 35\n"); await Bun.sleep(150); s.write("LOAD 1 35\n"); await Bun.sleep(150); s.write("READ 0 9\nWORDS " + words.encode("Hello").join(" ") + "\nDONE stop {}\n") }
      }
    })
  }).listen(0, "127.0.0.1")
  await new Promise((ok) => engine.on("listening", ok))
  gateway({ tokenizer: () => words, port, secret: "x", engine: { host: "127.0.0.1", port: (engine.address() as { port: number }).port, secret: "" } })
  const headers = { authorization: "Bearer x" }, seen: any[] = []
  const stream = (await fetch(`http://127.0.0.1:${port}/status/stream`, { headers })).body!.pipeThrough(new TextDecoderStream())
  void (async () => { for await (const part of stream as any as AsyncIterable<string>) for (const l of part.split("\n")) if (l.startsWith("data: ")) seen.push(JSON.parse(l.slice(6))) })()
  expect((await fetch(`http://127.0.0.1:${port}/wake`, { method: "POST", headers })).status).toBe(204)
  expect((await fetch(`http://127.0.0.1:${port}/rest?seconds=45&room=3000`, { method: "POST", headers })).status).toBe(204)
  const r: any = await fetch(`http://127.0.0.1:${port}/v1/chat/completions`, { method: "POST", headers, body: JSON.stringify({ messages: [{ role: "user", content: "Hi" }] }) }).then((r) => r.json())
  expect(r.choices[0].message.content).toBe("Hello")
  expect(heard).toEqual(["ENGINE1", "WAKE", "ROOM", "REST", "GEN"])
  expect(rests).toEqual(["ROOM 3000", "REST 45"])
  expect(seen.filter((s) => s.state === "loading").map((s) => [s.read, s.total])).toEqual([[0, 35], [1, 35]])
})

test("a call that went round in circles says so, and is read back with the circle once", async () => {
  const words = new Tokenizer(new URL("../build/words.bin", import.meta.url).pathname), port = 4900 + Math.floor(Math.random() * 90), asked: number[][] = []
  const line = "    # pi = sum(10^k / k^3) ... no.\n", start = 'def pi(n):\n    """Digits of pi."""\n'
  const reply = [248058, ...words.encode(`\n<function=write>\n<parameter=path>\npi.py\n</parameter>\n<parameter=content>\n${start}${line.repeat(9)}    # pi = su`)]
  const engine = createServer((s) => {
    let rest = ""
    s.on("error", () => {}).on("data", (d) => {
      const lines = (rest + d).split("\n"); rest = lines.pop()!
      for (const l of lines) {
        if (l.startsWith("ENGINE1")) s.write('HELLO {"model": "m", "context": 32768}\n')
        if (l.startsWith("GEN ")) { asked.push(l.split(" ").slice(3).filter((x) => !x.includes("=")).map(Number)); s.write(`READ 0 9\nWORDS ${reply.join(" ")}\nDONE loop {}\n`) }
      }
    })
  }).listen(0, "127.0.0.1")
  await new Promise((ok) => engine.on("listening", ok))
  gateway({ tokenizer: () => words, port, secret: "x", engine: { host: "127.0.0.1", port: (engine.address() as { port: number }).port, secret: "" } })
  const tools = [{ type: "function", function: { name: "write", parameters: { type: "object", properties: { path: { type: "string" }, content: { type: "string" } } } } }]
  const ask = (messages: object[]) => fetch(`http://127.0.0.1:${port}/v1/chat/completions`, { method: "POST", headers: { authorization: "Bearer x" }, body: JSON.stringify({ messages, tools }) }).then((r) => r.json()) as Promise<any>
  const first = (await ask([{ role: "user", content: "Hi" }])).choices[0].message
  const content = JSON.parse(first.tool_calls[0].function.arguments).content
  expect(content.startsWith(start + line)).toBe(true)
  expect(content.endsWith(CUT)).toBe(true)
  await ask([{ role: "user", content: "Hi" }, first, { role: "tool", tool_call_id: first.tool_calls[0].id, content: "Nothing was done" }])
  const read = words.decode(asked[1]!)
  expect(read).toContain(start.trim())
  expect(read.split("pi = sum(10^k").length).toBe(2)
  expect(once("no circle" + CUT)).toBe("no circle" + CUT)
})

test("words are drawn as the model's makers say, or as whoever asks says", () => {
  expect(taste({}, true)).toBe("t=1 p=0.95 k=20")
  expect(taste({}, false)).toBe("t=0.7 p=0.8 k=20")
  expect(taste({ temperature: 0 }, true)).toBe("t=0 p=0.95 k=20")
  expect(taste({ temperature: 0.3, top_p: 1, top_k: 40, min_p: 0.05, presence_penalty: 1.5 }, true)).toBe("t=0.3 p=1 k=40 m=0.05 a=1.5")
  expect(taste({ temperature: "hot", top_p: null }, false)).toBe("t=0.7 p=0.8 k=20")
})

test("other apps may use the model only while the user lets them, and only to chat", async () => {
  const heard: string[] = [], words = new Tokenizer(new URL("../build/words.bin", import.meta.url).pathname), port = 5000 + Math.floor(Math.random() * 90), shared = port + 100, key = "pk-0123456789abcdef"
  const engine = createServer((s) => {
    s.on("error", () => {}).on("data", (d) => {
      for (const line of String(d).split("\n").filter(Boolean)) {
        heard.push(line.split(" ")[0]!)
        if (line.startsWith("ENGINE1")) s.write('HELLO {"model": "m", "context": 32768}\n')
        if (line.startsWith("GEN ")) s.write("READ 0 9\nWORDS " + words.encode("Hello").join(" ") + "\nDONE stop {}\n")
      }
    })
  }).listen(0, "127.0.0.1")
  await new Promise((ok) => engine.on("listening", ok))
  const g = gateway({ tokenizer: () => words, port, secret: "x", engine: { host: "127.0.0.1", port: (engine.address() as { port: number }).port, secret: "" } })
  const set = (body: object, secret = "x") => fetch(`http://127.0.0.1:${port}/share`, { method: "POST", headers: { authorization: `Bearer ${secret}` }, body: JSON.stringify(body) }).then((r) => r.status)
  const get = (path: string, k = key, body?: object) => fetch(`http://127.0.0.1:${shared}${path}`, { method: body ? "POST" : "GET", headers: { authorization: `Bearer ${k}` }, ...(body ? { body: JSON.stringify(body) } : {}) })
  const ask = { model: "any", messages: [{ role: "user", content: "Hi" }] }
  await expect(get("/v1/models")).rejects.toThrow()
  expect(await set({ port: shared, key }, "wrong")).toBe(401)
  expect(await set({ port: shared, key: "short" })).toBe(400)
  expect(await set({ port, key })).toBe(409) // Its own port is taken.
  expect(await set({ port: shared, key })).toBe(204)
  await Bun.sleep(100)
  expect((await (await get("/v1/models")).json() as any).data[0].id).toBe("m")
  expect((await (await get("/v1/chat/completions", key, ask)).json() as any).choices[0].message.content).toBe("Hello")
  const stream = await (await get("/v1/chat/completions", key, { ...ask, stream: true })).text()
  expect(stream).toContain('"content":"Hello"'); expect(stream.trim().endsWith("data: [DONE]")).toBe(true)
  expect((await get("/v1/models", "x")).status).toBe(401) // The app's own key is not for others, nor the other way round.
  expect(await set({ port: 0, key }, key)).toBe(401)
  for (const path of ["/rest?seconds=5&room=9000", "/wake", "/status", "/share"]) expect((await get(path)).status).toBe(404)
  expect(heard).not.toContain("REST"); expect(heard).not.toContain("WAKE")
  expect(await set({ port: 0 })).toBe(204)
  await expect(get("/v1/models")).rejects.toThrow()
  g.stop(); engine.close()
})

test("a model with an engine of its own goes there, and the other engine makes room", async () => {
  const words = new Tokenizer(new URL("../build/words.bin", import.meta.url).pathname), port = 5200 + Math.floor(Math.random() * 90)
  const stand = async (model: string) => {
    const heard: string[] = []
    const engine = createServer((s) => {
      s.on("error", () => {}).on("data", (d) => {
        for (const line of String(d).split("\n").filter(Boolean)) {
          heard.push(line.startsWith("GEN") ? "GEN" : line)
          if (line.startsWith("ENGINE1")) s.write(`HELLO {"model": "${model}", "context": 32768}\n`)
          if (line.startsWith("GEN ")) s.write("READ 0 9\nWORDS " + words.encode(model).join(" ") + "\nDONE stop {}\n")
        }
      })
    }).listen(0, "127.0.0.1")
    await new Promise((ok) => engine.on("listening", ok))
    return { heard, port: (engine.address() as { port: number }).port, stop: () => engine.close() }
  }
  const small = await stand("small"), big = await stand("big"), at = (e: { port: number }) => ({ host: "127.0.0.1", port: e.port, secret: "s" })
  const headers = { authorization: "Bearer x" }, both = { tokenizer: () => words, secret: "x", engine: at(small) }
  const ask = (port: number, model?: string) => fetch(`http://127.0.0.1:${port}/v1/chat/completions`, { method: "POST", headers, body: JSON.stringify({ model, messages: [{ role: "user", content: "Hi" }] }) }).then((r) => r.json()).then((r: any) => r.choices[0].message.content)
  const g = gateway({ ...both, port, big: at(big) })
  await Bun.sleep(200)
  await fetch(`http://127.0.0.1:${port}/rest?seconds=45&room=3000`, { method: "POST", headers })
  expect(await ask(port, "qwen4")).toBe("big"); expect(await ask(port, "lfm3")).toBe("small"); expect(await ask(port, "any")).toBe("small")
  expect(big.heard).toEqual(["ENGINE1 s", "ROOM 3000", "REST 45", "REST 45", "GEN", "REST 1", "REST 1"])
  expect(small.heard).toEqual(["ENGINE1 s", "ROOM 3000", "REST 45", "REST 1", "REST 45", "GEN", "REST 45", "GEN"])
  expect((await (await fetch(`http://127.0.0.1:${port}/v1/models`, { headers })).json() as any).data.map((m: any) => m.id)).toEqual(["small", "big"])
  g.stop()
  // If it is the one for new threads, it also answers other apps, which cannot know its name.
  const h = gateway({ ...both, port: port + 100, big: { ...at(big), first: true } })
  expect(await ask(port + 100, "any")).toBe("big"); expect(await ask(port + 100, "qwen3.5-2b")).toBe("small")
  h.stop()
  // Its model may not be here yet, or not yet be all here.
  big.stop()
  const i = gateway({ ...both, port: port + 200, big: { host: "127.0.0.1", port: 9, secret: "" } })
  await Bun.sleep(200); expect((await (await fetch(`http://127.0.0.1:${port + 200}/status`, { headers })).json() as any).engine).toBe("ready"); expect(await ask(port + 200, "lfm3")).toBe("small")
  i.stop(); small.stop()
}, 15000)
