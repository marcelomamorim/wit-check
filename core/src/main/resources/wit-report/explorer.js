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

for (const flow of document.querySelectorAll('.flow')) {
  const pane = flow.querySelector('.viewport');
  if (!pane) continue;
  const svg = pane.querySelector('svg');
  const nodes = [...pane.querySelectorAll('[data-node]')];
  const note = flow.querySelector('.graph-note');
  const size = svg.viewBox.baseVal;
  let zoom = 1;
  function renderZoom() {
    svg.setAttribute('width', size.width * zoom);
    svg.setAttribute('height', size.height * zoom);
  }
  function select(selection, message) {
    for (const node of nodes) node.classList.toggle('active', selection.includes(node));
    note.textContent = message;
  }
  for (const node of nodes) {
    const activate = () => select([node], node.dataset.info);
    node.addEventListener('click', activate);
    node.addEventListener('keydown', event => {
      if (event.key === 'Enter' || event.key === ' ') {
        event.preventDefault();
        activate();
      }
    });
  }
  flow.querySelector('[data-handlers]').addEventListener('change', event => {
    pane.classList.toggle('hide-handlers', !event.target.checked);
  });
  for (const button of flow.querySelectorAll('[data-zoom]')) {
    button.addEventListener('click', () => {
      if (button.dataset.zoom === 'reset') {
        zoom = 1;
        pane.scrollTo(0, 0);
      } else {
        zoom = Math.max(.5, Math.min(2.5, zoom * (button.dataset.zoom === 'in' ? 1.2 : 1 / 1.2)));
      }
      renderZoom();
    });
  }
}

for (const button of document.querySelectorAll('[data-highlight]')) {
  button.addEventListener('click', () => {
    const flow = button.closest('.version').querySelector('.flow');
    const nodes = [...flow.querySelectorAll('.cfg-node.throwing')].filter(node => node.dataset.line === button.dataset.highlight);
    flow.open = true;
    for (const node of flow.querySelectorAll('.cfg-node')) node.classList.toggle('active', nodes.includes(node));
    const note = flow.querySelector('.graph-note');
    if (note) note.textContent = nodes.length
      ? nodes.length + ' nó(s) de lançamento na linha ' + button.dataset.highlight + '. A linha indica uma associação estrutural.'
      : 'Nenhum lançamento explícito do método foi mapeado a essa linha.';
    (nodes[0] || flow).scrollIntoView({block:'nearest',inline:'nearest'});
  });
}
