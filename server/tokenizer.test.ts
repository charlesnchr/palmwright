import { expect, test } from "bun:test"
import { Parser } from "./parse"
import { Tokenizer } from "./tokenizer"
const t = new Tokenizer(`${import.meta.dir}/../build/words.bin`)
test("splits text as the original tokenizer does", async () => {
  const cases = (await Bun.file(`${import.meta.dir}/test/tokens.json`).json()) as [string, number[]][]
  let wrong = 0, words = 0
  const start = performance.now()
  for (const [text, ids] of cases) {
    const ours = t.encode(text)
    words += ours.length
    if (ours.join() !== ids.join() && wrong++ < 5) console.log(JSON.stringify(text.slice(0, 80)), ours.slice(0, 20), ids.slice(0, 20))
    expect(t.decode(ids)).toBe(new TextDecoder().decode(new TextEncoder().encode(text)))
  }
  console.log(`${cases.length} texts, ${words} tokens, ${Math.round(words / (performance.now() - start) * 1000)} a second, ${wrong} wrong`)
  expect(wrong).toBe(0)
})

test("a letter that is made of several tokens comes out whole, however they arrive", () => {
  for (const text of ["zₖ ∈ ℝᵏ, Jᵀ yᵢ", "🙂 中文 é 👩‍👩‍👧 𝑥"]) {
    const p = new Parser(t, [], false), ids = t.encode(text)
    expect(ids.some((id) => t.decode([id]).includes("\ufffd"))).toBe(true)
    expect([...ids.map((id) => p.add([id])), p.end()].flat().map((x) => (x.type === "text" ? x.text : "?")).join("")).toBe(text)
  }
})
