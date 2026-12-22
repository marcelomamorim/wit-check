# WITCheck

[Documentação e configurador do GitHub Actions](https://marcelomamorim.github.io/wit-check/)

O WITCheck compara dois commits Java para ajudar a revisar mudanças no comportamento excepcional. A pergunta é concreta. Se uma validação deixar de rejeitar uma entrada inválida, algum teste vai perceber?

A CLI analisa fontes versionadas, mede a suíte, prepara um prompt por método e pode executar os candidatos nas duas revisões. A avaliação opcional com PIT usa o motor Gregor. A ferramenta produz um relatório por mudança e não altera o código do projeto.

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

Copie [o workflow de exemplo](examples/wit-check.yml) para `.github/workflows/wit-check.yml` no **repositório Java** depois de publicar esta revisão do WITCheck. Substitua `@main` pelo SHA revisado da ferramenta antes de ativar uma chave. A ação na raiz e a ação em `verify/` usam a CLI Java. O caminho `regression/` aceita a configuração antiga de diagnóstico e usa o mesmo executor.

O workflow reage a push e pull request que alterem arquivos Java. Usa o último commit anterior ao push ou o ancestral comum entre base e ponta do PR. Para branches novas usa o pai do primeiro HEAD recebido. Um commit sem pai exige uma base explícita existente. O título do PR ou assunto do commit entra como descrição da mudança. Use `intent` para informar o contrato esperado.

A ação de diagnóstico roda a suíte e prepara os prompts. O PIT pode ser ativado sem um provedor de IA. Para usar a CLI Java, o plugin Maven ou habilitar geração na CI, consulte o [guia de configuração](docs/configuracao.md).

## Uso via Maven e nas IDEs

A CLI, o plugin Maven e as extensões do IntelliJ e do VS Code usam os mesmos relatórios. O WITCheck analisa fontes Java versionadas, apresenta o grafo de fluxo de controle do bytecode e mostra os caminhos excepcionais inferidos pelo WIT. No IntelliJ, o painel lateral WITCheck analisa o Java ativo, investiga commits e compara PRs. A CLI pode ser importada pelo POM. O relatório permite pesquisar condições, navegar pelo CFG e localizar lançamentos por linha. [Instalação e relatórios](docs/integracoes.md) · [Publicação nos três catálogos](docs/publicacao.md)

## Como funciona tecnicamente

### Interfaces e isolamento

| Entrada | Como chega ao executor |
|---|---|
| CLI Java | `WitCheck.java` lê argumentos e a política YAML, e extrai os recursos do executor empacotados no JAR. |
| Maven | A meta `check` usa a mesma CLI durante `verify`. A dependência com classificador `cli` fornece o executável ao IntelliJ. |
| IntelliJ | O painel usa a biblioteca Maven importada pelo módulo do Java ativo ou a configuração manual do JAR. Cada ação inicia a CLI em segundo plano e abre o HTML da execução. |
| VS Code | A extensão inicia a mesma CLI no diretório do workspace confiável e abre o relatório após a execução. |
| GitHub Actions | A ação calcula as revisões do evento, lê a política da base no PR e entrega o relatório e os artefatos ao job. |

`scripts/worker.py` usa `git ls-tree` e `git cat-file --batch` para extrair os blobs dos commits em diretórios temporários. A árvore de trabalho serve para localizar o Git e a configuração, e os arquivos Java analisados vêm dos commits. O contêiner padrão recebe os snapshots montados para leitura, roda sem rede e com limites de CPU, memória e processos. A CLI faz as chamadas aos provedores no host e as chaves ficam fora do ambiente enviado ao executor. Os alvos podem ser o diff, um arquivo/classe ou o módulo.

### Como encontramos um caminho introduzido em um PR

1. **Escolha das revisões.** Em **Comparar PR** no IntelliJ, o operador informa o número e a branch de destino. O plugin busca `refs/pull/<n>/head` e a branch em `origin`, grava os dois ponteiros em `refs/witcheck/` e calcula `git merge-base`. A comparação usa esse ancestral comum e o head do PR. Na CI, as revisões vêm do evento de push ou PR.
2. **Extração de pré-condições.** [`wit_check/compare.py`](wit_check/compare.py) executa o [WIT original de Marcílio e Furia](https://doi.org/10.6084/m9.figshare.22217014) nas fontes de cada snapshot. O WIT usa Z3 para buscar exemplos de entradas. Cada registro tem tipo de exceção, condição, linha de lançamento, sequência de chamadas e, quando disponível, entradas que satisfazem a condição. Uma inferência com `maybe: true` aparece sinalizada.
3. **Pareamento e diferença.** O compilador resolve cada método por classe proprietária, nome e descritor JVM. Isso distingue sobrecargas. O WITCheck compara os caminhos do mesmo método usando tipo da exceção, condição simplificada ou original e indicador `maybe`. Uma identidade presente no head e ausente na base é listada como adição. A troca de uma condição aparece como remoção e adição. Alterações de assinatura podem aparecer como métodos distintos. A igualdade é textual depois da simplificação fornecida pelo WIT.
4. **Localização do commit.** Em **Histórico de commits** ou na trilha do PR, `git rev-list --first-parent` enumera o intervalo. A CLI repete a comparação de cada commit com seu primeiro pai e registra os eventos em `history.json`. Pesquise no HTML pelo SHA, método, exceção ou condição. O histórico exige uma base na cadeia de primeiros pais e analisa até 100 commits. Quando essa cadeia não contém a base comum, a diferença acumulada do PR ainda pode ser consultada.

### CFG e evidência de cobertura

- [`Inspect.java`](wit_check/java/Inspect.java) usa ASM para registrar instruções do bytecode, linhas do fonte, sucessores normais e tratadores possíveis. Uma instrução `ATHROW` é um lançamento explícito. As arestas de tratador vêm dos intervalos protegidos do bytecode. IDs de instruções são específicos de uma revisão.
- O HTML agrupa sequências lineares em blocos e mantém separadas decisões, junções e entradas de tratador. É possível alternar para instruções individuais, ampliar, arrastar, inspecionar sucessores e realçar a linha associada a um lançamento. O JSON mantém o grafo completo. Um lançamento inferido de outra chamada pode ficar sem associação inequívoca a um nó do método aberto.
- A suíte existente roda sem sondas e com sondas. Com resultados de execução consistentes, o WITCheck grava instruções atingidas, transições observadas e, quando disponível, o identificador do teste. `existing: false` indica ausência de alcance numa medição válida. `null` indica medição indisponível ou inválida. Em `uncovered`, o WITCheck exige a associação da pré-condição a um ponto de lançamento identificado sem ambiguidade.
- A cobertura estrutural identifica o alcance de pontos e ramos. A análise do oráculo é uma evidência separada. O WITCheck reconhece padrões conservadores em bytecode no [`Oracles.java`](wit_check/java/Oracles.java), como `assertThrows` com chamada direta à sobrecarga e o tipo esperado, e certos blocos `try/catch` com asserção explícita.

### Como um teste é gerado e validado

1. **Configuração.** Em `.witcheck.yml`, habilite `generation.enabled: true`, defina framework, provedor, modelo, faturamento e os limites exigidos. Para rodar pelo IntelliJ, use **Gerar testes** no painel. Via CLI, passe `--generate --scope project --selection all` ou `--selection uncovered`. O exemplo de reservas vem com a geração desativada. [Política e exemplos de provedores](docs/configuracao.md#geração-opcional)
2. **Seleção.** `all` pede os caminhos com `maybe: false` dos métodos elegíveis. `uncovered` seleciona a parte desse conjunto com lacuna medida. `triggers` usa os critérios habilitados, como caminho novo, lacuna, oráculo amplo ou mutante sobrevivente. Os prompts são limitados por `max_methods`. Para obter classes publicáveis no projeto, configure JUnit 4, JUnit 5 ou TestNG. O modo autônomo também permite reproduzir respostas de demonstração com `main`.
3. **Prompt.** O executor prepara `diagnostic/cases/<id>/prompt.txt` para cada alvo. Inclui assinatura, fonte e intenção, além das medições e dos registros do WIT conforme a estratégia. `baseline` deixa as anotações auxiliares vazias, `wit` inclui as anotações e `hybrid` orienta o modelo a satisfazer as guardas anteriores. Na seleção explícita por caminhos, a CLI acrescenta a lista de obrigações, pede um teste por condição e exige testar a sobrecarga exata. A resposta aceita é Java com o nome de classe informado ou `ABSTAIN`.
4. **Chamada.** [`Provider.java`](core/src/main/java/io/github/witcheck/Provider.java) adapta o pedido à API configurada. [`Budget.java`](core/src/main/java/io/github/witcheck/Budget.java) reserva a requisição antes do envio. Aplica teto por execução, custo configurado e, se houver histórico compartilhado, teto por PR. Até duas tentativas podem ser configuradas. Cada tentativa preserva prompt, resposta e diagnóstico.
5. **Validação.** O worker compila a classe candidata e executa os testes com e sem sondas em cada revisão aplicável. A descoberta precisa produzir ao menos um teste para frameworks suportados. As execuções normal e instrumentada devem concordar na contagem e no resultado. Na estratégia por caminhos, cada obrigação só conta quando um teste que alcançou o ponto também tem um oráculo reconhecido para o tipo esperado. O pareamento é feito por teste, inclusive quando uma classe candidata verifica tipos diferentes. Aprovação na base e falha de asserção no head produzem `POSSIBLE_REGRESSION`; a direção inversa pode produzir `BEHAVIOR_CHANGE`.
6. **Entrega.** O relatório lista elegibilidade, respostas, bloqueios, erros e vereditos por método. O Java aprovado fica em `validated/<raiz-de-testes>/`, com links para baixar no HTML. As fontes candidatas e os registros da avaliação ficam nos artefatos da tentativa. A ferramenta preserva os arquivos versionados. O revisor decide quais testes incorporar.

### Mutação com PIT

A opção `mutation.enabled` ativa o motor Gregor. O executor gera candidatos para a sobrecarga selecionada, com escopo excepcional ou de método inteiro. O operador adicional de troca de tipo se aplica a lançamentos elegíveis e aos pares de tipos configurados. O mesmo painel é avaliado com a suíte original e com o teste gerado. O relatório distingue falhas de asserção, exceções inesperadas, falta de alcance e resultados inconclusivos. Em `validation.level: mutation`, a validação exige efetivamente detectar um sobrevivente da suíte existente. Sobreviventes podem incluir mutantes equivalentes.

## Execução manual em código confiável

A CLI em Java usa Docker por padrão. O Python dentro da imagem prepara os snapshots, coordena a execução e carrega as dependências do WIT original, que usa Z3 e SymPy. O modo `runtime: local` usa o mesmo executor e exige Python no host. Veja [o guia de configuração](docs/configuracao.md) para instalar as ferramentas e rodar a CLI.

A interface antiga `python -m wit_check --files` foi aposentada. As opções de escopo `diff`, `target` e `project` da CLI Java selecionam o código versionado a analisar. Respostas gravadas podem ser reproduzidas com `--responses PASTA`.

## Relatório e política de bloqueio

- `wit-check-out/wit-check-pr-comment.md` resume cobertura antes/depois e mutação. A ação inclui esse resumo no GitHub Actions.
- `wit-check-out/wit-check-report.json` contém as revisões, condições adicionadas/removidas, fonte, grafo, medições e vereditos. Cada `branches_to_sites` registra origem, destino e evidência da suíte e do teste novo. O valor nulo significa ausência de medição válida.
- `wit-check-out/diagnostic/cases/<case>/` contém o prompt-base. `attempt-N/` guarda a resposta e `attempt-N/results/cases/<case>/` guarda o Java candidato. `generation.json` e `validated/` registram o desfecho da geração. Restrinja o acesso aos artefatos porque contêm trechos do projeto.
- Código 0 indica que nenhum bloqueio configurado ocorreu. Código 1 bloqueia possível regressão, falha da suíte, falha de instrumentação ou violação de política. Código 2 indica falha de preparação ou de ferramentas.
- `strict` bloqueia também abstenção, limite de pedidos, caso removido, saída inválida, mudança de comportamento ou validação incompleta. `fail-on-gap` exige cobertura dos pontos e ramos identificados no alvo novo. `fail-on-survivor` exige que cada mutante produzido tenha sido morto. Nenhum candidato aplicável aparece como não avaliado.

## Escopo inicial

Suporte a um módulo por vez, com fontes em `src/main/java` e testes JUnit em `src/test/java`. Configure `source-root`, `test-root` e `release` na ação. A imagem usa JDK 17. A CLI aceita dependências previamente compiladas via `--classpath`. A configuração aceita JARs e recursos de teste explícitos. A resolução automática de dependências Maven e Gradle, módulos múltiplos e processadores de anotações continuam fora do escopo. O modo autônomo continua disponível. A CLI Java detecta JUnit 4, JUnit 5 e TestNG em módulos com uma configuração inequívoca. A análise padrão do WIT é não modular.
