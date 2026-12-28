// A conversation as Qwen4 reads it (tokenizer-compat/chat_template.jinja), as numbers. Text from the user or a tool can never
// become a control word, because those are put in by number.
import { CUT } from "./parse"
import { SPECIAL, type Tokenizer } from "./tokenizer"

export type Effort = "off" | "low" | "high" | "xhigh"
export type Call = { id?: string; function: { name: string; arguments: string | Record<string, unknown> } }
export type Message = {
  role: "system" | "developer" | "user" | "assistant" | "tool"
  content?: string | null | { type: string; text?: string }[]
  reasoning_content?: string | null
  tool_calls?: Call[]
  tool_call_id?: string
}
export type Tool = { type: "function"; function: { name: string; description?: string; parameters?: any } }

/** JSON with the spaces that Python puts in, which is what the model was trained on. */
export function json(v: unknown): string {
  if (Array.isArray(v)) return `[${v.map(json).join(", ")}]`
  if (v && typeof v === "object")
    return `{${Object.entries(v).filter(([, x]) => x !== undefined).map(([k, x]) => `${JSON.stringify(k)}: ${json(x)}`).join(", ")}}`
  return JSON.stringify(v) ?? "null"
}

/** What was cut off because it repeated itself, with the repeated part once. Twenty copies of a line ask for one more. */
export function once(s: string): string {
  if (!s.endsWith(CUT)) return s
  const all = s.slice(0, -CUT.length), n = all.length
  for (let each = 1; each <= n / 3 && each <= 4000; ++each) {
    let same = 0
    while (same < n - each && all[n - 1 - same] === all[n - 1 - same - each]) ++same
    if (same >= 2 * each) return all.slice(0, n - same) + CUT
  }
  return s
}

const text = (c: Message["content"]) =>
  typeof c === "string" ? c : Array.isArray(c) ? c.map((p) => (p.type === "text" ? (p.text ?? "") : `[${p.type} left out: this model reads text only]`)).join("") : ""

export const toolsText = (tools: Tool[]) =>
  "# Tools\n\nYou may call one or more functions to assist with the user query.\n\nYou are provided with function signatures within <tools></tools> XML tags:\n<tools>\n" +
  tools.map((t) => json({ type: "function", function: t.function }) + "\n").join("") +
  "</tools>\n\nIf you choose to call a function, use exactly this format:\n"

export type Rendered = {
  ids: number[]
  /** How many of them are the same for every chat with these instructions and tools. */
  shared: number
}

export function render(
  t: Tokenizer, messages: Message[], tools: Tool[], effort: Effort,
  /** The numbers that the model itself wrote for this message, if they are still known. */
  written: (m: Message) => readonly number[] | undefined = () => undefined,
): Rendered {
  const ids: number[] = []
  let plain = ""
  const flush = () => { if (plain) for (const id of t.encode(plain)) ids.push(id); plain = "" }
  const say = (s: string) => { plain += s }
  const put = (name: keyof typeof SPECIAL) => { flush(); ids.push(SPECIAL[name]) }
  const open = (role: string) => { put("<|im_start|>"); say(role + "\n") }
  const close = () => { put("<|im_end|>"); say("\n") }
  const calls = (list: Call[]) => {
    for (const c of list) {
      put("<tool_call>"); say(`\n<function=${c.function.name}>\n`)
      let args: unknown = c.function.arguments
      if (typeof args === "string") try { args = args.trim() ? JSON.parse(args) : {} } catch { args = { input: args } }
      for (const [k, v] of Object.entries((args ?? {}) as Record<string, unknown>))
        say(`<parameter=${k}>\n${typeof v === "string" ? once(v) : json(v)}\n</parameter>\n`)
      say("</function>\n"); put("</tool_call>")
    }
  }

  open("system"); say(`Reasoning effort is set to ${effort}.`)
  if (tools.length) {
    say("\n\n" + toolsText(tools))
    put("<tool_call>"); say("\n<function={function-name}>\n<parameter={parameter-name}>\n{parameter-value}\n</parameter>\n</function>\n"); put("</tool_call>")
  }
  close()
  let shared = 0
  const order = inOrder(messages)
  for (const [i, m] of order.entries()) {
    if (m.role === "assistant") {
      const own = written(m)
      open("assistant")
      if (own) { flush(); for (const id of own) ids.push(id); close(); continue }
      const thought = once((m.reasoning_content ?? "").trim())
      put("<think>"); say(thought); put("</think>")
      say(once(text(m.content).trim()))
      calls(m.tool_calls ?? [])
      close()
    } else if (m.role === "tool") { open("tool"); say(text(m.content) + "\n"); close() }
    else { open(m.role === "developer" ? "system" : m.role); say(text(m.content)); close() }
    if ((m.role === "system" || m.role === "developer") && i === 0) { flush(); shared = ids.length }
  }
  open("assistant"); put("<think>")
  if (effort === "off") put("</think>")
  flush()
  return { ids, shared }
}

/** Results of tools in the order of their calls. */
function inOrder(messages: Message[]) {
  const out: Message[] = []
  let calls: string[] = [], waiting: Message[] = []
  const settle = () => {
    const at = waiting.map((m) => calls.indexOf(m.tool_call_id ?? "\0"))
    out.push(...(at.includes(-1) ? waiting : waiting.map((m, i) => ({ m, at: at[i]! })).sort((a, b) => a.at - b.at).map((x) => x.m)))
    waiting = []
  }
  for (const m of messages) {
    if (m.role === "tool") { waiting.push(m); continue }
    settle()
    if (m.role === "assistant") calls = (m.tool_calls ?? []).flatMap((c) => (c.id === undefined ? [] : [c.id]))
    out.push(m)
  }
  settle()
  return out
}
