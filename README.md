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

Copie [o workflow de exemplo](examples/wit-check.yml) para `.github/workflows/wit-check.yml` no **repositório Java** depois de publicar esta revisão do WITCheck. Substitua `@main` pelo SHA revisado da ferramenta antes de ativar uma chave. A ação na raiz e a ação em `verify/` usam a CLI Java. O caminho `regression/` aceita a configuração antiga de diagnóstico e usa o mesmo executor.

O workflow reage a push e pull request que alterem arquivos Java. Usa o último commit anterior ao push ou o ancestral comum entre base e ponta do PR. Para branches novas usa o pai do primeiro HEAD recebido. Um commit sem pai exige uma base explícita existente. O título do PR ou assunto do commit entra como descrição da mudança. Use `intent` para informar o contrato esperado.

A ação de diagnóstico roda a suíte e prepara os prompts. O PIT pode ser ativado sem um provedor de IA. Para usar a CLI Java, o plugin Maven ou habilitar geração na CI, consulte o [guia de configuração](docs/configuracao.md).

## Uso via Maven e nas IDEs

A CLI, o plugin Maven e as extensões do IntelliJ e do VS Code usam os mesmos relatórios. O WITCheck analisa fontes Java versionadas, apresenta o grafo de fluxo de controle do bytecode e mostra os caminhos excepcionais inferidos pelo WIT. No IntelliJ, o painel lateral WITCheck analisa o Java ativo, investiga commits e compara PRs. A CLI pode ser importada pelo POM. O relatório permite pesquisar condições, navegar pelo CFG e localizar lançamentos por linha. [Instalação e relatórios](docs/integracoes.md) · [Publicação nos três catálogos](docs/publicacao.md)

## Como funciona

1. **WIT.** O processo executa o [artefato de Marcílio e Furia](https://doi.org/10.6084/m9.figshare.22217014) em cada árvore de produção. O JAR usa Z3 para obter exemplos. Lemos `classes[].methods[]`, `qualifiedSignature`, `pathCojunction`, `exception`, `maybe` e `z3Inputs`. A ausência de anotações pode indicar limitações do analisador. Uma condição estática não prova que uma exceção ocorreu.
2. **Identidade.** O compilador Java resolve tipo, nome e descritor da máquina virtual Java (JVM). Comparamos fonte do método e condições do WIT. Uma assinatura modificada aparece como remoção e adição. Renomeações, mudanças de dependência e efeitos indiretos não têm pareamento automático.
3. **Grafo de fluxo de controle (CFG).** ASM lê o bytecode de cada alvo e registra sucessores normais e tratadores possíveis por intervalo protegido. Os IDs representam instruções da versão local. Não compare IDs entre builds. A partir de cada lançamento explícito (`ATHROW`), entrada de tratador ou chamada candidata a validador, percorremos os predecessores normais para localizar ramos que podem alcançar esse ponto.
4. **Cobertura existente.** A suíte JUnit de cada revisão roda sem sondas e com sondas. Registramos os pontos atingidos e o destino observado de cada desvio no mesmo thread. Cobertura da suíte é agregada. Falhas de instrumentação geram medição desconhecida. O relatório aponta as linhas, os IDs e as arestas sem evidência. `NO_TESTS` significa que a descoberta configurada não encontrou testes.
5. **Prompts.** A estratégia `baseline` deixa as anotações vazias. `wit` usa o mesmo pedido com as anotações. `hybrid` também pede que o modelo satisfaça guardas iniciais para atingir validações internas. As três recebem código antes/depois, intenção e medições. A adaptação da pesquisa WIT-LLM permite abstenção e pede um teste Java autônomo com uma asserção explícita se a exceção faltar. É uma adaptação do princípio de geração orientada à mudança de [Liu et al., FSE 2026](https://boehme-lab.github.io/papers/FSE26-llmtesting.pdf).
6. **Teste diferencial.** O mesmo arquivo compila e roda separadamente nas duas versões. Repetimos com sondas para conferir se o alvo foi alcançado. Aprovação anterior e falha de asserção na nova versão geram `POSSIBLE_REGRESSION`. O sentido inverso gera `BEHAVIOR_CHANGE`. A intenção do PR decide se a diferença é desejada. Não incorporamos automaticamente o teste ao projeto.
7. **Mutação.** O motor Gregor do PIT gera candidatos para a sobrecarga selecionada. Um operador adicional avalia trocas de tipo em lançamentos elegíveis. O WITCheck executa o mesmo painel com a suíte existente e com o teste adicional, registrando falhas de asserção, exceções inesperadas, falta de alcance e resultados inconclusivos. Um mutante sobrevivente pode ser equivalente ao original.

O CFG mede pontos e ramos, sem enumerar todos os caminhos executáveis. Uma chamada de validação pode retornar normalmente. Uma entrada de tratador pode corresponder a um bloco de limpeza. Exceções implícitas, a origem dinâmica e o tipo exato exigem evidência adicional. Um teste que passa pode ter um oráculo incompleto.

## Execução manual em código confiável

A CLI em Java usa Docker por padrão. O Python dentro da imagem prepara os snapshots, coordena a execução e carrega as dependências do WIT original, que usa Z3 e SymPy. O modo `runtime: local` usa o mesmo executor e exige Python no host. Veja [o guia de configuração](docs/configuracao.md) para instalar as ferramentas e rodar a CLI.

A interface antiga `python -m wit_check --files` foi aposentada. As opções de escopo `diff`, `target` e `project` da CLI Java selecionam o código versionado a analisar. Respostas gravadas podem ser reproduzidas com `--responses PASTA`.

## Relatório e política de bloqueio

- `wit-check-out/wit-check-pr-comment.md` resume cobertura antes/depois e mutação. A ação inclui esse resumo no GitHub Actions.
- `wit-check-out/wit-check-report.json` contém as revisões, condições adicionadas/removidas, fonte, grafo, medições e vereditos. Cada `branches_to_sites` registra origem, destino e evidência da suíte e do teste novo. O valor nulo significa ausência de medição válida.
- `wit-check-out/cases/<case>/` contém o prompt e, quando disponível, o teste. Restrinja o acesso aos artefatos porque contêm trechos do projeto.
- Código 0 indica que nenhum bloqueio configurado ocorreu. Código 1 bloqueia possível regressão, falha da suíte, falha de instrumentação ou violação de política. Código 2 indica falha de preparação ou de ferramentas.
- `strict` bloqueia também abstenção, limite de pedidos, caso removido, saída inválida, mudança de comportamento ou validação incompleta. `fail-on-gap` exige cobertura dos pontos e ramos identificados no alvo novo. `fail-on-survivor` exige que cada mutante produzido tenha sido morto. Nenhum candidato aplicável aparece como não avaliado.

## Escopo inicial

Suporte a um módulo por vez, com fontes em `src/main/java` e testes JUnit em `src/test/java`. Configure `source-root`, `test-root` e `release` na ação. A imagem usa JDK 17. A CLI aceita dependências previamente compiladas via `--classpath`. A configuração aceita JARs e recursos de teste explícitos. A resolução automática de dependências Maven e Gradle, módulos múltiplos e processadores de anotações continuam fora do escopo. O modo autônomo continua disponível. A CLI Java detecta JUnit 4, JUnit 5 e TestNG em módulos com uma configuração inequívoca. A análise padrão do WIT é não modular.
