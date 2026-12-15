// The customer chat (SPEC 6.9): one session per chat, polled every 2 s so the support assistant's
// follow-up and staff replies appear without a reload.

const STORAGE_KEY = 'bookshop.chat';
const POLL_MS = 2000;

const ui = {
  customer: document.getElementById('customer'),
  transcript: document.getElementById('transcript'),
  banner: document.getElementById('banner'),
  notice: document.getElementById('notice'),
  composer: document.getElementById('composer'),
  text: document.getElementById('text'),
  send: document.getElementById('send'),
  sessionInfo: document.getElementById('session-info'),
  turns: document.getElementById('turns'),
  systemNotes: document.getElementById('system-notes'),
};

const state = {
  customerId: null,
  sessionId: null,
  customers: [],
  chat: null,
  sending: false,
  rendered: '',
};

function save() {
  localStorage.setItem(STORAGE_KEY, JSON.stringify({ customerId: state.customerId, sessionId: state.sessionId }));
}

/**
 * A random session id. crypto.randomUUID only exists in a secure context (https or localhost);
 * opened over plain http by another host name, fall back to getRandomValues.
 */
function randomId() {
  if (crypto.randomUUID) return crypto.randomUUID();
  return Array.from(crypto.getRandomValues(new Uint8Array(16)), (b) => b.toString(16).padStart(2, '0')).join('');
}

/** A new chat for the picked customer (SPEC 6.4: changing the customer starts a new session). */
function newSession(customerId) {
  state.customerId = customerId;
  state.sessionId = randomId();
  state.chat = null;
  state.rendered = '';
  save();
}

function customerName(id) {
  return state.customers.find((customer) => customer.id === id)?.name ?? id;
}

function showNotice(text, isError = false) {
  ui.notice.hidden = !text;
  ui.notice.textContent = text || '';
  ui.notice.classList.toggle('error', isError);
}

let latestRequest = 0;

/** Reads the chat. Only the newest request's answer counts: a slow poll can't undo a newer one. */
async function refresh() {
  if (!state.sessionId) return;
  const sessionId = state.sessionId;
  const request = ++latestRequest;
  const chat = await fetchJson(`/api/chat/${sessionId}`);
  if (request !== latestRequest || sessionId !== state.sessionId) return;
  state.chat = chat;
  render();
}

function render() {
  const chat = state.chat ?? { transcript: [], awaitingApproval: false, escalated: false, memory: { eventCount: 0, compactions: [] } };
  const signature = [chat.transcript.length, chat.awaitingApproval, chat.escalated, chat.memory.eventCount,
    chat.memory.compactions.length, state.sending].join('|');
  const locked = state.sending || chat.awaitingApproval;
  ui.banner.hidden = !chat.awaitingApproval;
  ui.text.disabled = locked;
  ui.send.disabled = locked;
  // A reply in flight belongs to this chat: no switching customer until it's back
  ui.customer.disabled = state.sending;
  if (signature === state.rendered) return;
  state.rendered = signature;
  renderTranscript(chat);
  renderBehindTheScenes(chat);
}

function renderTranscript(chat) {
  const visible = chat.transcript.filter((entry) => entry.author !== 'SYSTEM');
  // Compaction markers sit in the transcript at the time they happened
  const items = [
    ...visible.map((entry) => ({ at: entry.createdAt, node: bubble(entry) })),
    ...chat.memory.compactions.map((at) => ({
      at,
      node: el('div', { className: 'marker' }, `Hazel's memory was compacted · ${timeOf(at)}`),
    })),
  ].sort((a, b) => new Date(a.at) - new Date(b.at));

  const nodes = items.map((item) => item.node);
  if (state.sending) {
    nodes.push(el('div', { className: 'bubble support_assistant typing' }, 'Hazel is looking into it…'));
  }
  if (nodes.length === 0) {
    nodes.push(el('p', { className: 'empty' },
      `Hello ${customerName(state.customerId)}! Ask Hazel about your orders, shipping, returns or a good book.`));
  }
  ui.transcript.replaceChildren(...nodes);
  ui.transcript.scrollTop = ui.transcript.scrollHeight;
}

function bubble(entry) {
  const who = {
    CUSTOMER: customerName(state.customerId),
    SUPPORT_ASSISTANT: 'Hazel',
    STAFF: 'Sam (shop manager)',
  }[entry.author];
  return el('div', { className: `bubble ${entry.author.toLowerCase()}` },
    el('span', { className: 'who' }, `${who} · ${timeOf(entry.createdAt)}`),
    entry.text);
}

