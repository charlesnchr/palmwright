// Qwen4's tokenizer: byte pairs, joined in the order of their rank, which is also their number.
import { closeSync, openSync, readFileSync } from "node:fs"

export const SPECIAL = {
  "<|endoftext|>": 248044, "<|im_start|>": 248045, "<|im_end|>": 248046, "<tool_call>": 248058, "</tool_call>": 248059,
  "<tool_response>": 248066, "</tool_response>": 248067, "<think>": 248068, "</think>": 248069,
} as const

// Unicode's own white space. JavaScript's \s counts U+FEFF too and leaves out U+0085.
const S = "\\t-\\r \\x85\\xa0\\u1680\\u2000-\\u200a\\u2028\\u2029\\u202f\\u205f\\u3000"
const PIECES = new RegExp(
  `'(?:[sSſ]|[tT]|[rR][eE]|[vV][eE]|[mM]|[lL][lL]|[dD])|[^\\r\\n\\p{L}\\p{N}]?[\\p{L}\\p{M}]+|\\p{N}| ?[^${S}\\p{L}\\p{M}\\p{N}]+[\\r\\n]*|[${S}]*[\\r\\n]+|[${S}]+(?![^${S}])|[${S}]+`,
  "gu",
)

export class Tokenizer {
  private readonly starts: Int32Array
  private readonly table: Int32Array
  private readonly bytes: Uint8Array
  private readonly mask: number
  private readonly known = new Map<string, readonly number[]>()
  private readonly special = new Map<number, string>(Object.entries(SPECIAL).map(([k, v]) => [v, k]))

  constructor(path: string) {
    const all = typeof Bun !== "undefined" ? Bun.mmap(path) : new Uint8Array(readFileSync(path))
    const [words, slots, size] = new Int32Array(all.buffer, all.byteOffset, 4)
    this.starts = new Int32Array(all.buffer, all.byteOffset + 16, words! + 1)
    this.table = new Int32Array(all.buffer, all.byteOffset + 16 + 4 * (words! + 1), slots)
    this.bytes = new Uint8Array(all.buffer, all.byteOffset + 16 + 4 * (words! + 1 + slots!), size)
    this.mask = slots! - 1
  }

  private rank(b: Uint8Array, from: number, to: number) {
    let h = 2166136261
    for (let i = from; i < to; ++i) h = Math.imul(h ^ b[i]!, 16777619)
    for (let at = (h ^ (h >>> 15)) & this.mask; ; at = (at + 1) & this.mask) {
      const word = this.table[at]!
      if (word < 0) return -1
      const start = this.starts[word]!
      if (this.starts[word + 1]! - start !== to - from) continue
      let i = from
      while (i < to && this.bytes[start + i - from] === b[i]) ++i
      if (i === to) return word
    }
  }

  private piece(text: string): readonly number[] {
    const known = this.known.get(text)
    if (known) return known
    const b = new TextEncoder().encode(text)
    let ids: number[]
    const whole = this.rank(b, 0, b.length)
    if (whole >= 0) ids = [whole]
    else {
      const cuts = Array.from({ length: b.length + 1 }, (_, i) => i)
      const pair = (i: number) => (i + 2 < cuts.length ? this.rank(b, cuts[i]!, cuts[i + 2]!) : -1)
      const ranks = cuts.map((_, i) => pair(i))
      for (;;) {
        let best = -1
        for (let i = 0; i < ranks.length; ++i) if (ranks[i]! >= 0 && (best < 0 || ranks[i]! < ranks[best]!)) best = i
        if (best < 0) break
        cuts.splice(best + 1, 1), ranks.splice(best + 1, 1)
        ranks[best] = pair(best)
        if (best > 0) ranks[best - 1] = pair(best - 1)
      }
      ids = []
      for (let i = 0; i + 1 < cuts.length; ++i) ids.push(this.rank(b, cuts[i]!, cuts[i + 1]!))
    }
    if (this.known.size > 20_000) this.known.clear()
    if (text.length < 40) this.known.set(text, ids)
    return ids
  }

  /** Plain text. What looks like a control word in it stays text. */
  encode(text: string): number[] {
    const out: number[] = []
    for (const m of text.matchAll(PIECES)) for (const id of this.piece(m[0])) out.push(id)
    return out
  }

  word(id: number): Uint8Array {
    if (id < this.starts.length - 1) return this.bytes.subarray(this.starts[id]!, this.starts[id + 1]!)
    return new TextEncoder().encode(this.special.get(id) ?? "")
  }

  decode(ids: readonly number[]) {
    return new TextDecoder().decode(Buffer.concat(ids.map((id) => this.word(id))))
  }
}
