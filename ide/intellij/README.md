# WITCheck for IntelliJ IDEA

Use the WITCheck submenu under Tools to inspect committed Java code, compare commits, read the history or generate tests. Choose the WITCheck CLI JAR when prompted. The runner uses Git, Java 17+, Python 3 and Docker. A trusted `.witcheck.yml` controls analysis and optional generation limits.

Build the IntelliJ distribution with JDK 21 and Gradle 8.12+ using `gradle buildPlugin`. The ZIP is under `build/distributions`. Install it from Settings → Plugins → Install Plugin from Disk.

[WITCheck documentation](https://marcelomamorim.github.io/wit-check/)

Abra um Java versionado para usar **Analisar arquivo**, **Histórico de commits** e **Comparar PR** acima do editor. A primeira ação pede o JAR da CLI. Use **Tools → WITCheck → Configure CLI JAR** para trocar o arquivo.

[Guia de uso e interpretação dos relatórios](../../docs/integracoes.md#atalhos-no-editor-do-intellij)