function renderBehindTheScenes(chat) {
  const memory = chat.memory;
  ui.sessionInfo.replaceChildren(
    el('div', {}, 'Session ', el('code', {}, state.sessionId.slice(0, 8))),
    el('div', {}, `Events in Hazel's memory: ${memory.eventCount}`),
    el('div', {}, memory.compactions.length === 0
      ? 'No compaction yet'
      : `Compacted ${memory.compactions.length}× (last ${timeOf(memory.compactions.at(-1))})`),
    el('div', {},
      chat.escalated ? el('span', { className: 'chip chip-alert' }, 'escalated to Sam') : null,
      chat.awaitingApproval ? el('span', { className: 'chip' }, 'awaiting approval') : null),
  );

  const supportAssistantTurns = chat.transcript
    .filter((entry) => entry.author === 'SUPPORT_ASSISTANT' && entry.metadata)
    .reverse();
  ui.turns.replaceChildren(...(supportAssistantTurns.length === 0
    ? ['No turns yet.']
    : supportAssistantTurns.map(turnDetails)));

  const notes = chat.transcript.filter((entry) => entry.author === 'SYSTEM');
  ui.systemNotes.replaceChildren(...(notes.length === 0
    ? ['None.']
    : notes.map((entry) => el('div', {}, `${timeOf(entry.createdAt)} · ${entry.text}`))));
}

function turnDetails(entry) {
  const metadata = entry.metadata;
  const toolCalls = metadata.toolCalls ?? [];
  return el('div', { className: 'turn' },
    el('div', { className: 'muted' }, `${timeOf(entry.createdAt)} · ${entry.text.slice(0, 60)}${entry.text.length > 60 ? '…' : ''}`),
    el('div', {}, triageChips(metadata.triage, false)),
    metadata.approvalId ? el('span', { className: 'chip' }, `approval #${metadata.approvalId}`) : null,
    toolCalls.length === 0
      ? el('div', { className: 'muted' }, 'No tool calls')
      : toolCalls.map((call) => el('div', { className: 'tool' },
        el('details', {},
          el('summary', {}, `${call.name}(${call.arguments})`),
          el('pre', {}, call.result)))),
  );
}

async function send(event) {
  event.preventDefault();
  const text = ui.text.value.trim();
  if (!text || state.sending) return;
  showNotice('');
  state.sending = true;
  render();
  try {
    await fetchJson(`/api/chat/${state.sessionId}`, {
      method: 'POST',
      body: { customerId: state.customerId, text },
    });
    ui.text.value = '';
  } catch (error) {
    if (error.status === 409) {
      await refresh().catch(() => {});
      showNotice(state.chat?.awaitingApproval
        ? 'Sam is reviewing a request. Hazel will reply as soon as he has decided.'
        : 'Hazel can\'t take a new message in this chat right now. Wait a moment and try again; '
          + 'if it keeps happening, pick the customer again to start a new chat.');
    } else {
      showNotice(`Sorry, that didn't go through (${error.message}). Please try again.`, true);
    }
  } finally {
    state.sending = false;
    await refresh().catch(() => {});
    render();
    ui.text.focus();
  }
}

async function init() {
  state.customers = await fetchJson('/api/customers');
  ui.customer.replaceChildren(...state.customers.map((customer) => el('option', { value: customer.id }, customer.name)));

  const saved = JSON.parse(localStorage.getItem(STORAGE_KEY) || 'null');
  if (saved && state.customers.some((customer) => customer.id === saved.customerId)) {
    state.customerId = saved.customerId;
    state.sessionId = saved.sessionId;
  } else {
    newSession(state.customers[0].id);
  }
  ui.customer.value = state.customerId;

  ui.customer.addEventListener('change', () => {
    newSession(ui.customer.value);
    showNotice('');
    render();
    refresh().catch(() => {});
  });
  ui.composer.addEventListener('submit', send);
  ui.text.addEventListener('keydown', (event) => {
    if (event.key === 'Enter' && !event.shiftKey) {
      event.preventDefault();
      ui.composer.requestSubmit();
    }
  });

  render();
  poll(refresh, POLL_MS);
}

init().catch((error) => showNotice(`The help desk isn't reachable right now (${error.message}).`, true));
