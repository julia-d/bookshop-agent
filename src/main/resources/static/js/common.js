// Shared helpers for the chat and staff pages. Text from the server only ever goes in through
// textContent, never innerHTML, so chat text can't inject markup.

/** An HTTP error with its status, so callers can react to 409 and friends. */
class HttpError extends Error {
  constructor(status, message) {
    super(message);
    this.status = status;
  }
}

/** fetch + JSON, throwing HttpError for non-2xx answers. */
async function fetchJson(url, options = {}) {
  const init = { ...options, headers: { Accept: 'application/json', ...(options.headers || {}) } };
  if (options.body !== undefined && typeof options.body !== 'string') {
    init.body = JSON.stringify(options.body);
    init.headers['Content-Type'] = 'application/json';
  }
  const response = await fetch(url, init);
  if (!response.ok) {
    throw new HttpError(response.status, `${response.status} ${response.statusText}`);
  }
  return response.status === 204 ? null : response.json();
}

/**
 * Create an element. `props` sets attributes (class, title, ...) and `on*` listeners; children
 * are nodes or strings (strings become text nodes).
 */
function el(tag, props = {}, ...children) {
  const node = document.createElement(tag);
  for (const [key, value] of Object.entries(props)) {
    if (value === null || value === undefined || value === false) continue;
    if (key.startsWith('on') && typeof value === 'function') {
      node.addEventListener(key.slice(2).toLowerCase(), value);
    } else if (key === 'className') {
      node.className = value;
    } else {
      node.setAttribute(key, value === true ? '' : value);
    }
  }
  for (const child of children.flat()) {
    if (child === null || child === undefined || child === false) continue;
    node.append(child instanceof Node ? child : document.createTextNode(String(child)));
  }
  return node;
}

/** Local time, e.g. "14:05". */
function timeOf(iso) {
  return iso ? new Date(iso).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' }) : '';
}

/** A probability as "62%", or "–" when there was no signal. */
function percent(probability) {
  return probability === null || probability === undefined ? '–' : `${Math.round(probability * 100)}%`;
}

/** Calls `task` now and then every `ms`, never overlapping itself. */
function poll(task, ms) {
  let running = false;
  const tick = async () => {
    if (running) return;
    running = true;
    try {
      await task();
    } catch (error) {
      console.warn('poll failed', error);
    } finally {
      running = false;
    }
  };
  tick();
  return setInterval(tick, ms);
}

/**
 * Small triage summary nodes, shared by both pages. The topic is for the staff page only
 * (SPEC 6.3).
 */
function triageChips(triage, showTopic = true) {
  if (!triage) return [];
  return [
    el('span', { className: 'chip' + (triage.escalate ? ' chip-alert' : '') },
      triage.escalate ? `escalate: ${triage.reason}` : triage.reason),
    el('span', { className: 'chip' }, `unhappy ${percent(triage.unhappyProbability)}`),
    el('span', { className: 'chip' }, `repeat ${percent(triage.repeatedProbability)}`),
    showTopic && triage.topic ? el('span', { className: 'chip' }, `topic: ${triage.topic}`) : null,
  ];
}
