import { expect, test } from "bun:test"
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
