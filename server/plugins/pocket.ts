// opencode's instructions, cut down for the model on the phone: it reads a few hundred tokens a second and holds 32,768, and
// opencode sends 4,000 before the user has said a word. Models on other servers keep the full text.
const PHONE = "phone"
// Lines of a file that one read returns. opencode's own limit is 2,000, and a file of 1,165 took 99 seconds and half the context.
const LINES = 160
// The bridge puts this behind a text that the engine ended because it repeated itself (CUT in parse.ts).
const CUT = "[cut off here: the text went round in circles]"

// What Exa and others answer when no more searches are free. Their own words ("rate limited (HTTP 429)") tell a user nothing.
const USED_UP = /rate.?limit|too many requests|quota|HTTP 429|HTTP 402|out of credits/i
const NO_MORE = (own: boolean) =>
  `The web search did not run: ${own ? "the limit of the user's Exa account is used up" : "Exa's free searches are used up for now"}. Do not search again in this task. Go on with what you know, or open a page that you know with webfetch. Tell the user that searches come back later${own ? "" : ", or at once with an Exa key of their own under Settings, Web search"}.`

// What each result of a search may bring. Eight whole ones filled the 8,000 bytes of a tool's answer, 2,000 tokens or more, and
// opencode then cut out the middle ones. With only three or four results the model got dates wrong that were in the others.
const HITS = 8, LETTERS = 900
const shorter = (text: string, most: number) => {
  if (text.length <= most) return text
  const part = text.slice(0, most), end = Math.max(part.lastIndexOf("\n"), part.lastIndexOf(". ") + 1)
  return part.slice(0, end > most / 2 ? end : Math.max(part.lastIndexOf(" "), most / 2)).trimEnd() + " ..."
}
const found = (hits: { url: string; title?: string; content?: string; published?: number }[]) =>
  hits.slice(0, HITS).map((h) => `## [${h.title ?? h.url}](${h.url})${h.published ? `\nPublished: ${new Date(h.published).toISOString().slice(0, 10)}` : ""}${h.content ? `\n\n${shorter(h.content.replace(/[ \t]+/g, " ").replace(/\n\s*\n+/g, "\n"), LETTERS)}` : ""}`).join("\n\n")

const SAY: Record<string, { text: string; drop?: string[]; say?: Record<string, string> }> = {
  read: { text: "Read a file, or list a folder. Lines come with their number, which is not part of the file. Long files come in parts: use grep to find the part you need.", say: { path: "", offset: "First line, from 1", limit: `Lines, ${LINES} at most` } },
  write: { text: "Write a whole file. Makes missing folders.", say: { path: "", content: "" } },
  edit: { text: "Replace exact text in a file. oldString must occur once, unless replaceAll is true.", say: { path: "", oldString: "", newString: "", replaceAll: "" } },
  shell: { text: "Run a command with bash and return its output. Use background for servers and anything that does not end.", say: { command: "", workdir: "", timeout: "Milliseconds", background: "" } },
  glob: { text: "Find files by name, such as src/**/*.ts.", drop: ["hidden", "limit"], say: { pattern: "", path: "" } },
  grep: { text: "Search inside files with a regular expression.", drop: ["limit", "caseSensitive"], say: { pattern: "", path: "", include: "Such as *.py", literal: "" } },
  // Without the year here the model writes the years it was trained in ("best Qwen model 2024 2025 latest"), though the date is in its instructions.
  websearch: { text: "Search the web. Use it for anything recent or that you are not sure of. The current year is YEAR. Use this year when searching for recent information or current events.", say: { query: "" } },
  webfetch: { text: "Read a web page as text.", drop: ["timeout", "format"], say: { url: "" } },
  question: { text: "Ask the user to choose, when you cannot decide yourself." },
  todowrite: { text: "Keep the list of steps for work with three or more of them. Send the whole list each time.", },
  skill: { text: "Load the instructions of a skill.", say: { id: "" } },
  subagent: { text: "Give a separate task to another agent: explore (search only) or general.", drop: ["model", "sessionID"], say: { agent: "explore or general", description: "3 to 5 words", prompt: "" } },
}

