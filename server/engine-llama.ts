// A test engine for this machine: the protocol of gateway.ts, answered by llama-server.
//   bun engine-llama.ts [port] [llama-server's address]
// It keeps every answer. The same question gets the same answer again, at the speed that was measured on the phone: 300 tokens
// a second read, and 3 words every 40 ms. With LIVE=1 it asks anew.
import { createHash } from "node:crypto"
import { appendFileSync, existsSync, readFileSync } from "node:fs"
import { createServer } from "node:net"
const port = Number(process.argv[2] ?? 4190), llama = process.argv[3] ?? "http://127.0.0.1:4191"
const file = `${import.meta.dir}/../build/answers.jsonl`, READS = 300, PASS = 40
const answers = new Map<string, { words: number[]; reason: string }>(existsSync(file) ? readFileSync(file, "utf8").split("\n").filter(Boolean).map((l) => { const { key, ...a } = JSON.parse(l); return [key, a] }) : [])
const sleep = (ms: number) => new Promise((ok) => setTimeout(ok, ms))
let before: number[] = [], loaded = false
createServer((s) => {
  let rest = "", stop: AbortController | undefined
  s.setEncoding("latin1").on("error", () => stop?.abort()).on("close", () => stop?.abort()).on("data", async (d) => {
    const lines = (rest + d).split("\n"); rest = lines.pop()!
    for (const line of lines) {
      const [what, most, , ...rests] = line.split(" "), ids = rests.filter((x) => !x.includes("=")), how = Object.fromEntries(rests.filter((x) => x.includes("=")).map((x) => [x[0], Number(x.slice(2))]))
      if (what === "ENGINE1") s.write(`HELLO ${JSON.stringify({ model: "Qwen4 35B A3B", context: 32768, test: true })}\n`)
      if (what === "STOP") stop?.abort()
      if (what === "WAKE") console.log("wake")
      if (what === "REST" || what === "ROOM") console.log(`${what.toLowerCase()} ${most}`)
      if (what !== "GEN") continue
      stop = new AbortController()
      const start = performance.now(), prompt = ids.map(Number), key = createHash("sha1").update(prompt.join()).digest("hex"), signal = stop.signal
      if (process.env.LOADS && !loaded) { // As when the engine on the phone had left.
        for (let i = 0; i < 6 && !signal.aborted; ++i) { s.write(`LOAD ${i} 6\n`); await sleep(1000) }
        loaded = true
      }
      let kept = 0
      while (kept < prompt.length - 1 && before[kept] === prompt[kept]) ++kept
      const say = (l: string) => s.write(l + "\n")
      const known = process.env.LIVE ? undefined : answers.get(key)
      const words: number[] = []
      let reason = "stop"
      try {
        if (known) {
          for (let at = kept; at < prompt.length; ) { say(`READ ${at} ${prompt.length}`); await sleep(Math.min(256, prompt.length - at) / READS * 1000); if (signal.aborted) throw 0; at = Math.min(at + 256, prompt.length) }
          say(`READ ${prompt.length} ${prompt.length}`); reason = known.reason
          for (let at = 0; at < known.words.length; ) { const n = 1 + (at * 7 + at % 5) % 5; const some = known.words.slice(at, at + n); at += n; words.push(...some); say(`WORDS ${some.join(" ")}`); await sleep(PASS); if (signal.aborted) throw 0 }
        } else {
          const r = await fetch(`${llama}/completion`, { method: "POST", signal, headers: { "content-type": "application/json" },
            body: JSON.stringify({ prompt, n_predict: Number(most), stream: true, return_tokens: true, return_progress: true, cache_prompt: true, temperature: how.t ?? 0, top_p: how.p ?? 1, top_k: how.k ?? 0, min_p: how.m ?? 0, presence_penalty: how.a ?? 0, stop: [] }) })
          if (!r.ok) throw new Error((await r.text()).slice(0, 300).replaceAll("\n", " "))
          let text = ""
          for await (const part of r.body!.pipeThrough(new TextDecoderStream() as any) as any as AsyncIterable<string>) {
            const events = (text + part).split("\n"); text = events.pop()!
            for (const e of events) {
              if (!e.startsWith("data: ")) continue
              const o = JSON.parse(e.slice(6))
              if (o.prompt_progress) { say(`READ ${o.prompt_progress.processed} ${o.prompt_progress.total}`); continue }
              // llama-server leaves out the first tokens of a letter that is made of several, so such a text is taken apart again.
              const some: number[] = /[^\x00-\x7f]/.test(o.content ?? "") ? ((await (await fetch(`${llama}/tokenize`, { method: "POST", signal, body: JSON.stringify({ content: o.content }) })).json()) as any).tokens : (o.tokens ?? [])
              if (some.length) { words.push(...some); say(`WORDS ${some.join(" ")}`) }
              if (o.stop) reason = o.stop_type === "limit" ? "length" : "stop"
            }
          }
          answers.set(key, { words, reason }); appendFileSync(file, JSON.stringify({ key, words, reason }) + "\n")
        }
        before = [...prompt, ...words]
        say(`DONE ${reason} ${JSON.stringify({ kept, words: words.length, ms: Math.round(performance.now() - start) })}`)
      } catch (e: any) { before = [...prompt, ...words]; say(signal.aborted ? `DONE stopped ${JSON.stringify({ kept, words: words.length })}` : `FAIL ${e.message}`) }
    }
  })
}).listen(port, "0.0.0.0", () => console.log(`test engine on ${port}`))
