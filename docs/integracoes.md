# WITCheck no Maven, IntelliJ e VS Code

Use Git, Java 17 ou superior, Python 3 e Docker para rodar a CLI. A execução padrão usa o Docker para o código avaliado e o WIT original. As chaves dos modelos ficam no ambiente do processo e são gerenciadas pela CLI. As IDEs executam a mesma CLI sob demanda.

## Maven

No repositório do WITCheck, instale a versão de desenvolvimento com `mvn -B clean install`. No projeto a analisar, adicione o plugin ao `pom.xml`.

```xml
<build>
  <plugins>
    <plugin>
      <groupId>io.github.marcelomamorim</groupId>
      <artifactId>witcheck-maven-plugin</artifactId>
      <version>0.2.0-SNAPSHOT</version>
      <executions>
        <execution><goals><goal>check</goal></goals></execution>
      </executions>
      <configuration>
        <scope>project</scope>
      </configuration>
    </plugin>
  </plugins>
</build>
```

`mvn verify` escreve os relatórios em `target/wit-check/<execução>/`. O artefato Maven contém o executor e o Dockerfile. Para carregar uma política, use `-Dwitcheck.config=.witcheck.yml`. Para comparar revisões, use `-Dwitcheck.scope=diff -Dwitcheck.base=main -Dwitcheck.head=HEAD` e remova a configuração de escopo fixo do POM. Para histórico, use `-Dwitcheck.history=true -Dwitcheck.base=<SHA>`.

Uma integração Java própria pode declarar `io.github.marcelomamorim:witcheck-core:0.2.0-SNAPSHOT` em `dependencies` e chamar `io.github.witcheck.WitCheck.execute(...)`. A execução automática no ciclo de build usa o plugin Maven.

## CLI e relatórios

A CLI fica em `core/target/witcheck-core-0.2.0-SNAPSHOT-cli.jar` depois do build. Use uma pasta nova para cada relatório.

```bash
java -jar "$WITCHECK_CLI" --repo . --scope project --dry-run --out /tmp/wit-projeto
java -jar "$WITCHECK_CLI" --repo . --scope diff --base HEAD^ --head HEAD --dry-run --out /tmp/wit-diff
java -jar "$WITCHECK_CLI" --repo . --history --base "$BASE_SHA" --head HEAD --out /tmp/wit-historico
```

- `expaths.html` e `expaths.json` mostram as condições, os exemplos de entrada quando disponíveis e o CFG do bytecode. Pesquise método, tipo ou condição. Expanda **Explorar o grafo** para ampliar, selecionar nós e alternar os tratadores possíveis. **Localizar lançamento no grafo** realça instruções de lançamento explícito na linha indicada pelo WIT.
- `history.html` e `history.json` mostram os caminhos adicionados e removidos na visão do WIT entre cada commit e seu primeiro pai. Um merge é atribuído à diferença em relação ao primeiro pai. A base precisa estar nessa cadeia. Cada execução aceita até 100 commits. Pesquise por método, tipo, condição ou SHA e filtre adições e remoções.
- `wit-check-report.json` preserva a análise detalhada. Um CFG mostra a estrutura do bytecode. Os caminhos listados são os que o WIT conseguiu inferir com a configuração usada.
- `generation-paths.json` detalha os caminhos selecionados. As fontes candidatas ficam na pasta da tentativa, e as fontes que satisfazem a validação ficam em `validated/`.

## Geração de testes

Escolha `--selection all` para incluir todos os caminhos que o WIT marcou com `maybe: false` nos métodos selecionados. Use `--selection uncovered` para incluir caminhos vinculados a um ponto com ausência de alcance observada na suíte. Casos sem mapeamento ou sem medição ficam fora de `uncovered`. O limite `max_methods` e os tetos de requisições e custo continuam aplicáveis. Cada método selecionado gera um pedido que enumera os seus caminhos selecionados. A validação registra evidência para cada caminho pedido.

Use `--dry-run` para visualizar a seleção sem consultar um modelo. Habilite geração explicitamente e defina os limites em `.witcheck.yml` antes de retirar essa opção da CLI. [Política de geração e orçamento](configuracao.md)

