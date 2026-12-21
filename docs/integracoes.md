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

- `expaths.html` e `expaths.json` mostram as condições, os exemplos de entrada quando disponíveis e o CFG do bytecode. Há arestas normais e associações com tratadores possíveis.
- `history.html` e `history.json` mostram os caminhos adicionados e removidos na visão do WIT entre cada commit e seu primeiro pai. Um merge é atribuído à diferença em relação ao primeiro pai. A base precisa estar nessa cadeia. Cada execução aceita até 100 commits.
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

- **IntelliJ IDEA.** Em `ide/intellij`, use JDK 21 e execute `gradle buildPlugin`. Instale o ZIP de `build/distributions/` pelo diálogo de plugins. Abra **Tools → WITCheck** e informe o caminho do JAR.
- **VS Code.** Em `ide/vscode`, execute `npx @vscode/vsce package`. Instale o arquivo `.vsix` com **Extensions → Install from VSIX**. Configure `witcheck.cliJar` com o caminho absoluto do JAR e use a paleta de comandos. A extensão requer um workspace confiável.

As duas integrações oferecem inspeção, comparação, histórico e geração optativa. Use um checkout Git no workspace e uma política `.witcheck.yml` confiável. As extensões executam a CLI sobre os commits. Salve suas alterações em um commit antes de analisá-las.

## Publicação

1. **Maven Central.** Registre e verifique o namespace `io.github.marcelomamorim` no Central Portal. Defina uma versão estável, acrescente metadados de projeto e configure a publicação do POM pai, do núcleo e do plugin. Inclua JARs de fontes e Javadoc, assinaturas e o artefato com classificador `cli`. Guarde o token e a chave de assinatura no ambiente ou no CI. Valide o consumo da versão antes de divulgar as coordenadas. [Guia oficial do Maven Central](https://central.sonatype.org/publish/publish-portal-maven/)
2. **JetBrains Marketplace.** Crie a conta de publicação. Gere o ZIP com `buildPlugin`, rode o Plugin Verifier nas versões da IDE que pretende suportar e teste a instalação. Envie o ZIP e a ficha do plugin ao Marketplace. Para automatizar a publicação, configure um token exclusivo no ambiente da CI. [Guia oficial da JetBrains](https://plugins.jetbrains.com/docs/intellij/publishing-plugin.html)
3. **Visual Studio Marketplace.** Registre o publisher e confirme que seu ID coincide com `publisher` no `package.json`. Valide o `.vsix` localmente, configure a credencial de publicação do publisher e publique o pacote com `vsce publish` ou pelo portal. [Guia oficial do VS Code](https://code.visualstudio.com/api/working-with-extensions/publishing-extension)
