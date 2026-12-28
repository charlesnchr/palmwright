// What the model writes, turned into thinking, text and calls of tools while it comes in.
import { SPECIAL, type Tokenizer } from "./tokenizer"
import type { Tool } from "./template"

export type Piece =
  | { type: "thinking" | "text"; text: string }
  | { type: "call"; index: number; id: string; name: string }
  | { type: "arguments"; index: number; text: string }

const END = "\n</parameter>"
// Behind a text that the engine ended because it repeated itself. The plugin does not let such a call through.
export const CUT = "\n[cut off here: the text went round in circles]"

export class Parser {
  private readonly decoder = new TextDecoder()
  private where: "thinking" | "text" | "call"
  private rest = ""
  private index = -1
  private parameter: { name: string; plain: boolean; started: boolean } | undefined
  private count = 0
  private name = ""
  private open = false
  private started = false
  constructor(private readonly t: Tokenizer, private readonly tools: Tool[], thinking: boolean, private readonly id = () => `call_${crypto.randomUUID().slice(0, 8)}`) {
    this.where = thinking ? "thinking" : "text"
  }
  get calls() { return this.index + 1 }

  add(ids: readonly number[]): Piece[] {
    const out: Piece[] = []
    for (const id of ids) {
      if (id === SPECIAL["</think>"] && this.where === "thinking") { this.flush(out); this.where = "text"; this.started = false }
      else if (id === SPECIAL["<tool_call>"] && this.where !== "call") { this.flush(out); this.where = "call"; this.rest = ""; this.open = false }
      else if (id === SPECIAL["</tool_call>"] && this.where === "call") { this.call(out); this.finish(out); this.where = "text"; this.started = false }
      else if (id === SPECIAL["<|im_end|>"] || id === SPECIAL["<|endoftext|>"] || id === SPECIAL["<think>"]) continue
      else {
        this.rest += this.decoder.decode(this.t.word(id), { stream: true })
        if (this.where === "call") this.call(out)
      }
    }
    if (this.where !== "call") this.plain(out, false)
    return out
  }

  end(loop = false): Piece[] {
    const out: Piece[] = []
    if (this.where === "call") { this.call(out); this.finish(out, loop ? CUT : "") }
    else { this.flush(out); if (loop) out.push({ type: this.where, text: CUT }) }
    return out
  }

  private flush(out: Piece[]) { this.rest += this.decoder.decode(); this.plain(out, true) }

  /** Text without the empty lines around it. Those at the end wait until something follows. */
  private plain(out: Piece[], last: boolean) {
    if (!this.started) this.rest = this.rest.trimStart()
    const keep = this.rest.length - this.rest.trimEnd().length
    const text = keep ? this.rest.slice(0, -keep) : this.rest
    this.rest = last ? "" : this.rest.slice(text.length)
    if (text) { this.started = true; out.push({ type: this.where as "thinking" | "text", text }) }
  }

  private call(out: Piece[]) {
    for (;;) {
      if (!this.open) {
        const m = this.rest.match(/<function=([^>\n]+)>\n?/)
        if (!m) return
        this.name = m[1]!.trim(); this.rest = this.rest.slice(m.index! + m[0].length)
        this.open = true; this.count = 0; this.parameter = undefined
        out.push({ type: "call", index: ++this.index, id: this.id(), name: this.name })
      }
      const say = (text: string) => { if (text) out.push({ type: "arguments", index: this.index, text }) }
      if (!this.parameter) {
        const m = this.rest.match(/<parameter=([^>\n]+)>\n/)
        if (!m) return
        const name = m[1]!.trim()
        this.rest = this.rest.slice(m.index! + m[0].length)
        const kind = this.tools.find((x) => x.function.name === this.name)?.function.parameters?.properties?.[name]
        const types = [kind?.type ?? (kind?.anyOf ?? []).map((x: any) => x.type)].flat()
        this.parameter = { name, plain: types.includes("string") || !types.length, started: false }
        say(`${this.count++ ? ", " : "{"}${JSON.stringify(name)}: ${this.parameter.plain ? '"' : ""}`)
      }
      // An empty value has its end right behind the name.
      const at = !this.parameter.started && this.rest.startsWith("</parameter>") ? 0 : this.rest.indexOf(END)
      const size = at === 0 && this.rest.startsWith("</parameter>") ? "</parameter>".length : END.length
      if (at < 0) {
        if (!this.parameter.plain) return
        let safe = this.rest.length
        for (let n = Math.min(END.length, this.rest.length); n > 0; --n) if (END.startsWith(this.rest.slice(-n))) { safe -= n; break }
        if (!this.parameter.started && "</parameter>".startsWith(this.rest)) return
        // Half of a pair of characters would not survive the escape.
        if (safe && /[\ud800-\udbff]/.test(this.rest[safe - 1]!)) --safe
        if (safe) this.parameter.started = true
        say(JSON.stringify(this.rest.slice(0, safe)).slice(1, -1)); this.rest = this.rest.slice(safe)
        return
      }
      const value = this.rest.slice(0, at)
      this.rest = this.rest.slice(at + size)
      if (this.parameter.plain) say(JSON.stringify(value).slice(1, -1) + '"')
      else {
        let v: unknown = value.trim()
        try { v = JSON.parse(value.trim().replace(/^(True|False|None)$/, (w) => ({ True: "true", False: "false", None: "null" })[w]!)) } catch {}
        say(JSON.stringify(v))
      }
      this.parameter = undefined
    }
  }

  private finish(out: Piece[], cut = "") {
    if (!this.open) return
    const say = (text: string) => out.push({ type: "arguments", index: this.index, text })
    if (this.parameter) say(this.parameter.plain ? JSON.stringify(this.rest.replace(/\n?<\/?p?a?r?a?m?e?t?e?r?$/, "") + cut).slice(1, -1) + '"' : cut ? JSON.stringify(cut) : "null")
    say(this.count ? "}" : "{}")
    this.open = false; this.parameter = undefined; this.rest = ""
  }
}
