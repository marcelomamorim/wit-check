const base = "name: WITCheck\non:\n  push:\n    paths: ['**/*.java']\n  pull_request:\n    paths: ['**/*.java']\npermissions:\n  contents: read\nconcurrency:\n  group: witcheck-${{ github.event_name }}-${{ github.ref }}\n  cancel-in-progress: true\njobs:\n  exceptions:\n    if: github.event.deleted != true\n    runs-on: ubuntu-latest\n    timeout-minutes: 60\n    steps:\n      - uses: actions/checkout@v4\n        with:\n          fetch-depth: 0\n          persist-credentials: false\n          ref: ${{ github.event.pull_request.head.sha || github.sha }}\n      - uses: marcelomamorim/wit-check/regression@e22a9ff103073b76c04f1bead6d7bf5a03ece46d\n        with:\n          strategy: hybrid\n          provider: dry-run\n          max-methods: '5'\n          pit: '0'\n          fail-on-gap: 'false'\n      - uses: actions/upload-artifact@v4\n        if: always()\n        with:\n          name: witcheck-${{ github.run_id }}\n          path: |\n            wit-check-out/wit-check-report.json\n            wit-check-out/wit-check-pr-comment.md\n            wit-check-out/cases/*/WitRegression.java\n          retention-days: 7\n";
const get = id => document.getElementById(id);
function configure() {
  const provider = get('provider').value;
  const dry = provider === 'dry-run';
  get('pit').disabled = dry;
  if (dry) get('pit').value = '0';
  const enabled = get('pit').value !== '0';
  const extra = dry ? '' : "\n          model: ${{ vars.WIT_MODEL }}\n          api-key: ${{ secrets.LLM_API_KEY }}";
  const yaml = base.replace('strategy: hybrid','strategy: '+get('strategy').value)
    .replace('provider: dry-run','provider: '+provider+extra)
    .replace("pit: '0'", "pit: '"+get('pit').value+"'")
    .replace("fail-on-gap: 'false'", "fail-on-gap: '"+get('gap').checked+"'");
  get('workflow').textContent = yaml;
  get('save').href='data:text/plain;charset=utf-8,'+encodeURIComponent(yaml);
  get('mode').textContent = dry ?
    'O modo sem IA executa a suíte e prepara os prompts. Para usar o PIT aqui, escolha um provedor.' :
    'Em Settings → Secrets and variables → Actions, crie o segredo LLM_API_KEY e a variável WIT_MODEL com o identificador do modelo. O provedor receberá trechos de código. Limite de 5 pedidos por execução, sujeitos a cobrança. PRs de forks ficam sem IA.'+
    (enabled?' O PIT avalia os testes aprovados na versão nova.':'');
  get('advice').textContent = {
    baseline:'Sem WIT mantém os dados de cobertura e omite as pré-condições no prompt.',
    wit:'Com WIT inclui as pré-condições de exceção encontradas nas duas versões.',
    hybrid:'A estratégia híbrida também pede entradas que superem as primeiras validações para testar condições internas.'
  }[get('strategy').value];
}
get('options').addEventListener('change',configure);
configure();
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
