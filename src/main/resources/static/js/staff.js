// The staff page (SPEC 6.9): approvals and escalations, polled every 3 s. What staff are typing
// survives the re-render: drafts are kept per card, and the page only re-renders on new data.

const POLL_MS = 3000;

const ui = {
  notice: document.getElementById('notice'),
  approvals: document.getElementById('approvals'),
  escalations: document.getElementById('escalations'),
};

const state = {
  approvals: [],
  escalations: [],
  drafts: {},          // input key -> text
  busy: new Set(),     // card keys with a request in flight
  rendered: '',
};

function showNotice(text, isError = false) {
  ui.notice.hidden = !text;
  ui.notice.textContent = text || '';
  ui.notice.classList.toggle('error', isError);
}

async function refresh() {
  const [approvals, escalations] = await Promise.all([
    fetchJson('/api/staff/approvals'),
    fetchJson('/api/staff/escalations'),
  ]);
  state.approvals = approvals;
  state.escalations = escalations;
  render();
}

function render(force = false) {
  const signature = JSON.stringify([state.approvals, state.escalations, [...state.busy]]);
  if (!force && signature === state.rendered) return;
  state.rendered = signature;
  // Keep focus and cursor in the field staff are typing in across the rebuild
  const focused = document.activeElement?.dataset?.draft;
  const cursor = focused ? document.activeElement.selectionStart : null;
  renderApprovals();
  renderEscalations();
  if (focused) {
    const input = document.querySelector(`[data-draft="${focused}"]`);
    if (input && !input.disabled) {
      input.focus();
      input.setSelectionRange(cursor, cursor);
    }
  }
}

/** A text input bound to a draft, so a re-render keeps what staff typed. */
function draftInput(key, placeholder, maxlength) {
  const input = el('input', { type: 'text', placeholder, maxlength, value: state.drafts[key] ?? '', 'data-draft': key });
  input.addEventListener('input', () => { state.drafts[key] = input.value; });
  return input;
}

function renderApprovals() {
  if (state.approvals.length === 0) {
    ui.approvals.replaceChildren('No approval requests yet.');
    return;
  }
  // Pending first (oldest first), then decided ones, newest first
  const pending = state.approvals.filter((request) => request.status === 'PENDING');
  const decided = state.approvals.filter((request) => request.status !== 'PENDING').reverse();
  ui.approvals.replaceChildren(...pending.map(approvalCard), ...decided.map(approvalCard));
}

function approvalCard(request) {
  const key = `approval-${request.id}`;
  const busy = state.busy.has(key);
  const isPending = request.status === 'PENDING';
  const facts = [
    request.amount !== null ? `amount ${request.amount.toFixed(2)}` : null,
    request.orderStatus ? `order ${request.orderStatus.toLowerCase()}` : null,
    request.daysSinceDelivery !== null ? `delivered ${request.daysSinceDelivery} day(s) ago` : null,
  ].filter(Boolean).join(' · ');

  const card = el('article', { className: `card${isPending ? '' : ' decided'}` },
    el('h3', {}, `#${request.id} · ${request.customerName}`),
    el('div', { className: 'meta' }, `${timeOf(request.createdAt)} · `,
      el('span', { className: `status ${request.status}` }, request.status)),
    el('div', { className: 'summary' }, request.summary),
    facts ? el('div', { className: 'meta' }, facts) : null,
    request.staffNote ? el('div', { className: 'meta' }, `Note: ${request.staffNote}`) : null);

  if (isPending) {
    const note = draftInput(`${key}-note`, 'Note for Hazel (optional)', 1000);
    note.disabled = busy;
    card.append(el('div', { className: 'actions' },
      note,
      el('button', { type: 'button', disabled: busy, onclick: () => decide(request.id, true) }, 'Approve'),
      el('button', { type: 'button', className: 'secondary', disabled: busy, onclick: () => decide(request.id, false) }, 'Decline')));
    if (busy) card.append(el('div', { className: 'muted' }, 'Hazel is writing the reply to the customer…'));
  }
  return card;
}

async function decide(id, approve) {
  const key = `approval-${id}`;
  state.busy.add(key);
  showNotice('');
  render(true);
  try {
    await fetchJson(`/api/staff/approvals/${id}`, {
      method: 'POST',
      body: { approve, note: (state.drafts[`${key}-note`] ?? '').trim() || null },
    });
    delete state.drafts[`${key}-note`];
  } catch (error) {
    showNotice(error.status === 409
      ? 'Hazel is busy with this chat right now. Please try again in a moment.'
      : `The decision didn't go through (${error.message}).`, true);
  } finally {
    state.busy.delete(key);
    await refresh().catch(() => {});
    render(true);
  }
}

function renderEscalations() {
  if (state.escalations.length === 0) {
    ui.escalations.replaceChildren('No escalations. All calm.');
    return;
  }
  ui.escalations.replaceChildren(...state.escalations.map(escalationCard));
}

function escalationCard(ticket) {
  const key = `escalation-${ticket.id}`;
  const busy = state.busy.has(key);
  const text = draftInput(`${key}-text`, 'Reply to the customer', 2000);
  const voucher = draftInput(`${key}-voucher`, 'Voucher code (optional)', 32);
  text.disabled = busy;
  voucher.disabled = busy;
  voucher.style.flex = '0 0 12rem';

  return el('article', { className: `card${ticket.priority === 'URGENT' ? ' urgent' : ''}` },
    el('h3', {}, `#${ticket.id} · ${ticket.customerName} · ${ticket.priority}`),
    el('div', { className: 'meta' }, `${timeOf(ticket.createdAt)} · ${ticket.status.toLowerCase()}`),
    el('div', {}, triageChips(ticket.triage)),
    el('div', { className: 'summary' }, ticket.summary ?? 'Writing the summary…'),
    ticket.messages.length === 0 ? null : el('div', { className: 'thread' },
      ticket.messages.map((message) => el('p', {},
        el('strong', {}, message.author === 'STAFF' ? 'Sam: ' : `${ticket.customerName}: `),
        message.text))),
    el('div', { className: 'actions' },
      text, voucher,
      el('button', { type: 'button', disabled: busy, onclick: () => reply(ticket.id) }, 'Send reply')));
}

async function reply(id) {
  const key = `escalation-${id}`;
  const text = (state.drafts[`${key}-text`] ?? '').trim();
  if (!text) {
    showNotice('Write a reply first.', true);
    return;
  }
  state.busy.add(key);
  showNotice('');
  render(true);
  try {
    await fetchJson(`/api/staff/escalations/${id}/reply`, {
      method: 'POST',
      body: { text, voucherCode: (state.drafts[`${key}-voucher`] ?? '').trim() || null },
    });
    delete state.drafts[`${key}-text`];
    delete state.drafts[`${key}-voucher`];
  } catch (error) {
    showNotice(error.status === 400
      ? 'Check the reply: a voucher code is letters, digits and "-" only.'
      : `The reply didn't go through (${error.message}).`, true);
  } finally {
    state.busy.delete(key);
    await refresh().catch(() => {});
    render(true);
  }
}

poll(refresh, POLL_MS);
