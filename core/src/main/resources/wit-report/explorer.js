const query = document.querySelector('#search');
const change = document.querySelector('#change');
const items = [...document.querySelectorAll('[data-item]')];
const groups = [...document.querySelectorAll('[data-group]')];

function filter() {
  const terms = query.value.normalize('NFC').toLocaleLowerCase().trim().split(/\s+/);
  let count = 0;
  for (const item of items) {
    const text = (item.textContent + ' ' + (item.dataset.commit || '')).normalize('NFC').toLocaleLowerCase();
    item.hidden = !terms.every(term => text.includes(term)) || Boolean(change?.value && change.value !== item.dataset.change);
    if (!item.hidden) count++;
  }
  for (const group of groups) {
    group.hidden = Boolean((query.value.trim() || change?.value) && !group.querySelector('[data-item]:not([hidden])'));
  }
  document.querySelector('#result-count').textContent = count + ' de ' + items.length + ' resultados';
}
query.addEventListener('input', filter);
change?.addEventListener('change', filter);
filter();

const ns = 'http://www.w3.org/2000/svg';

function svgElement(name, attrs, text) {
  const element = document.createElementNS(ns, name);
  for (const [key, value] of Object.entries(attrs)) element.setAttribute(key, value);
  if (text !== undefined) element.textContent = text;
  return element;
}

function blocksOf(instructions, individual) {
  const incoming = new Map();
  for (const instruction of instructions) {
    for (const next of instruction.next) incoming.set(next, (incoming.get(next) || 0) + 1);
  }
  const blocks = [];
  for (const instruction of instructions) {
    const block = blocks.at(-1);
    const prior = block?.nodes.at(-1);
    const extend = !individual && prior && prior.id + 1 === instruction.id &&
      prior.next.length === 1 && prior.next[0] === instruction.id && incoming.get(instruction.id) === 1 &&
      !instruction.tags.includes('HANDLER') && !instruction.tags.includes('ENTRY') &&
      prior.possible_handlers.join() === instruction.possible_handlers.join();
    if (extend) block.nodes.push(instruction);
    else blocks.push({id: instruction.id, nodes: [instruction], normal: [], handlers: [], rank: 0});
  }
  const byInstruction = new Map(blocks.flatMap(block => block.nodes.map(node => [node.id, block])));
  for (const block of blocks) {
    const last = block.nodes.at(-1);
    block.normal = [...new Set(last.next.map(id => byInstruction.get(id)).filter(Boolean))];
    block.handlers = [...new Set(block.nodes.flatMap(node =>
      node.possible_handlers.map(id => byInstruction.get(id)).filter(Boolean)))];
    for (const dest of block.normal) {
      if (dest.id > block.id) dest.rank = Math.max(dest.rank, block.rank + 1);
    }
    for (const dest of block.handlers) {
      if (dest.id > block.id) dest.rank = Math.max(dest.rank, block.rank + 1);
    }
  }
  return blocks;
}

