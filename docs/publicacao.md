# Publicação do WITCheck

O repositório contém três entregas independentes. Publique primeiro a CLI no Maven Central ou anexe o mesmo JAR a uma GitHub Release. As duas extensões de IDE pedem o caminho local desse JAR.

Execute os comandos a partir da raiz do clone, a menos que o bloco indique outra pasta. O exemplo usa a versão `0.2.0`; confirme que ela ainda está disponível antes do primeiro envio.

## 1. Maven Central

Artefatos coordenados com o namespace `io.github.marcelomamorim`

| Artefato | Uso |
| --- | --- |
| `witcheck-parent` | POM pai necessário para resolver os módulos |
| `witcheck-core` | Dependência Java para chamar o núcleo |
| `witcheck-core` com classificador `cli` | JAR executável para terminal e IDEs |
| `witcheck-maven-plugin` | Meta `check` para o ciclo de build do projeto consumidor |

1. Entre no [Central Portal](https://central.sonatype.com/) com a conta GitHub `marcelomamorim`. Abra [Namespaces](https://central.sonatype.com/publishing/namespaces) e confirme `io.github.marcelomamorim` como verificado. Se o portal solicitar comprovação, siga o desafio mostrado na tela.
2. No menu da conta, abra **View Account → Generate User Token**. O portal gera um usuário e uma senha próprios para publicação.
3. Adicione uma entrada ao bloco `<servers>` em `~/.m2/settings.xml`. Se já houver um arquivo, preserve os outros servidores. Este exemplo lê as credenciais do ambiente.

```xml
<settings>
  <servers>
    <server>
      <id>central</id>
      <username>${env.CENTRAL_USERNAME}</username>
      <password>${env.CENTRAL_PASSWORD}</password>
    </server>
  </servers>
</settings>
```

No macOS com zsh, carregue o usuário e a senha na mesma sessão de terminal. O valor da senha não é exibido.

```zsh
read 'CENTRAL_USERNAME?Usuário do token Central: '
read -s 'CENTRAL_PASSWORD?Senha do token Central: '
echo
export CENTRAL_USERNAME CENTRAL_PASSWORD
```

4. Use uma chave GPG sua com capacidade de assinatura. Para gerar uma, execute `gpg --full-generate-key`. Copie a impressão digital de `gpg --list-secret-keys --keyid-format long` e publique a **chave pública** para o Central verificar as assinaturas.

```bash
GPG_FINGERPRINT='SUBSTITUA_PELA_IMPRESSAO_DIGITAL'
export GPG_TTY="$(tty)"
gpg --keyserver hkps://keyserver.ubuntu.com --send-keys "$GPG_FINGERPRINT"
```

5. Prepare a versão estável em uma branch de release. O comando atualiza a versão do pai e as referências dos módulos. Revise os três POMs e registre o ajuste com um commit.

```bash
git switch -c release/0.2.0
mvn -B org.codehaus.mojo:versions-maven-plugin:2.18.0:set \
  -DnewVersion=0.2.0 -DprocessAllModules=true -DgenerateBackupPoms=false
git diff -- pom.xml core/pom.xml maven-plugin/pom.xml
git add pom.xml core/pom.xml maven-plugin/pom.xml
git commit -m "Prepare WITCheck 0.2.0 Maven release"
mvn -Pcentral-release -Dgpg.keyname="$GPG_FINGERPRINT" clean verify
```

6. Envie todos os módulos a partir da raiz. O perfil `central-release` adiciona fontes, Javadoc e assinaturas. Ele envia o bundle para validação no portal com publicação manual.

```bash
mvn -Pcentral-release -Dgpg.keyname="$GPG_FINGERPRINT" clean deploy
```

7. Em [Deployments](https://central.sonatype.com/publishing/deployments), abra o envio, confira os três artefatos e clique em **Publish** quando o status estiver **Validated**. Depois de **Published**, confirme o JAR no repositório público e use a versão `0.2.0` em um projeto consumidor. Uma coordenada publicada no Central é imutável.

```bash
curl --fail --location --output witcheck-cli-0.2.0.jar \
  https://repo.maven.apache.org/maven2/io/github/marcelomamorim/witcheck-core/0.2.0/witcheck-core-0.2.0-cli.jar
java -jar witcheck-cli-0.2.0.jar --repo /caminho/do/projeto \
  --scope project --dry-run --out /tmp/witcheck-validacao-central
```

[Namespaces](https://central.sonatype.org/register/namespace/) · [Requisitos dos componentes](https://central.sonatype.org/publish/requirements/) · [Publicação com Maven](https://central.sonatype.org/publish/publish-portal-maven/)

## 2. JetBrains Marketplace

1. Instale JDK 21 e Gradle 8.10.2. O plugin tem ID `io.github.marcelomamorim.witcheck`. Mantenha a versão coerente em `ide/intellij/build.gradle.kts` e `ide/intellij/src/main/resources/META-INF/plugin.xml`.
2. Gere o ZIP oficial e verifique a compatibilidade pelo Gradle. Use o ZIP de `ide/intellij/build/distributions/`. O build mira o IntelliJ IDEA 2024.3.5 e o descritor declara a série 243 como versão mínima. Revise a saída do verificador antes de anunciar as versões suportadas.

```bash
cd ide/intellij
gradle clean buildPlugin verifyPlugin
ls build/distributions/
```

3. No IntelliJ, abra **Settings → Plugins → engrenagem → Install Plugin from Disk** e escolha o ZIP. Abra um projeto Java em Git, acesse **Tools → WITCheck**, aponte para a CLI e teste a inspeção e o histórico.
4. Entre no [JetBrains Marketplace](https://plugins.jetbrains.com/) com sua conta JetBrains. No menu da conta, escolha **Upload plugin**, envie o ZIP e preencha o nome, a descrição, a licença e os links de repositório, suporte e documentação solicitados. Explique na descrição que a extensão requer a CLI local. Submeta para revisão.
5. Para uma atualização, incremente a versão, repita o build e use **Upload update** na ficha do plugin. A primeira entrega usa o portal. As seguintes podem ser automatizadas com Gradle após configurar um token de publicação.

[Publicação no Marketplace](https://plugins.jetbrains.com/docs/intellij/publishing-plugin.html) · [Verificação de compatibilidade](https://plugins.jetbrains.com/docs/intellij/verifying-plugin-compatibility.html)

## 3. Visual Studio Marketplace

1. Entre no [portal de publishers](https://marketplace.visualstudio.com/manage/publishers/) com sua conta Microsoft. Selecione **Create publisher** e registre o ID `marcelomamorim`. Se o ID estiver ocupado, mude `publisher` em `ide/vscode/package.json` para o ID que você controla. O nome da extensão no manifesto é `witcheck`.
2. Instale Node.js 22 e empacote. O comando gera `witcheck-0.2.0.vsix`. Instale o mesmo arquivo no VS Code para conferir o fluxo antes do envio.

```bash
cd ide/vscode
npm exec --yes --package @vscode/vsce -- vsce package
code --install-extension witcheck-0.2.0.vsix
```

3. No VS Code, configure o caminho absoluto em `witcheck.cliJar`. Em um workspace Git confiável, teste **WITCheck: Inspect Exception Paths** e **WITCheck: Show Exception Path History**. A extensão abre o relatório HTML no navegador.
4. No portal do publisher, escolha **New extension → Visual Studio Code**, envie o `.vsix` e acompanhe a validação. A publicação manual dispensa configurar um PAT.
5. Se preferir publicar pelo terminal, crie um PAT do Azure DevOps com escopo **Marketplace → Manage** e organização **All accessible organizations**. Faça login interativo e publique o pacote já testado.

```bash
npm exec --yes --package @vscode/vsce -- vsce login marcelomamorim
npm exec --yes --package @vscode/vsce -- vsce publish --packagePath witcheck-0.2.0.vsix
```

Para atualizar, incremente `version` em `package.json`, gere o novo VSIX e envie-o pelo portal ou pelo terminal.

[Guia de publicação do VS Code](https://code.visualstudio.com/api/working-with-extensions/publishing-extension)
