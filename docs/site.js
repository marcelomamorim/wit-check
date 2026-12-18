const get = id => document.getElementById(id);
document.querySelectorAll('[data-copy]').forEach(b=>b.addEventListener('click',async()=>{
  const source=get(b.dataset.copy);
  try {
    await navigator.clipboard.writeText(source.textContent);
    b.textContent='Copiado ✓';
  } catch {
    const range=document.createRange();
    range.selectNodeContents(source);
    const selection=getSelection();
    selection.removeAllRanges();
    selection.addRange(range);
    b.textContent='⌘C / Ctrl+C';
  }
  setTimeout(()=>b.textContent='Copiar',2400);
}));
