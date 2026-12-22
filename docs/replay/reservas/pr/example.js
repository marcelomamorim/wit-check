const controls = [...document.querySelectorAll('[data-path]')];
const lines = [...document.querySelectorAll('[data-evidence]')];
const status = document.querySelector('#selection');
for (const control of controls) {
  control.addEventListener('click', () => {
    for (const item of controls) item.setAttribute('aria-pressed', String(item === control));
    for (const line of lines) line.classList.toggle('focus', line.dataset.evidence === control.dataset.path);
    status.textContent = control.dataset.summary;
  });
}