const slim = (schema: any, words?: Record<string, string>, drop: string[] = []): any => {
  if (!schema || typeof schema !== "object") return schema
  if (Array.isArray(schema)) return schema.map((s) => slim(s))
  const { additionalProperties, exclusiveMinimum, maximum, minimum, minLength, minItems, ...rest } = schema
  if (rest.properties)
    rest.properties = Object.fromEntries(
      Object.entries(rest.properties).filter(([k]) => !drop.includes(k)).map(([k, v]: [string, any]) => {
        const p = slim(v)
        if (words && k in words) { if (words[k]) p.description = words[k]; else delete p.description }
        return [k, p]
      }),
    )
  if (rest.items) rest.items = slim(rest.items)
  return rest
}

const system = (cwd: string, date: string, rest: string) =>
  `You are a coding agent on the user's own phone, in a small Alpine Linux with bash, git, Python and Node. Install more with apk add. You work in ${cwd}. Today is ${date}.

- Do the work with your tools instead of describing it. Look at files before you change them, and run what you wrote.
- Never think in code comments. If you are not certain of a formula or an API, look it up with websearch first, or take a simpler method that you know by heart.
- Call several tools at once when they do not depend on each other, but read at most three files at once. You can only hold about 20,000 words, so finish with one thing before you open the next.
- Ask before you delete or overwrite something that you did not make.
- Answer briefly, in Markdown with formulas in LaTeX, and say plainly what did not work.${rest}`

