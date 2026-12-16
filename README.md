# ai-service-kit

Four problems that show up in almost every LLM-backed service, solved in
isolation so the trade-offs are visible: **streaming fan-out**, **rate
limiting**, **tag matching**, and **the query that was fine until the table
grew**. Each one is small, dependency-light, and has a test that fails if the
reasoning behind it is wrong.

Nothing here is a framework. It is the code I would want to be handed when
joining a team that already has one.

```
stream/     SSE chunking, bounded pool, cancellation
ratelimit/  fixed-window Lua, two-dimension login rule, fail-open policy
tag/        validate -> exact -> similarity, three review actions
sql/        JSON predicate vs generated column, with measured numbers
```

## Run it

```bash
mvn test                       # 23 unit tests, no Redis, no network
mvn spring-boot:run            # http://localhost:8080

# streaming
curl -N 'http://localhost:8080/api/chat/stream?prompt=黄疸怎么办'

# tag matching: one alias, one near-miss, one invented evidence id
curl -s -X POST localhost:8080/api/tags/match \
  -H 'Content-Type: application/json' -d '{
    "evidenceIds": ["E_001","E_002","M_001"],
    "suggestions": [
      {"name":"肚子胀",     "confidence":0.92,"evidenceIds":["M_001"]},
      {"name":"新生儿黄疸日常护理","confidence":0.71,"evidenceIds":["E_002"]},
      {"name":"脐带护理",   "confidence":0.99,"evidenceIds":["E_999"]}
    ]}'
```

The rate-limit demo needs Redis; without it, start with
`--demo.rate-limit.store=memory`.

---

## 1. Streaming

**The problem.** A model reply arrives token by token over 5–20 seconds. Three
things go wrong when that is wired naively:

1. Every token becomes an SSE event. 300 tokens = 300 round trips of a few
   bytes each, and the browser re-renders constantly.
2. The generation loop runs on the servlet thread. Tomcat has 200 of them;
   twenty concurrent chats quietly remove 10% of the server's capacity from
   every other endpoint.
3. The client closes the tab. Nobody tells the generation loop, which keeps
   calling the model and burning quota into a dead socket.

**The shape of the fix.**

`StreamChunker` decides when a growing buffer becomes an event. Two triggers,
whichever fires first:

- `flushChars` (128) characters are buffered, **or** `flushIntervalMs` (80) has
  passed since the previous chunk. The interval is what keeps a slow model
  feeling alive: without it a 200-character reply at 15ms per token shows
  nothing for three seconds and then dumps everything at once.
