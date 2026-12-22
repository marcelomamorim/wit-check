for (const button of document.querySelectorAll('[data-copy]')) {
  button.addEventListener('click', async () => {
    const block = document.getElementById(button.dataset.copy);
    try {
      await navigator.clipboard.writeText(block.textContent);
      button.textContent = 'Copiado';
    } catch {
      const range = document.createRange();
      range.selectNodeContents(block);
      const selection = window.getSelection();
      selection.removeAllRanges();
      selection.addRange(range);
      button.textContent = 'Selecionado';
    }
  });
}

const sections = [...document.querySelectorAll('main > section[id]')];
const links = [...document.querySelectorAll('.sidebar a')];

function updateSection() {
  const current = sections.findLast(section => section.getBoundingClientRect().top < 120) || sections[0];
  for (const link of links) {
    if (link.hash === '#' + current.id) link.setAttribute('aria-current', 'location');
    else link.removeAttribute('aria-current');
  }
}

window.addEventListener('scroll', updateSection, {passive: true});
window.addEventListener('resize', updateSection);
window.addEventListener('load', updateSection);
updateSection();
