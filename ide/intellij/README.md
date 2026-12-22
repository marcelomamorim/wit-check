# WITCheck for IntelliJ IDEA

Use the WITCheck submenu under Tools to inspect committed Java code, compare commits, read the history or generate tests. Choose the WITCheck CLI JAR when prompted. The runner uses Git, Java 17+, Python 3 and Docker. A trusted `.witcheck.yml` controls analysis and optional generation limits.

Build the IntelliJ distribution with JDK 21 and Gradle 8.12+ using `gradle buildPlugin`. The ZIP is under `build/distributions`. Install it from Settings → Plugins → Install Plugin from Disk.

[WITCheck documentation](https://marcelomamorim.github.io/wit-check/)

Abra **WITCheck** na barra lateral direita e selecione um Java versionado para analisá-lo. A dependência Maven `witcheck-core` com classificador `cli` fornece o JAR executável ao IntelliJ. Projetos sem essa dependência podem configurar um JAR no painel.

[Guia de uso e integração com Maven](../../docs/integracoes.md#intellij-com-cli-declarada-no-pom)
