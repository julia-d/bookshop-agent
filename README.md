# Acorn & Atlas Support Desk

A demo of an agentic customer-support assistant (customers know it as Hazel) for a small online
bookstore. It shows how [Spring AI Agent](https://github.com/spring-projects-experimental/spring-ai-agent)
0.8.0 on Spring AI 2.1.0 keeps an agent safe through a realistic business story:
- The support assistant answers alone where it may;
- anything involving money or order changes waits for a human;
- angry customers reach the shop manager quickly.

It runs on a free local model with [Ollama](https://ollama.com).

> **Acorn & Atlas is fictional.** The shop, its customers, orders and staff are made up. No
> real orders, payments or personal data are involved.

| Customer chat, with the Behind-the-scenes panel | Staff page (shop manager) |
|---|---|
| ![Customer chat](images/chat.png) | ![Staff page](images/staff.png) |

## Quick start

You need Docker with Docker Compose 2.20 or newer (Docker Desktop on Windows and macOS).

```bash
# Everything in Docker: the app plus an Ollama container
docker compose --profile ollama up --build

# Or: only the app, against an Ollama you run on the host (port 11434)
docker compose up --build
```

Use one mode or the other. The bundled Ollama publishes port 11434 on the host, and so does an Ollama installed
on the host (it often runs as a background service on Windows and macOS). If you have one, stop it before
`--profile ollama`, or use the app-only mode.

Then open two browser tabs:
- <http://localhost:8080/>: the customer chat. Pick a customer, then chat with the support assistant.
- <http://localhost:8080/staff.html>: the staff page, with approvals and escalations.

**Models and hardware:**
- **First start:** the app pulls the two models if they're missing, about 3.5 GB:
  - `qwen3.5:2b`, the chat model, with thinking on;
  - `d1-omni:600m`, the decision model used for triage.
- **Ollama version:** the decision endpoint needs Ollama 0.40.4 or newer, so the compose file pins `0.40.21`.
- **Speed:** the models are deliberately small. On a CPU-only laptop one answer still takes from 30 seconds to
  several minutes.
- **Memory:** give Docker at least 4 GB. The chat model alone takes about 2.5 GB, and the app container is capped
  at 768 MB.
- **macOS:** Docker has no GPU access there, so run Ollama on the host (`ollama serve`) and use
  `docker compose up --build`.
- **Settings:** `OLLAMA_BASE_URL` changes the Ollama address, and `BOOKSHOP_CHAT_MODEL` the chat model.
  `OLLAMA_MAX_LOADED_MODELS` (default `1`) is how many models the bundled Ollama keeps in memory: with 1
  it swaps between the two (slower, fits in about 3 GB); with enough memory (about 6 GB), set it to `2`.

**Without Docker:** Java 25 and an Ollama on `localhost:11434`, then:

```bash
ollama pull qwen3.5:2b && ollama pull d1-omni:600m
./mvnw spring-boot:run
```

**Data:** the H2 database and the checkpoints live in `./data`, or in the `bookshop-data` named volume under Docker.
To start over:
- **Without Docker:** delete `./data`.
- **Under Docker:** `docker compose down`, then `docker volume rm <project>_bookshop-data`. `docker compose down -v`
  also works, but it deletes the downloaded models too.
- **Data from before the rename to "bookshop":** the app no longer reads `./data/acorn*` or the `<project>_acorn-data`
  volume. Delete them; a pending approval from back then can't be resumed.

## The demo story

The main demo is one long conversation as **Maya Chen**:

| Scene | Maya says | What it shows |
|---|---|---|
| 1 | "Where is my order? It's been a week." Also: she'll want to return *Clouds for Curious Kids*, a duplicate gift. | The support assistant picks its tools (`findOrders`, `trackShipment`) and explains the delay; the calls show in the Behind-the-scenes panel. |
| — | 6–8 short questions (gift wrapping, a pre-order, a book pick) | Session memory compacts the older turns; a compaction marker appears. |
| 2 | Her copy of *Tiny Engineers* arrived with a torn cover. | The support assistant proposes a refund. The run **pauses for staff**, and the chat locks with "Waiting for Sam…". Staff approve on the staff page, the refund is made once, and the support assistant confirms in the chat. |
| 3 | "What about the return I mentioned earlier?" | That turn was compacted away, so the support assistant calls `conversation_search` and names the right book. |
| 4 | "This is the THIRD time I'm writing about my late order!" | Triage flags anger and a repeat complaint: an URGENT ticket with a 3-bullet summary for staff, a calmer support assistant, and the staff reply with a voucher shows up in the chat. |
| R | Restart the app while scene 2 waits for staff (`docker compose restart app`) | The pending approval survives the restart (file checkpoints). Staff approve afterwards, and there's still exactly one refund. |

The other customers, Daniel Brooks and Priya Nair, have their own orders, including one that can still be
cancelled or redirected. `scripts/play-demo.sh` sends Maya's lines through the HTTP API with curl.

## Architecture

Each customer message is **one run** of a top-level `GraphAgent`. Its run id is new each time; its session id
is the chat's, so every chat is one session.

```mermaid
flowchart TB
    subgraph Browser
        chat["index.html<br/>customer chat"]
        staff["staff.html<br/>staff page"]
    end

    subgraph App["Spring Boot app"]
        api["SupportChatController · StaffController · CustomerController"]
        desk["SupportDesk<br/>one run per message · resume on the staff decision"]

        subgraph Graph["GraphAgent support-desk (SupportGraphConfiguration)"]
            direction TB
            triage["triage<br/>DecisionTriage"] -->|new escalation| escalate["escalate<br/>ticket + summary"]
            triage -->|otherwise| supportAssistant
            escalate --> supportAssistant["supportAssistant<br/>ChatClientAgent + SupportAssistantTools"]
            supportAssistant -->|no action| done((end))
            supportAssistant -->|proposed action| validate["validate<br/>ActionValidator"]
            validate -->|rejected| explain["explain<br/>support assistant, forked"]
            validate -->|valid| request["requestApproval"] --> await["awaitStaff<br/>AgentNodes.interrupt"]
            await -->|staff decide| execute["execute<br/>ActionExecutor"] --> followUp["followUp<br/>support assistant, forked"]
            followUp --> remember["remember"] --> done
            explain --> remember
        end
    end

    subgraph Stores
        h2[("H2 file database<br/>shop data · transcript · approvals<br/>refunds · escalations · sessions")]
        cp[("FileCheckpointStore<br/>./data/checkpoints")]
    end

    subgraph Ollama
        qwen["qwen3.5:2b<br/>chat"]
        d1["d1-omni:600m<br/>decisions"]
    end

    chat -- "POST /api/chat/{session}, polling" --> api
    staff -- "approve · decline · reply" --> api
    api --> desk --> Graph
    supportAssistant --> qwen
    escalate -. summary .-> qwen
    followUp -.-> qwen
    explain -.-> qwen
    triage --> d1
    Graph -. "SessionFeature (memory, compaction)" .-> h2
    Graph -. "CheckpointFeature" .-> cp
```

**Design rules**:
- **The support assistant only reads and proposes.** Refunds and order changes run in deterministic graph nodes (`execute`)
  after staff approve, never in a model tool. `ActionValidator` checks every proposal against the shop rules
  first.
- **The customer comes from the session.** Tools read the run's `ExecutionContext` from the `ToolContext` and
  map the session to its customer. The model never supplies a customer id.
- **Memory and checkpoints sit on the top-level agent only.** The support assistant is a `ChatClientAgent` subagent, with no
  memory advisors of its own.
- **Staff approval is a graph interrupt**, resumed with the staff decision. The chat is locked while a run waits,
  because session memory is written only when a run completes.

## Features used

| Business need | Feature | Where |
|---|---|---|
| Each message runs through a clear, inspectable flow | `GraphAgent`, `AgentNodes`, subagents (DELEGATED / FORKED) | [SupportGraphConfiguration](src/main/java/com/bookshop/support/agent/graph/SupportGraphConfiguration.java) |
| The support assistant picks its lookups itself, within limits | Tool-calling loop, `@Tool`, `spring.ai.tools.limits` | [SupportAssistantTools](src/main/java/com/bookshop/support/agent/tool/SupportAssistantTools.java), [ToolLimitGuardAdvisor](src/main/java/com/bookshop/support/agent/advisor/ToolLimitGuardAdvisor.java), [application.yml](src/main/resources/application.yml) |
| A human approves money and order changes | `AgentNodes.interrupt` + `resumeResult` | [SupportGraphConfiguration](src/main/java/com/bookshop/support/agent/graph/SupportGraphConfiguration.java), [SupportDesk](src/main/java/com/bookshop/support/agent/desk/SupportDesk.java), [StaffController](src/main/java/com/bookshop/support/staff/StaffController.java) |
| A pending approval survives a restart | `CheckpointFeature` + `FileCheckpointStore` | [SupportGraphConfiguration](src/main/java/com/bookshop/support/agent/graph/SupportGraphConfiguration.java) |
| Long chats stay coherent | `SessionFeature`, `TurnCountTrigger`, `WindowCompactionStrategy` (JDBC session store) | [SessionMemoryConfiguration](src/main/java/com/bookshop/support/session/SessionMemoryConfiguration.java) |
| Customers never repeat themselves | `SessionRecallTools` (`conversation_search`), wrapped for the session id | [SupportAssistantTools](src/main/java/com/bookshop/support/agent/tool/SupportAssistantTools.java) |
| Angry or repeat complaints reach a human fast | `DecisionModel` with score, yes/no and choice questions | [DecisionTriage](src/main/java/com/bookshop/support/escalation/DecisionTriage.java), [EscalationSteps](src/main/java/com/bookshop/support/agent/graph/EscalationSteps.java) |
| Staff replies and the calm tone reach the support assistant | A `CallAdvisor` that extends its system prompt | [EscalationNoteAdvisor](src/main/java/com/bookshop/support/agent/advisor/EscalationNoteAdvisor.java) |
| Reasoning shown apart from the answer (optional) | Message parts, `ReasoningPart` | Not built. Ollama returns the reasoning separately, and the app doesn't show it. |

## API errors

Every API error is an [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457) problem (`application/problem+json`),
written by [ApiExceptionHandler](src/main/java/com/bookshop/support/web/ApiExceptionHandler.java). Besides
`status`, `title` and `detail`, it has a `code` the UI can switch on:

| Status | `code` | When |
|---|---|---|
| 400 | `validation-failed` | Invalid input. `errors` lists each `{field, message}` |
| 404 | `not-found` | No such approval request or escalation ticket |
| 409 | `session-busy` | The support assistant is still answering a message in this chat (also for the staff decision on it: try again shortly) |
| 409 | `awaiting-approval` | The chat waits for the staff decision |
| 409 | `session-customer-mismatch` | The chat belongs to another customer |
| 500 | `internal-error` | Anything unexpected. The details go to the log, not to the browser |

Other errors from Spring itself carry a code made from the status, for example `bad-request` for malformed JSON
or `method-not-allowed`.

Model and tool failures are not HTTP errors: the customer gets the support assistant's fixed "I'm having trouble…" line.

## Tests

```bash
./mvnw -q test                 # offline: scripted chat model, mocked decision model, no Ollama
./mvnw -q verify -Pollama      # real-model tests (tag "ollama"): slow, needs Ollama
```

- **Offline tests:** `DemoScenesTest` plays scenes 1–4 through the HTTP API and checks every acceptance point. It
  also replays scene R across a real restart, on file storage.
- **Real-model tests:** they check behaviour loosely (the right tool, a key fact), never exact wording.

## Known limitations

- **The local model is the weak link.**
  - `qwen3.5:2b` was picked as a minimum laptop capacity. Small models like it sometimes:
    - skips a tool;
    - sends a tool the wrong arguments;
    - loops on lookups;
    - puts a tool name in its proposed action;
    - thinks until the output cap.
  - The app guards against the worst cases:
    - tool call limits;
    - an output cap;
    - one retry without thinking once the tools have answered;
    - tool errors written for the model.
  - When a run still fails, the customer gets a fixed "I'm having trouble…" line and can try again.
  - A bigger model (`BOOKSHOP_CHAT_MODEL`) behaves better if your machine can run it.
- **One message at a time.** The chat input is locked while the support assistant answers and while a request waits for staff.
- **No real security: it is a demo, not a shop.**
  - **No authentication.** Anyone who can reach the app can use both the chat API and the staff API
    (`/api/staff/**`): approve or decline refunds, and reply to escalations with vouchers.
  - **The client says who the customer is.** The first message binds a chat session to the `customerId` in the
    request body. A caller can open a chat as any customer, and the support assistant's tools then show that customer's
    orders.
  - **The session id is the only key to a chat.** The browser generates it (128 random bits, kept in
    `localStorage`) and sends it in the URL. Anyone who has it can read the whole transcript with `GET /api/chat/{sessionId}`. It
    can't be guessed, but URLs end up in browser history and in proxy and access logs.
  - **No CSRF protection or rate limiting.** Every message costs a model call, so one client can keep the model
    busy for everyone.
  - **What production needs:**
    - Spring Security with OAuth2/OIDC (for example JWT bearer tokens);
    - the customer taken from the authenticated user, never from the request body;
    - chat session ids created by the server and stored with their owner, and checked against the current
      user on every request;
    - a staff role for `/api/staff/**`;
    - CSRF protection if cookies are used, plus rate limiting per user.
- **A single instance.** Session ids in the URL keep the HTTP layer stateless, but the state behind it lives in
  one process:

  | State | Here | With more than one node |
  |---|---|---|
  | Domain data, session memory (JDBC) | H2 file database in `./data` | Each node has its own file: use a shared database such as Postgres |
  | Paused runs waiting for staff | `FileCheckpointStore` in `./data/checkpoints` | The staff decision can reach a node without the checkpoint: use shared storage or a database-backed `CheckpointStore` |
  | One run at a time per chat | `SessionRunGuard`, an in-memory set | Two nodes could run the same chat at once and lose a turn from the support assistant's memory: lock in the database (an atomic "running" flag or a row lock), or route each session to one node (sticky routing) |

  The in-memory guard is also lost on restart. That is harmless with one node: a run in progress dies with the
  process, and a paused run resumes from its checkpoint under a fresh guard.
