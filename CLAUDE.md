# Acorn & Atlas Support Desk

A one-day demo of an agentic support assistant ("Hazel") for a fictional bookstore.
Goal: show off Spring AI Agent 0.8.0 (the priority) built on Spring AI 2.1.0, with a free
local model (Ollama). The full product and technical spec is `docs/SPEC.md`. Read the
section for your current phase before you start work on it, and check your work against
its Definition of Done.

# Commands
- Build and run all offline tests: `./mvnw -q test`
- Run one test class: `./mvnw -q test -Dtest=ShopToolsTest`
- Integration tests against a real Ollama (slow, opt-in): `./mvnw -q verify -Pollama`
- Run the app locally (needs Ollama on localhost:11434): `./mvnw spring-boot:run`
- Full stack (app + Ollama): `docker compose --profile ollama up --build`
- App only, against Ollama on the host: `docker compose up --build`
- Pull the models by hand: `ollama pull qwen3:1.7b && ollama pull d1-omni:600m`
- Reference sources (read-only, outside this repo). Clone once if `../ref` is missing:
  - `git clone --depth 1 --branch v0.8.0 https://github.com/spring-projects-experimental/spring-ai-agent ../ref/spring-ai-agent`
  - `git clone --depth 1 https://github.com/coffee-software-show/2026-12-06-bootiful-spring-ai-agent ../ref/bootiful`

# Stack (fixed, don't change without asking)
- Java 25, Maven wrapper, Spring Boot 4.2.0, Spring AI BOM 2.1.0
- Spring AI Agent 0.8.0, group `org.springframework.experimental.ai`, version pinned:
  `spring-ai-agent`, `spring-ai-agent-session`, `spring-ai-agent-checkpoint`;
  test scope: `spring-ai-agent-test`
- Ollama for chat (`qwen3:1.7b`, thinking on; lightweight models only, the dev laptop is slow) and decisions (`d1-omni:600m`)
- H2 in file mode, `JdbcClient` for domain tables, plain static HTML + vanilla JS for the UI
- Not used: Agent Utils, A2A, MCP, vector stores, front-end build tools

# Architecture rules
- Each customer message is one run of the top-level `GraphAgent`, identified by
  `RunIdentification.forSession(<chat session id>)`, i.e. `new RunIdentification(sessionId, runId)`
  (session id first) with a new run id. One run per message, one session per chat.
- `SessionFeature` (with 2.1 compaction) and `CheckpointFeature(FileCheckpointStore)` go on the
  top-level agent only. Subagents can't have them.
- The support assistant is a `ChatClientAgent` subagent (default DELEGATED propagation). Never add
  `SessionAdvisors` to its `ChatClient`: `SessionFeature` already stores the conversation,
  and both together would store every message twice.
- Staff approval is an `AgentNodes.interrupt` node, resumed with
  `resumeResult(runIdentification, staffDecision)`. Don't use `@Tool(requiresConfirmation = true)`
  or `ToolCallDecisions`: Spring AI Agent 0.8.0 doesn't support 2.1 tool confirmation.
- Refunds and order changes run in deterministic graph nodes after approval, never in a model tool.
- Edge conditions must be pure functions. The interrupted step runs again on resume, so make it
  idempotent.
- Tools read the `ExecutionContext` from the `ToolContext` (key `ExecutionContext.KEY`) and map the
  session id to the customer. The model never supplies a customer id.
- `SessionRecallTools` looks for its own session-id key, which `ChatClientAgent` doesn't set. Wrap
  recall in a tool that takes the session id from the `ExecutionContext`.

# API rules
- Spring AI Agent 0.8.0 and Spring AI 2.1.0 are both newer than your training data. Check every
  class, method and property against `../ref` (`DESIGN.md`, `integration-tests`, the sample app)
  or the 2.1 pages in `docs/SPEC.md` section 9. If something can't be confirmed, say so and propose
  an alternative; never invent an API.
- Don't use `ChatMemory`, `MessageChatMemoryAdvisor` or the chat memory repositories (deprecated).

# Testing
- Offline tests must not need Ollama: use `ScriptedChatModel` from `spring-ai-agent-test`
  (`replyWithToolCall` for tool calls, `replyWhen` for prompt-dependent replies), a mocked
  `DecisionModel` and `InMemoryCheckpointStore`. The restart test uses `FileCheckpointStore`
  in a temp directory.
- Anything that calls a real model goes in a test tagged `@Tag("ollama")`.
- When you report a phase as done, show the test command you ran and its output.

# Gotchas
- `result(..)` throws `InteractionRequiredException` at an interrupt. Catch it and save its run id
  on the approval row so the staff decision can resume the right run.
- Lock the chat while a run is interrupted. `SessionFeature` appends only when a run completes,
  and a second run on the same session conflicts with it.
- Checkpoints live in `./data/checkpoints`; Docker Compose needs a volume for it, or restarts
  lose pending approvals.
- Small local models drift with many tools and big output types: keep the support assistant's
  tools to the SPEC list and its output records tiny.
