import { expect, test } from "bun:test"
import { CUT } from "./parse"
import plugin from "./plugins/pocket"

const start = async () => {
  const hooks: Record<string, (e: any) => any> = {}
  const add = (kind: string) => ({ hook: async (name: string, run: any) => { const old = hooks[kind + name]; hooks[kind + name] = old ? (e) => { old(e); run(e) } : run } })
  await plugin.setup({ session: add("session."), tool: add("tool.") })
  let messages = [{ role: "user", content: "Do it" }]
  const turn = () => hooks["session.context"]!({ sessionID: "s", system: [{ text: "Working directory: /root" }], messages, tools: {} })
  turn()
  return {
    say: () => { messages = [...messages, { role: "user", content: "Again" }]; turn() },
    search: (output: any[], session = "s") => { const e = { tool: "websearch", input: { query: `${Math.random()}` }, sessionID: session, status: "completed", result: { output, content: [{ type: "text", text: "as it was" }] } }; hooks["tool.execute.after"]!(e); return e.result.content[0]!.text },
    // Makes a call as opencode does, and returns what the model hears if it is refused.
    call: (tool: string, input: any, result: any = "ok", session = "s") => {
      const e = { tool, input, sessionID: session }
      try { hooks["tool.execute.before"]!(e) } catch (x: any) { hooks["tool.execute.after"]!({ ...e, status: "error", error: x }); return x.message as string }
      hooks["tool.execute.after"]!(result === undefined ? { ...e, status: "error", error: {} } : { ...e, status: "completed", result })
      return e.input
    },
  }
}

test("a file comes in parts, only for the model on the phone", async () => {
  const { call } = await start()
  expect(call("read", { path: "a" }).limit).toBe(160)
  expect(call("read", { path: "a", limit: 2000 }).limit).toBe(160)
  expect(call("read", { path: "a", limit: 20 }).limit).toBe(20)
  expect(call("read", { path: "a" }, "ok", "other").limit).toBeUndefined()
})

test("it does not go round in circles", async () => {
  const { call, say } = await start()
  const write = { path: "a.py", content: "print((1)" }, run = { command: "python3 a.py" }
  expect(call("write", write)).toEqual(write)
  for (const n of [1, 2, 3]) expect(call("shell", run, "SyntaxError")).toEqual(run) // The same command may well be run again.
  expect(call("write", write)).toContain("exactly what you wrote before")
  expect(call("shell", run)).toContain("Change something first")
  expect(call("write", { ...write, content: "print(1)" })).toHaveProperty("content", "print(1)")
  for (const n of [1, 2, 3]) call("write", write)
  expect(call("write", write)).toContain("Tell the user")
  say()
  expect(call("write", write)).toEqual(write) // The user may want just that.
})

test("a command whose result changes may be repeated", async () => {
  const { call } = await start()
  for (let i = 0; i < 12; ++i) expect(call("shell", { command: "date" }, `${i}`)).toEqual({ command: "date" })
  call("edit", { oldString: "a", newString: "a" }, undefined)
  expect(call("edit", { oldString: "a", newString: "a" })).toContain("exactly what you wrote before")
})

test("a command that says the same counts as the same, though it took another time", async () => {
  const { call } = await start()
  const says = (seconds: number) => ({ output: { output: "4", wallTimeSeconds: seconds }, content: [{ type: "text", text: "4" }] })
  for (const n of [0.1, 0.2, 0.3]) expect(call("shell", { command: "echo 4" }, says(n))).toEqual({ command: "echo 4" })
  expect(call("shell", { command: "echo 4" }, says(0.4))).toContain("Change something first")
})

test("half a file is not written", async () => {
  const { call, say } = await start()
  for (const n of [1, 2]) expect(call("write", { path: "pi.py", content: `# no ${n}${CUT}` })).toContain("Nothing was done")
  expect(call("write", { path: "pi.py", content: `# no 3${CUT}` })).toContain("Tell the user")
  say()
  expect(call("write", { path: "pi.py", content: "print(3)" })).toHaveProperty("content", "print(3)")
})

test("the model hears the year where it searches, as in opencode's own text", async () => {
  const hooks: Record<string, (e: any) => any> = {}
  await plugin.setup({ session: { hook: async (name: string, run: any) => { hooks[name] ??= run } }, tool: { hook: async () => {} } })
  for (const name of ["context", "generate", "compaction"]) {
    const e = { sessionID: "s", system: [{ text: "Today's date: Fri Jan 01 2027\nWorking directory: /root" }], messages: [], tools: { websearch: { description: "long", input: {} }, read: { description: "long", input: {} } } as any }
    hooks[name]!(e)
    expect(e.system[0]!.text).toContain("Today is Fri Jan 01 2027.")
    expect(e.tools.websearch.description).toContain("The current year is 2027. Use this year")
    expect(JSON.stringify(e.tools)).not.toContain("YEAR")
  }
  const e = { sessionID: "s", system: [{ text: "" }], messages: [], tools: { websearch: { description: "long", input: {} } } as any }
  hooks.context!(e)
  expect(e.tools.websearch.description).toContain(`The current year is ${new Date().getFullYear()}.`)
})

test("the model hears in plain words that the free searches are used up", async () => {
  const hooks: Record<string, (e: any) => any> = {}
  await plugin.setup({ session: { hook: async () => {} }, tool: { hook: async (name: string, run: any) => { hooks[name] = run } } })
  const say = (message: string, tool = "websearch") => { const e = { tool, input: {}, sessionID: "any", status: "error", error: { message } }; hooks["execute.after"]!(e); return e.error.message }
  const old = process.env.EXA_API_KEY
  delete process.env.EXA_API_KEY
  for (const m of ["Web search failed: You've hit the free MCP rate limit.", "Web search rate limited (HTTP 429)"]) expect(say(m)).toContain("Settings, Web search")
  expect(say("Web search authentication failed (HTTP 401)")).toBe("Web search authentication failed (HTTP 401)")
  expect(say("curl: HTTP 429", "shell")).toBe("curl: HTTP 429")
  process.env.EXA_API_KEY = "k"
  expect(say("Web search rate limited (HTTP 429)")).toContain("the user's Exa account")
  if (old === undefined) delete process.env.EXA_API_KEY; else process.env.EXA_API_KEY = old
})

test("a search brings short results, for the model on the phone", async () => {
  const { search } = await start()
  const hits = Array.from({ length: 9 }, (_, i) => ({ url: `https://a.b/${i}`, title: `T${i}`, published: Date.UTC(2026, 11, 8), content: "One sentence of the page. ".repeat(80) }))
  const text = search(hits)
  expect(text.match(/^## /gm)).toHaveLength(8)
  expect(text).toStartWith("## [T0](https://a.b/0)\nPublished: 2026-12-08\n\nOne sentence")
  expect(text).toContain("of the page. ..."); expect(text.length).toBeLessThan(8000)
  expect(search([{ url: "u", content: "x".repeat(2000) }]).length).toBeLessThan(950)
  expect(search(hits, "other")).toBe("as it was")
  expect(search([])).toBe("as it was")
})