const title = (text: string) => {
  const line = text.trim().split("\n")[0]!.replace(/[`*_#>]/g, "").replace(/\s+/g, " ").replace(/^(please|can you|could you|hey|hi|hello)[,!]?\s+/i, "").trim()
  const words = line.split(" ")
  let out = ""
  for (const w of words) { if ((out + " " + w).trim().length > 42) break; out = (out + " " + w).trim() }
  // Nothing should end in the middle of a thought.
  for (let last = ""; last !== out; ) { last = out; out = out.replace(/[\s.,:;!?-]+$/, "").replace(/\s+(?:a|an|and|as|at|by|for|from|in|into|is|it|my|of|on|or|so|that|the|then|this|to|which|with)$/i, "") }
  out ||= line.slice(0, 42)
  return out ? out[0]!.toUpperCase() + out.slice(1) : "New thread"
}
const plain = (m: any): string => (typeof m?.content === "string" ? m.content : (m?.content ?? []).filter((p: any) => p.type === "text").map((p: any) => p.text).join("\n"))

export default {
  id: "palmwright.pocket",
  setup: async (ctx: any) => {
    const here = new Set<string>() // The sessions whose model is on the phone.
    const shorten = (event: any) => {
      if (event.sessionID) here.add(event.sessionID)
      const all = event.system.map((s: any) => s.text).join("\n")
      // The user's own instruction files stay, and so does the list of skills if there is one.
      const own = event.system.flatMap((s: any) => (s.metadata?.experimental?.instructions ?? []).filter((x: any) => /agents|claude|context|instruction/i.test(x.key) && !/environment|date/i.test(x.key)).map((x: any) => x.text))
      // Two skills come with opencode and are about itself.
      const listed = (all.match(/<available_skills>[\s\S]*?<\/available_skills>/)?.[0] ?? "").replace(/\s*<skill>\s*<id>(?:opencode|report)<\/id>[\s\S]*?<\/skill>/g, "")
      const skills = listed.includes("<skill>") ? listed : undefined
      const cwd = all.match(/Working directory: (.+)/)?.[1] ?? "/root"
      const date = all.match(/Today's date: (.+)/)?.[1] ?? new Date().toDateString()
      const year = date.match(/\b20\d\d\b/)?.[0] ?? `${new Date().getFullYear()}`
      event.system.splice(0, event.system.length, { type: "text", text: system(cwd, date, [...(skills ? [skills] : []), ...own].map((t) => `\n\n${t}`).join("")) })
      if (!event.tools) return
      for (const [name, tool] of Object.entries<any>(event.tools)) {
        const say = SAY[name]
        if (name === "execute" && !ctx.options?.codemode) delete event.tools[name]
        else if (name === "skill" && !skills) delete event.tools[name]
        else if (say) event.tools[name] = { ...tool, description: say.text.replace("YEAR", year), input: slim(tool.input, say.say, say.drop) }
      }
    }
    await ctx.session.hook("context", shorten, { providerID: PHONE })
    await ctx.session.hook("generate", shorten, { providerID: PHONE })
    await ctx.session.hook("compaction", shorten, { providerID: PHONE }) // The same start as the chat, so that the engine need not read it again.
    // A small model can go round in circles for ever: it once replaced a line with itself forty times, and wrote a file with the
    // same missing bracket again and again. So a call that cannot give anything new is not made. It gets advice for an answer, and
    // after some of them the order to stop. All is forgotten with the user's next message.
    type Seen = { times: number; failed: boolean; result?: string }
    const state = new Map<string, { asked: number; seen: Map<string, Seen>; refused: number }>()
    const CHANGES = new Set(["edit", "write", "patch"])
    await ctx.session.hook("context", (event: any) => {
      const asked = event.messages.filter((m: any) => m.role === "user").length
      if (state.get(event.sessionID)?.asked !== asked) state.set(event.sessionID, { asked, seen: new Map(), refused: 0 })
    }, { providerID: PHONE })
    await ctx.tool.hook("execute.before", (event: any) => {
      if (!here.has(event.sessionID)) return
      if (event.tool === "read") event.input = { ...event.input, limit: Math.min(event.input?.limit || LINES, LINES) }
      const now = state.get(event.sessionID)
      if (!now) return
      const call = event.tool + JSON.stringify(event.input), seen = now.seen.get(call)
      // Half a file would look like a finished one, and the model would write it again, and the same circle with it.
      if (call.includes(CUT)) {
        if ((now.refused += 2) > 5) throw new Error("You went round in circles again. Do not call any more tools. Tell the user what you tried, and what you could not solve.")
        throw new Error("Nothing was done. You repeated yourself, so your text was cut off. Leave that line out and do not explain in comments. If you do not know the formula or the exact name, look it up with websearch, or take a simpler method.")
      }
      if (!seen) { now.seen.set(call, { times: 0, failed: false }); return }
      if (!(CHANGES.has(event.tool) ? seen.times > 0 : seen.failed || seen.times > 2)) return
      if (++now.refused > 5) throw new Error("You are going round in circles. Do not call any more tools. Tell the user what you did, and what you could not solve.")
      throw new Error(CHANGES.has(event.tool)
        ? "This is exactly what you wrote before, so the same mistake is still in it. Write the difficult line in another way: split it into two or three short lines, with a variable for each part and few brackets."
        : "You have made exactly this call before, and the result was the same. Change something first, or try another way.")
    })
    await ctx.tool.hook("execute.after", (event: any) => {
      if (event.tool === "websearch" && event.status === "error" && USED_UP.test(event.error?.message ?? "")) event.error = { message: NO_MORE(!!process.env.EXA_API_KEY) }
      if (event.tool === "websearch" && event.status === "completed" && here.has(event.sessionID) && Array.isArray(event.result?.output) && event.result.output.length)
        event.result = { ...event.result, content: [{ type: "text", text: found(event.result.output) }] }
      const seen = state.get(event.sessionID)?.seen.get(event.tool + JSON.stringify(event.input))
      if (!seen) return
      const result = event.status === "error" ? "" : JSON.stringify(event.result?.content ?? event.result) // What the model reads. The rest also holds the time that it took.
      seen.times = CHANGES.has(event.tool) || result === seen.result ? seen.times + 1 : 1 // A program may say something else the next time.
      seen.failed = event.status === "error", seen.result = result
    })
    // The first line says enough, and naming a chat would cost the model a second start.
    await ctx.session.hook("title", (event: any) => {
      const first = plain(event.messages.find((m: any) => m.role === "user"))
      event.result = title(first.match(/<(?:message|conversation)>\n?([\s\S]*?)<\/(?:message|conversation)>/)?.[1] ?? first)
    }, { providerID: PHONE })
  },
}
