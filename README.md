# WITCheck

[Documentação e configurador do GitHub Actions](https://marcelomamorim.github.io/wit-check/)

O WITCheck compara dois commits Java para ajudar a revisar mudanças no comportamento excepcional. A pergunta é concreta. Se uma validação deixar de rejeitar uma entrada inválida, algum teste vai perceber?

O comando `compare` analisa as duas versões, mede a suíte JUnit, prepara um prompt por método e pode executar a resposta nos dois commits. A avaliação opcional com PIT usa o motor Gregor. A ferramenta produz um relatório por mudança e não altera o código do projeto.

## Demonstração no Mac ou Linux

Com Docker em execução e Git instalado, rode na raiz deste repositório:

```bash
bash scripts/demo.sh
```

A primeira construção baixa a imagem Java e dependências públicas. A demonstração cria dois commits em um diretório temporário e usa respostas de exemplo escritas para o ensaio. Não precisa de chave de IA. Os testes rodam sem rede. O script guarda os relatórios em `wit-check-out-demo.*/`.

No exemplo, o limite de `Scale.apply(int)` muda de `x > 10` para `x > 11`. A suíte existente só testa valores negativos e continua verde. Os dois testes adicionais mostram efeitos diferentes.

| Entrada | Versão anterior | Versão nova | Leitura |
|---|---|---|---|
| 12 | Lança a exceção esperada | Lança a exceção esperada | Alcança o segundo lançamento. Detecta a inversão da condição, mas deixa sobreviver a mutação de fronteira. |
| 11 | Lança a exceção esperada | Retorna normalmente | O teste que exige a exceção acusa uma possível regressão. É preciso conferir a intenção da alteração. |

## Projeto real

Rode `bash scripts/commons-numbers.sh` para comparar dois commits públicos do Apache Commons Numbers no Docker. O ensaio usa a suíte JUnit original do módulo de números primos e dois testes adicionais escritos à mão. Verifique a saída do terminal para localizar o relatório. [Entenda os resultados](https://marcelomamorim.github.io/wit-check/#exemplo).

## Integração contínua

Copie [o workflow de exemplo](examples/wit-check.yml) para `.github/workflows/wit-check.yml` no **repositório Java** depois de publicar esta revisão do WITCheck. Substitua `@main` pelo SHA revisado da ferramenta antes de ativar uma chave. A [ação diferencial](regression/action.yml) fica em `regression/`. A ação na raiz mantém a interface antiga de análise simples.

O workflow reage a push e pull request que alterem arquivos Java. Usa o último commit anterior ao push ou o ancestral comum entre base e ponta do PR. Para branches novas usa o pai do primeiro HEAD recebido. Um commit sem pai exige uma base explícita existente. O título do PR ou assunto do commit entra como descrição da mudança. Use `intent` para informar o contrato esperado.

Por padrão, `dry-run` executa a análise e a suíte, gera os prompts e registra `PROMPT_ONLY`. Não faz chamada paga nem conta um teste simulado como aprovado. Para habilitar geração, crie o segredo `LLM_API_KEY`, defina a variável `WIT_MODEL` e ajuste o bloco da ação em um workflow confiável, por exemplo:

```yaml
with:
  provider: openai
  model: ${{ vars.WIT_MODEL }}
  api-key: ${{ secrets.LLM_API_KEY }}
  strategy: hybrid
  max-methods: '5'
  pit: '2'
  timeout: '120'
  fail-on-gap: 'true'
  fail-on-survivor: 'false'
  strict: 'true'
```

Os provedores disponíveis são `openai`, `anthropic` e `gemini`. O serviço recebe o código dos métodos, a intenção descrita, informações sobre cobertura e as anotações selecionadas. Revise as regras de privacidade do projeto. O limite de métodos restringe pedidos por execução, sem garantir um custo em dinheiro. Push e PR podem gerar duas execuções do mesmo commit.

A ação separa a geração da execução. O orquestrador exporta somente fontes Java do Git, roda uma análise sem rede, envia os prompts ao provedor no host e repete a análise com respostas gravadas, também sem rede. Os contêineres usam sistema de arquivos raiz de leitura, usuário do runner, volumes temporários, sem chave, sem banco Git e sem socket do Docker. Para PRs de forks a ação força apenas análise. Não use `pull_request_target` para executar código do PR com segredos. Prefira runners descartáveis. Código não confiável pode manipular o próprio processo de teste. A instrumentação não é um mecanismo de atestação.

## Como funciona

1. **WIT.** O processo executa o [artefato de Marcílio e Furia](https://doi.org/10.6084/m9.figshare.22217014) em cada árvore de produção. O JAR usa Z3 para obter exemplos. Lemos `classes[].methods[]`, `qualifiedSignature`, `pathCojunction`, `exception`, `maybe` e `z3Inputs`. A ausência de anotações pode indicar limitações do analisador. Uma condição estática não prova que uma exceção ocorreu.
2. **Identidade.** O compilador Java resolve tipo, nome e descritor da máquina virtual Java (JVM). Comparamos fonte do método e condições do WIT. Uma assinatura modificada aparece como remoção e adição. Renomeações, mudanças de dependência e efeitos indiretos não têm pareamento automático.
3. **Grafo de fluxo de controle (CFG).** ASM lê o bytecode de cada alvo e registra sucessores normais e tratadores possíveis por intervalo protegido. Os IDs representam instruções da versão local. Não compare IDs entre builds. A partir de cada lançamento explícito (`ATHROW`), entrada de tratador ou chamada candidata a validador, percorremos os predecessores normais para localizar ramos que podem alcançar esse ponto.
4. **Cobertura existente.** A suíte JUnit de cada revisão roda sem sondas e com sondas. Registramos os pontos atingidos e o destino observado de cada desvio no mesmo thread. Cobertura da suíte é agregada. Falhas de instrumentação geram medição desconhecida. O relatório aponta as linhas, os IDs e as arestas sem evidência. `NO_TESTS` significa que a descoberta configurada não encontrou testes.
5. **Prompts.** A estratégia `baseline` deixa as anotações vazias. `wit` usa o mesmo pedido com as anotações. `hybrid` também pede que o modelo satisfaça guardas iniciais para atingir validações internas. As três recebem código antes/depois, intenção e medições. A adaptação da pesquisa WIT-LLM permite abstenção e pede um teste Java autônomo com uma asserção explícita se a exceção faltar. É uma adaptação do princípio de geração orientada à mudança de [Liu et al., FSE 2026](https://boehme-lab.github.io/papers/FSE26-llmtesting.pdf).
6. **Teste diferencial.** O mesmo arquivo compila e roda separadamente nas duas versões. Repetimos com sondas para conferir se o alvo foi alcançado. Aprovação anterior e falha de asserção na nova versão geram `POSSIBLE_REGRESSION`. O sentido inverso gera `BEHAVIOR_CHANGE`. A intenção do PR decide se a diferença é desejada. Não incorporamos automaticamente o teste ao projeto.
7. **Mutação.** Para um teste aprovado no código novo com evidência de alcance, Gregor gera até `pit` classes distintas por SHA-256 para a sobrecarga exata. Os operadores são `NEGATE_CONDITIONALS`, `CONDITIONALS_BOUNDARY` e `VOID_METHOD_CALLS`. O painel abrange o método e pode incluir código normal. Cada execução usa a classe mutada primeiro no classpath, com verificação de origem pelo log de carregamento da JVM. Falha explícita de asserção no teste conta como `KILLED`, aprovação como `SURVIVED`. Tempo excedido, classe não carregada e outros erros ficam inconclusivos. O placar divide mortos por mortos mais sobreviventes. Um mutante sobrevivente pode ser equivalente ao original.

O CFG mede pontos e ramos, sem enumerar todos os caminhos executáveis. Uma chamada de validação pode retornar normalmente. Uma entrada de tratador pode corresponder a um bloco de limpeza. Exceções implícitas, a origem dinâmica e o tipo exato exigem evidência adicional. Um teste que passa pode ter um oráculo incompleto.

## Execução manual em código confiável

A CLI local executa Java diretamente, sem a proteção do contêiner. Use Git, JDK 17 ou superior e Python 3.9+. O bootstrap verifica os arquivos pelos hashes SHA-256 registrados em [scripts/bootstrap.py](scripts/bootstrap.py). As ferramentas externas mantêm suas próprias licenças e ficam fora do Git.

```bash
python3 -m venv .venv
source .venv/bin/activate
python -m pip install z3-solver sympy
python scripts/bootstrap.py
python -m wit_check compare --repo /caminho/projeto --base HEAD^ --head HEAD
python -m wit_check compare --help
WIT_INTEGRATION=1 python -m unittest discover -s tests -v
```

Para reaproveitar análises, informe `--wit-base` e `--wit-head` com os dois JSONs originais correspondentes. Para repetir respostas sem uma API, grave `<case>.txt` em uma pasta e use `--responses PASTA --pit 2`. Escolha uma pasta de saída nova com `--output-dir` para cada experimento.

## Relatório e política de bloqueio

- `wit-check-out/wit-check-pr-comment.md` resume cobertura antes/depois e mutação. A ação inclui esse resumo no GitHub Actions.
- `wit-check-out/wit-check-report.json` contém as revisões, condições adicionadas/removidas, fonte, grafo, medições e vereditos. Cada `branches_to_sites` registra origem, destino e evidência da suíte e do teste novo. O valor nulo significa ausência de medição válida.
- `wit-check-out/cases/<case>/` contém o prompt e, quando disponível, o teste. Restrinja o acesso aos artefatos porque contêm trechos do projeto.
- Código 0 indica que nenhum bloqueio configurado ocorreu. Código 1 bloqueia possível regressão, falha da suíte, falha de instrumentação ou violação de política. Código 2 indica falha de preparação ou de ferramentas.
- `strict` bloqueia também abstenção, limite de pedidos, caso removido, saída inválida, mudança de comportamento ou validação incompleta. `fail-on-gap` exige cobertura dos pontos e ramos identificados no alvo novo. `fail-on-survivor` exige que cada mutante produzido tenha sido morto. Nenhum candidato aplicável aparece como não avaliado.

## Escopo inicial

Suporte a um módulo por vez, com fontes em `src/main/java` e testes JUnit em `src/test/java`. Configure `source-root`, `test-root` e `release` na ação. A imagem usa JDK 17. A CLI aceita dependências previamente compiladas via `--classpath`. A ação ainda não resolve Maven, Gradle, recursos de teste, módulos múltiplos ou processadores de anotações. A geração exige a classe autônoma `WitRegression`. A suíte do projeto continua a usar JUnit. A análise padrão do WIT é não modular.

O comando antigo `python -m wit_check --files examples/LinkPermissionDemo.java` continua disponível como inspeção heurística. O comando diferencial para validar uma mudança é `python -m wit_check compare`.