```bash
java -jar "$WITCHECK_CLI" --repo . --config .witcheck.yml \
  --scope project --selection uncovered --dry-run --out /tmp/wit-lacunas
```

## IntelliJ e VS Code

- **IntelliJ IDEA.** Em `ide/intellij`, use JDK 21 e execute `gradle buildPlugin`. Instale o ZIP de `build/distributions/` pelo diálogo de plugins. Abra a janela pelo ícone **WITCheck** na barra lateral direita. As ações usam a CLI importada do POM. Projetos sem essa dependência podem configurar um JAR local pelo painel.
- **VS Code.** Em `ide/vscode`, execute `npx @vscode/vsce package`. Instale o arquivo `.vsix` com **Extensions → Install from VSIX**. Configure `witcheck.cliJar` com o caminho absoluto do JAR e use a paleta de comandos. A extensão requer um workspace confiável.

As duas integrações oferecem inspeção, comparação, histórico e geração optativa. Use um checkout Git no workspace e uma política `.witcheck.yml` confiável. As extensões executam a CLI sobre os commits. Salve suas alterações em um commit antes de analisá-las.

### IntelliJ com CLI declarada no POM

Adicione a dependência abaixo ao módulo que o IntelliJ analisa. A versão de desenvolvimento precisa estar no repositório Maven local, instalada com `mvn -B install` na raiz do WITCheck. Use a versão publicada quando ela estiver disponível no seu repositório Maven.

```xml
<dependencies>
  <dependency>
    <groupId>io.github.marcelomamorim</groupId>
    <artifactId>witcheck-core</artifactId>
    <version>0.2.0-SNAPSHOT</version>
    <classifier>cli</classifier>
    <scope>test</scope>
  </dependency>
</dependencies>
```

Sincronize o projeto Maven no IntelliJ. O plugin procura uma única CLI importada no módulo do arquivo ativo. Quando o módulo não tem a dependência, procura no projeto. Se houver múltiplas versões ou o Maven ainda não tiver resolvido a dependência, use **Configurar JAR manualmente**. O classificador `cli` identifica o JAR executável. A dependência usa escopo de teste e o plugin Maven para `mvn verify` pode ser configurado separadamente.

### Painel lateral do IntelliJ

Abra **WITCheck** na barra lateral direita ou por **View → Tool Windows → WITCheck**.

| Ação | Resultado |
| --- | --- |
| **Analisar arquivo ativo** | Exibe condições inferidas, exemplos e grafo para os métodos do Java selecionado no editor, no commit atual. |
| **Analisar projeto** | Inspeciona o módulo inteiro na revisão atual. |
| **Histórico de commits** | Localiza o commit que introduziu ou removeu cada caminho no intervalo informado. |
| **Comparar PR** | Busca o PR por número no remoto GitHub `origin` e compara o seu head com a base comum da branch de destino. Oferece a diferença acumulada e a trilha por commit. |
| **Gerar testes** | Permite escolher todos os caminhos elegíveis ou só lacunas medidas, sob a política de geração do projeto. |

A comparação de PR usa as credenciais Git já configuradas e grava referências de análise em `refs/witcheck/`. Ela preserva a branch em uso e a árvore de trabalho. Para um PR que exige credenciais, confira se `git fetch origin` funciona no terminal. A trilha por commit usa o primeiro pai. Em uma história de merge para a qual a base comum fique fora dessa cadeia, use a diferença acumulada.

No relatório, uma condição é a pré-condição que o WIT inferiu para o tipo de exceção. A linha associa a condição a possíveis nós de lançamento. Arestas laranja são entradas possíveis de tratadores. Esses elementos estruturais ajudam a localizar trechos para revisão. A evidência de execução e o oráculo ficam nos relatórios de diagnóstico.

## Publicação

O [guia de publicação](publicacao.md) descreve a configuração das contas, o empacotamento, a validação e o envio ao Maven Central, ao JetBrains Marketplace e ao Visual Studio Marketplace.