function installGraph(flow, index) {
  const pane = flow.querySelector('.viewport');
  if (!pane) return;
  const data = JSON.parse(flow.querySelector('.cfg-data').textContent);
  const note = flow.querySelector('.graph-note');
  const mode = flow.querySelector('.graph-mode');
  const handlers = flow.querySelector('[data-handlers]');
  const id = 'cfg-arrow-' + index;
  let frame, blocks, cards, edges, width, height, zoom, selected;
  const clear = () => { selected = undefined; };

  function scale(value) {
    zoom = Math.max(.25, Math.min(2.5, value));
    frame.setAttribute('width', width * zoom);
    frame.setAttribute('height', height * zoom);
  }

  function fit() {
    scale(Math.min(1, (pane.clientWidth - 4) / width));
    pane.scrollTo(0, 0);
  }

  function route(from, to, exceptional) {
    const a = from.x + 94, b = to.x + 94;
    const bottom = from.y + 68, top = to.y;
    if (!exceptional && top > bottom) {
      const mid = (top + bottom) / 2;
      return 'M ' + a + ' ' + bottom + ' C ' + a + ' ' + mid + ' ' + b + ' ' + mid + ' ' + b + ' ' + top;
    }
    const gutter = exceptional ? width - 22 - from.id % 5 * 7 : 25 + from.id % 5 * 7;
    const x1 = exceptional ? from.x + 188 : from.x;
    const x2 = exceptional ? to.x + 188 : to.x;
    const y1 = from.y + 42, y2 = to.y + 24;
    return 'M ' + x1 + ' ' + y1 + ' H ' + gutter + ' V ' + y2 + ' H ' + x2;
  }

  function showDetails(block) {
    const title = document.createElement('strong');
    title.textContent = 'Bloco B' + block.id;
    const detail = document.createElement('p');
    detail.textContent = block.nodes.map(node =>
      '#' + node.id + ' · linha ' + (node.line > 0 ? node.line : '—') + ' · opcode ' + node.opcode +
        (node.tags.length ? ' · ' + node.tags.join(', ') : '')).join('\n');
    detail.className = 'instructions';
    note.replaceChildren(title, detail);
    for (const [label, successors] of [['Fluxo normal', block.normal], ['Tratadores possíveis', block.handlers]]) {
      if (successors.length === 0) continue;
      const name = document.createElement('p');
      name.textContent = label;
      note.append(name);
      for (const successor of successors) {
        const button = document.createElement('button');
        button.type = 'button';
        button.textContent = 'B' + successor.id;
        button.addEventListener('click', () => highlight([successor], true));
        note.append(button);
      }
    }
  }

  function highlight(found, scroll = false) {
    selected = found;
    const visible = new Set(found);
    for (const edge of edges) {
      const isNearby = found.includes(edge.from) || found.includes(edge.to);
      edge.element.classList.toggle('dimmed', found.length > 0 && !isNearby);
      if (isNearby && (!edge.exceptional || handlers.checked)) {
        visible.add(edge.from);
        visible.add(edge.to);
      }
    }
    for (const [block, node] of cards) {
      node.classList.toggle('active', found.includes(block));
      node.classList.toggle('dimmed', found.length > 0 && !visible.has(block));
    }
    if (found.length) {
      showDetails(found[0]);
      if (scroll) {
        const block = found[0];
        pane.scrollTo(Math.max(0, (block.x + 94) * zoom - pane.clientWidth / 2),
          Math.max(0, block.y * zoom - 35));
      }
    } else {
      note.textContent = 'Selecione um bloco para ver suas instruções e navegar pelos sucessores.';
    }
  }

  function render() {
    blocks = blocksOf(data, mode.value === 'instructions');
    cards = new Map();
    edges = [];
    clear();
    const ranks = new Map();
    for (const block of blocks) {
      if (!ranks.has(block.rank)) ranks.set(block.rank, []);
      ranks.get(block.rank).push(block);
    }
    width = Math.max(360, ...[...ranks.values()].map(row => row.length * 222 + 116));
    height = Math.max(200, ...blocks.map(block => block.rank * 112 + 116));
    for (const [rank, row] of ranks) {
      for (const [i, block] of row.entries()) {
        block.x = (width - (row.length * 222 - 34)) / 2 + i * 222;
        block.y = 24 + 112 * rank;
      }
    }
    frame = svgElement('svg', {viewBox: '0 0 ' + width + ' ' + height, 'aria-label': 'Grafo de fluxo de controle'});
    const defs = svgElement('defs', {});
    for (const style of ['normal', 'exception']) {
      const marker = svgElement('marker', {id: id + '-' + style, viewBox: '0 0 10 10',
        refX: 9, refY: 5, markerWidth: 7, markerHeight: 7, orient: 'auto'});
      marker.append(svgElement('path', {d: 'M 0 0 L 10 5 L 0 10 Z', class: 'arrow-' + style}));
      defs.append(marker);
    }
    frame.append(defs);
    for (const block of blocks) {
      for (const [style, successors] of [['normal', block.normal], ['exception', block.handlers]]) {
        for (const to of successors) {
          const exceptional = style === 'exception';
          const element = svgElement('path', {class: 'cfg-edge ' + style,
            d: route(block, to, exceptional), 'marker-end': 'url(#' + id + '-' + style + ')'});
          edges.push({from: block, to, element, exceptional});
          frame.append(element);
        }
      }
    }
    for (const block of blocks) {
      const ending = block.nodes.at(-1);
      const tags = block.nodes.flatMap(node => node.tags);
      const kind = tags.includes('ATHROW') ? 'Lançamento' :
        tags.includes('HANDLER') ? 'Tratador' : block.normal.length > 1 ? 'Decisão' :
        tags.includes('ENTRY') ? 'Entrada' : block.normal.length === 0 ? 'Saída' : 'Fluxo';
      const lines = [...new Set(block.nodes.map(node => node.line).filter(line => line > 0))];
      const range = lines.length === 0 ? 'sem linha' : lines.length === 1 ? 'linha ' + lines[0] :
        'linhas ' + Math.min(...lines) + '–' + Math.max(...lines);
      const title = 'B' + block.id + '  ' + kind;
      const group = svgElement('g', {class: 'cfg-node ' + (kind === 'Lançamento' ? 'throwing' :
        kind === 'Decisão' ? 'decision' : kind === 'Tratador' ? 'catching' : ''),
        role: 'button', tabindex: 0, 'aria-label': title + ', ' + range,
        transform: 'translate(' + block.x + ',' + block.y + ')'});
      group.append(svgElement('rect', {width: 188, height: 68, rx: 9}),
        svgElement('text', {x: 14, y: 26, class: 'block-title'}, title),
        svgElement('text', {x: 14, y: 49, class: 'block-detail'}, range + ' · ' +
          (mode.value === 'instructions' ? 'opcode ' + ending.opcode : block.nodes.length + ' instr.')));
      group.addEventListener('click', () => highlight([block]));
      group.addEventListener('keydown', event => {
        if (event.key === 'Enter' || event.key === ' ') {
          event.preventDefault();
          highlight([block]);
        }
      });
      frame.append(group);
      cards.set(block, group);
    }
    pane.replaceChildren(frame);
    pane.classList.toggle('hide-handlers', !handlers.checked);
    fit();
    highlight([]);
  }

  flow.addEventListener('toggle', () => { if (flow.open && !frame) render(); });
  mode.addEventListener('change', render);
  handlers.addEventListener('change', () => {
    pane.classList.toggle('hide-handlers', !handlers.checked);
    highlight(selected || []);
  });
  for (const button of flow.querySelectorAll('[data-zoom]')) {
    button.addEventListener('click', () => {
      if (button.dataset.zoom === 'reset') {
        fit();
        highlight([]);
      } else {
        scale(zoom * (button.dataset.zoom === 'in' ? 1.25 : .8));
      }
    });
  }

  let drag;
  pane.addEventListener('pointerdown', event => {
    if (event.button !== 0 || event.target.closest('[data-node], .cfg-node') || event.target === pane) return;
    drag = {x: event.clientX, y: event.clientY, left: pane.scrollLeft, top: pane.scrollTop};
    pane.setPointerCapture(event.pointerId);
    pane.classList.add('dragging');
  });
  pane.addEventListener('pointermove', event => {
    if (drag) pane.scrollTo(drag.left + drag.x - event.clientX, drag.top + drag.y - event.clientY);
  });
  pane.addEventListener('lostpointercapture', () => {
    drag = undefined;
    pane.classList.remove('dragging');
  });

  for (const button of flow.closest('.version').querySelectorAll('[data-highlight]')) {
    button.addEventListener('click', () => {
      flow.open = true;
      if (!frame) render();
      const line = Number(button.dataset.highlight);
      const found = blocks.filter(block => block.nodes.some(node => node.line === line && node.tags.includes('ATHROW')));
      highlight(found, true);
      if (found.length === 0) note.textContent = 'Nenhuma instrução de lançamento foi mapeada a essa linha neste método.';
      flow.scrollIntoView({block:'nearest', inline:'nearest'});
    });
  }
}

for (const [index, flow] of [...document.querySelectorAll('.flow')].entries()) installGraph(flow, index);