- Nothing is ever split across a boundary: an unterminated ` ``` ` fence holds
  back everything from the fence onward until it closes, and the last
  `holdbackChars` (12) are withheld as cheap insurance against cutting through
  a Markdown link or an inline span. A split inside a code fence is visible
  corruption; 12 characters of latency costs nothing.

A reply shorter than the holdback window is not stranded: the holdback only
applies while there is a tail worth protecting, so short answers drain as soon
as a trigger fires rather than waiting for the stream to end.

`StreamingChatService` owns a separate pool — 4 core, 16 max, 500 queued,
`CallerRunsPolicy`. The last part matters: when the queue is full, the caller
runs the task instead of the pool dropping it, which turns overload into
back-pressure rather than lost requests. The generation loop checks a
completion flag on every token, so a disconnect stops the work.

`StreamChunker` has no Spring and no I/O, which is why the fence and holdback
rules are tests instead of an integration harness.

**What I would change at higher volume.** One SSE connection per tab does not
scale past a few thousand concurrent streams regardless of chunking; that is
when an event gateway or WebSocket multiplexing with a separate fan-out tier
earns its complexity. Below that, this is the whole fix.

## 2. Rate limiting

**The problem.** `INCR` then `EXPIRE` as two calls is a race: if the process
dies between them the key never expires, and that account is locked out
permanently. The Lua script in `lua/fixed_window.lua` does both in one round
trip, and self-heals a key that somehow lost its TTL.

**Two dimensions, checked in order.** Account first, then IP. A credential
stuffing run rotates IPs freely, so IP-only limits are trivially sidestepped;
per-account limits burn the attacker's budget for the account they actually
want. The IP dimension stays as a cheap backstop against one host spraying many
accounts. Both checks run **before** the password lookup, so a saturated limiter
never reaches the database — which is the entire point of limiting a login
endpoint.

**Fail open or fail closed.** This is the decision worth arguing about, and the
code makes it a property (`demo.rate-limit.fail-open`) rather than an accident.
For a login endpoint on a low-traffic product, locking every user out because
Redis hiccuped is worse than letting some traffic through: availability of the
login page is the thing you cannot trade away. A different endpoint — one
protecting an expensive downstream — should set `false` and fail closed.

**Known limit.** A fixed window lets an attacker send 2x the limit across a
window boundary. The alternative, a sliding window log, needs per-hit storage;
for this class of endpoint the burst is bounded and the extra Redis writes are
not worth it. Worth stating out loud rather than pretending it does not exist.

## 3. Tag matching

**The problem.** A model returns proposed tags with evidence ids. Three things
can go wrong, in increasing order of subtlety:

1. It cites an evidence id nobody gave it. This is the same failure mode as
   prompt injection — the model is asserting a fact from outside its input —
   and it must be rejected before any similarity scoring happens.
2. A tag is a spelling variant of a dictionary word (`肚子胀` vs `肠胀气`). The
   alias list handles this deterministically; fuzzy matching should not be asked
   to.
3. A tag is genuinely close but not identical. One threshold is not enough: too
   low and the dictionary fills with junk, too high and a reviewer wades through
   obvious misses. Hence two cutoffs — `autoMatchAt` 0.79 accepts, `reviewFrom`
   0.50 queues for review, below that it stays new vocabulary for a human.

**Why character bigrams instead of embeddings.** Because every score can be
shown next to the two strings it compared, and a 1536-dimension vector cannot.
It is also dependency-free, which keeps the demo runnable offline. It is
explicitly *not* a semantic matcher: `肚胀` and `腹部不适` share no characters
and only match through the alias list. That limitation is in the class comment
rather than hidden.

**The three review actions are not symmetric,** and the asymmetry is the design:

- **Approve** — the word joins the dictionary, `use_count` grows, and pending
  suggestions that were waiting on it are re-evaluated.
- **Reject** — only the pending row's status changes. The caregiver's existing
  tags are untouched: the model was wrong, the user was not retagged.
- **Merge** — the source word is soft-deleted, target tags are rewritten to the
  canonical name, and a correction row records both sides so the change is
  explainable a year later.

`ReviewWorkflow` is a pure state transition, which is why those rules are tested
without a database.

## 4. The query that was fine until the table grew

`sql/index_tuning.sql` builds a 99k-row table and
walks through the measurements:

| plan | time | rows examined |
|---|---|---|
| `payload->>'$.eventType'` predicate, full scan | 484 ms | 98,724 |
| same predicate, plus a 4-column composite index | 512 ms | 98,724 |
| virtual generated column + `(type, time, content)` index | 90 ms | 6,668 |

The middle row is the trap. The index was built on real columns, but the query
was still filtering through `payload->>'$.eventType'`, so the index could not be
used — MySQL must evaluate the extraction per row before it can compare. The
512 ms measures "an index exists and the predicate did not change", not "this
index is badly chosen". The cheapest fix in that situation is to rewrite the
query against the columns that already exist; the generated column is the fix
when the field genuinely has no column of its own.

Where an index *is* used, the leading column decides everything. `created_at` (a
range) first turns the range into "scan everything newer than the cutoff", so
`event_type` (equality, few distinct values) first and `created_at` second is
what the optimizer can actually walk.

Virtual generated columns work here because the value is computed on read from
the JSON document — no backfill, no extra storage, and existing inserts keep
working without knowing the column exists.

---

## What is deliberately missing

No database, no model provider, no auth, no Docker. Each of those would add
setup without adding anything to the four problems. The seams are real:
`TokenSource` is one interface away from a provider adapter, `TagDictionary` is
one method away from a table, and `RateLimiter` has two implementations so the
policy can be tested without an outage.

## License

MIT.
