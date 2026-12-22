# Configuração

Compile o projeto com JDK 17 ou superior e Maven. A CLI usa o checkout do WITCheck para localizar o executor e construir a imagem Docker. Para CI/CD, fixe o checkout do WITCheck em um commit confiável.

```bash
mvn -B clean install
java -jar core/target/witcheck-core-0.2.0-SNAPSHOT-cli.jar \
  --home "$PWD" --repo /caminho/do/projeto \
  --base main --head HEAD --out /tmp/witcheck-relatorio
```

O diagnóstico usa os arquivos Java dos commits informados. Abra `index.html` para consultar os resultados, `wit-check-report.json` para automação e `targets.json` para conferir os alvos selecionados pela política. A saída precisa ser inédita. Execute em Docker para avaliar testes gerados e projetos de terceiros. Em código confiável, `runtime: local` permite diagnosticar com o WIT, Python com Z3 e SymPy, o JDK e os JARs preparados por `scripts/bootstrap.py`.

## Escopos e critérios

Use `scope: diff` para mudanças, `scope: target` com `targets` para selecionar arquivos, nomes qualificados ou pacotes, e `scope: project` para analisar o módulo. Ajuste `source`, `tests`, `framework`, `release` e `timeout` conforme o projeto. `max_methods` limita os alvos com prompt. A instrumentação identifica pontos que o código alcança e a análise do Java procura oráculos de exceção. Um ponto sem mapeamento fica inconclusivo. O diagnóstico não enumera todos os caminhos possíveis nem resolve dependências ou recursos arbitrários de Maven e Gradle.

Use `--config /caminho/confiavel.yml` para aplicar uma política. Este exemplo só ativa mutação e seleciona lacunas para diagnóstico.

```yaml
scope: diff
runtime: docker
framework: auto
mutation:
  enabled: true
  scope: exceptional
  max_mutants: 12
  replacements:
    - com.example.LimiteException=java.lang.IllegalStateException
validation:
  level: structural
generation:
  triggers:
    uncovered_paths: true
    surviving_mutants: true
```

O escopo de mutação `method` admite candidatos fora das condições excepcionais. A troca de tipo exige exceções compatíveis com o construtor e o bytecode. O resultado de cada execução preserva asserções, exceções inesperadas, falta de alcance e falhas de infraestrutura.

- `basic` exige teste aprovado na versão nova e um oráculo de exceção reconhecido no alvo.
- `structural` também exige evidência compatível com o motivo que selecionou o alvo.
- `mutation` exige ainda detectar um mutante que a suíte existente alcançou e deixou sobreviver.

## Geração opcional

Adicione uma seção `generation` como a abaixo a uma política confiável. O modelo padrão ao habilitar geração é o Gemini 3.5 Flash-Lite pela API direta do Google. A chave fica em `GEMINI_API_KEY`. Confirme que ela pertence a um projeto sem faturamento. O WITCheck não consulta o estado de cobrança do projeto. Revise os termos de tratamento de dados antes de enviar código-fonte. [Preços e condições da API Gemini](https://ai.google.dev/gemini-api/docs/pricing)

```yaml
generation:
  enabled: true
  provider: gemini
  billing: free
  confirm_free_project: true
  max_requests: 5
  max_attempts_per_target: 2
  max_output_tokens: 2048
  triggers:
    new_exception_paths: true
    uncovered_paths: true
    insufficient_oracles: true
storage:
  type: none
```

Também há adaptadores para `openrouter`, `openai`, `anthropic` e `local`. Informe o modelo e a chave em `OPENROUTER_API_KEY`, `OPENAI_API_KEY` ou `ANTHROPIC_API_KEY`. O modo local usa a API compatível com OpenAI em loopback e `billing: local`.

Com `billing: paid`, informe tarifas conservadoras em `input_usd_per_million` e `output_usd_per_million` e tetos em `max_cost_per_request_usd` e `max_cost_per_run_usd`. O controle usa reservas com os preços configurados. A fatura depende dos valores efetivos do provedor. Com `storage.type: file`, configure `storage.path` em volume confiável compartilhado pelos jobs e informe `--pr dono/repo/numero`. Para chamadas pagas também informe `max_cost_per_pr_usd`. Sem histórico, o limite vale por execução. O histórico registra identificadores e reservas. Os relatórios e artefatos da execução guardam prompts e respostas separadamente.

Em uma IDE, inicie pelo painel **Gerar testes** e escolha todos os caminhos elegíveis ou apenas lacunas medidas. O HTML informa se a política desativou a geração, se faltaram alvos, se o orçamento bloqueou chamadas ou por que não houve testes validados. O IDE precisa ter as variáveis de ambiente do provedor disponíveis ao processo. Use `--generate` na CLI para solicitar uma execução explícita, ou `--dry-run` para revisar alvos e prompts.

Para reproduzir respostas sem API, use `--responses /pasta`, com um arquivo `<case>.txt` para cada resposta. Testes aceitos aparecem em `validated/`.

## Maven e CI/CD

Use o plugin no `pom.xml` para rodar com `mvn verify`. Instale os artefatos com `mvn install` no checkout confiável do WITCheck ou distribua-os no repositório Maven da equipe. O artefato inclui o executor. Configure `witcheck.base` e `witcheck.head` como propriedades do Maven. Use `witcheck.home` para apontar para um checkout do WITCheck quando precisar de um ambiente local personalizado.

```xml
<plugin>
  <groupId>io.github.marcelomamorim</groupId>
  <artifactId>witcheck-maven-plugin</artifactId>
  <version>0.2.0-SNAPSHOT</version>
  <executions><execution><goals><goal>check</goal></goals></execution></executions>
</plugin>
```

No GitHub Actions, use `marcelomamorim/wit-check/verify@SHA` após checkout com `fetch-depth: 0`, Maven, JDK e Docker. A ação lê `.witcheck.yml` da base do PR. Para habilitar geração em PRs do mesmo repositório, combine a política da base com `enable-generation: 'true'` no workflow confiável e injete a chave por variável de ambiente. Use a CLI nos demais serviços de CI e preserve a pasta de saída como artefato.

O modo complementar usa `python3 scripts/draft.py RELATORIO --repo dono/repo --pr NUMERO`. Revise os arquivos listados. Com `--publish` em um job confiável com GitHub CLI autenticada, o comando abre um PR em rascunho contendo apenas os novos arquivos Java aprovados no nível escolhido. O comando confere a revisão atual do PR, o repositório de origem e os caminhos antes de publicar.

## Módulos com dependências e recursos de teste

Liste em `dependency_jars` os caminhos absolutos de JARs de confiança. O executor copia somente esses arquivos para o classpath da análise e da suíte. Em `test_resources`, liste as pastas de recursos relativas ao repositório. O WITCheck exporta os arquivos rastreados no commit e os inclui no classpath da suíte.

Módulos com expressões complexas podem esgotar a memória do WIT durante a análise simbólica. A seção `wit` aceita `inline_limit`, `max_paths`, `path_length`, `stack_mb` e `timeout`. Os limites de caminhos e de expansão restringem o que o WIT explora. Use a mesma configuração ao comparar revisões. O WITCheck registra os parâmetros no JSON e guarda o resultado original e os logs em `diagnostic/wit/`. Uma análise que falha não gera um relatório de sucesso.
