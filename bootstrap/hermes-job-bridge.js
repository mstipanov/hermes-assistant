/**
 * hermes-job-bridge
 *
 * Records what a Hermes-launched OpenCode job is doing, so the Hermes agent does not have to guess
 * or poll the OpenCode log: a job session (`ses-job-<job id>`) that finishes, fails, or blocks on a
 * question writes one small JSON file per session and appends one line to an event log.
 *
 *   ~/.hermes/state/opencode/sessions/<sessionID>.json   current state of that session
 *   ~/.hermes/state/opencode/events.jsonl                append-only history (tail it)
 *
 * It deliberately sends nothing to the phone: the same events already reach Marko through the
 * `opencode-notify` plugin (Telegram + deep link). This bridge is the agent-readable side.
 *
 * V2 plugin: the event stream comes from setup(ctx) -> ctx.event.subscribe, and the names differ
 * from V1 (form.created = the `question` tool, session.execution.succeeded = run finished).
 */

import { appendFile, mkdir, readFile, rename, writeFile } from "node:fs/promises"
import { homedir } from "node:os"
import { join } from "node:path"

const STATE = join(homedir(), ".hermes", "state", "opencode")
const SESSIONS = join(STATE, "sessions")
const EVENTS = join(STATE, "events.jsonl")
const JOBS = join(homedir(), ".hermes", "state", "jobs")

// The console addresses a server by base64url of its URL, padding stripped. A server without
// HERMES_OPENCODE_HOST has no console, so the bridge simply records no link.
function consoleLink(sessionID) {
  const host = (process.env.HERMES_OPENCODE_HOST || "").replace(/\/+$/, "")
  if (!host) return ""
  const key = Buffer.from(new URL(host).origin)
    .toString("base64")
    .replace(/=+$/, "")
    .replace(/\+/g, "-")
    .replace(/\//g, "_")
  return `${host}/server/${key}/session/${sessionID}`
}

function jobIdOf(sessionID) {
  const m = /^ses-job-(.+)$/.exec(sessionID || "")
  return m ? m[1] : null
}

async function writeAtomic(path, text) {
  const tmp = `${path}.tmp-${process.pid}`
  await writeFile(tmp, text, "utf8")
  await rename(tmp, path)
}

export default {
  id: "hermes-job-bridge",
  setup(rawCtx) {
    if (process.env.HERMES_JOB_BRIDGE === "off") return
    const ctx = rawCtx

    const g = globalThis
    const seen = g.__hermesJobBridgeSeen ?? (g.__hermesJobBridgeSeen = new Map())

    // One plugin instance exists per location and each subscribes to the same server-wide stream,
    // so the same logical event arrives several times. Collapse on a shared map.
    function once(key, windowMs) {
      const now = Date.now()
      const prev = seen.get(key) ?? 0
      if (now - prev < windowMs) return false
      seen.set(key, now)
      if (seen.size > 500) for (const [k, t] of seen) if (now - t > 120_000) seen.delete(k)
      return true
    }

    async function record(sessionID, state, extra) {
      const jobId = jobIdOf(sessionID)
      if (!jobId) return // only Hermes-launched jobs; interactive sessions are Marko's business
      const entry = {
        sessionID,
        jobId,
        state,
        at: new Date().toISOString(),
        link: consoleLink(sessionID),
        ...extra,
      }
      try {
        await mkdir(SESSIONS, { recursive: true })
        await writeAtomic(join(SESSIONS, `${sessionID}.json`), JSON.stringify(entry, null, 2) + "\n")
        await appendFile(EVENTS, JSON.stringify(entry) + "\n", "utf8")
      } catch (e) {
        console.error("[hermes-job-bridge] write failed", e)
        return
      }
      // A finished job's status file is the wrapper's to own; only annotate a still-running one so
      // the wrapper's own write at the end wins and nothing fights over it.
      try {
        const statusPath = join(JOBS, `${jobId}.json`)
        const job = JSON.parse(await readFile(statusPath, "utf8"))
        if (job.status === "running") {
          job.opencode_state = state
          job.opencode_at = entry.at
          job.opencode_link = entry.link
          if (extra.question) job.opencode_question = extra.question
          await writeAtomic(statusPath, JSON.stringify(job, null, 2) + "\n")
        }
      } catch {
        // No status file (a probe session, a job already cleaned up) is not an error.
      }
    }

    let titleCache = null
    async function titleOf(sessionID, location) {
      try {
        const info = await ctx.session.get({ sessionID }, { location })
        return info?.title ?? ""
      } catch {
        return ""
      }
    }

    // A question that is never answered is the failure mode worth seeing: OpenCode asks, the
    // non-interactive run cancels the form, and the session still ends as "succeeded". Track the
    // pending question per session so the final record can say "done, but it asked and got nothing".
    const pending = new Map()

    async function handle(raw) {
      const type = raw?.type
      const data = raw?.data ?? {}
      const location = raw?.location
      const sessionID = data?.sessionID ?? data?.form?.sessionID
      if (!sessionID || !jobIdOf(sessionID)) return

      if (type === "session.execution.started") {
        // A fresh execution after a question means it was answered (or the agent went on by itself).
        const p = pending.get(sessionID)
        if (p) p.pending = false
        return
      }

      if (type === "form.created") {
        const form = data.form ?? {}
        if (!once(`form:${form.id ?? sessionID}`, 300_000)) return
        const fields = (form.fields ?? []).map((f) => f.title ?? f.key).filter(Boolean)
        const question = [form.title, ...fields].filter(Boolean).join(" — ")
        pending.set(sessionID, { pending: true, question, at: new Date().toISOString() })
        await record(sessionID, "question", { question, title: await titleOf(sessionID, location) })
        return
      }

      if (type === "permission.asked") {
        if (!once(`perm:${data.id ?? sessionID}`, 300_000)) return
        const action = data.action ?? data.permission ?? "permission"
        const resources = (data.resources ?? data.patterns ?? []).join(", ")
        await record(sessionID, "permission", {
          question: `${action}${resources ? `: ${resources}` : ""}`,
          title: await titleOf(sessionID, location),
        })
        return
      }

      if (type === "session.execution.succeeded") {
        if (!once(`done:${raw?.id ?? sessionID}`, 120_000)) return
        const p = pending.get(sessionID)
        await record(sessionID, "done", {
          title: await titleOf(sessionID, location),
          ...(p?.pending ? { questionPending: true, question: p.question, questionAt: p.at } : {}),
        })
        return
      }

      if (type === "session.execution.failed" || type === "session.error") {
        const err = data.error
        const text = typeof err === "string" ? err : err?.message ?? err?.name ?? "execution failed"
        if (!once(`fail:${sessionID}:${text}`, 30_000)) return
        const p = pending.get(sessionID)
        await record(sessionID, "failed", {
          error: text,
          title: await titleOf(sessionID, location),
          ...(p?.pending ? { questionPending: true, question: p.question, questionAt: p.at } : {}),
        })
      }
    }

    const controller = new AbortController()
    void (async () => {
      try {
        for await (const event of ctx.event.subscribe({ signal: controller.signal })) {
          try {
            await handle(event)
          } catch (e) {
            console.error("[hermes-job-bridge] handler error", e)
          }
        }
      } catch (e) {
        if (!controller.signal.aborted) console.error("[hermes-job-bridge] event stream ended", e)
      }
    })()

    return () => controller.abort()
  },
}
