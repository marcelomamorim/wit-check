# WITCheck for VS Code

Use the command palette to inspect Java control flow and exceptional paths, compare committed revisions, show a history or request unit tests. Set the application setting `witcheck.cliJar` to the CLI JAR built with Maven. Java 17+, Git, Python 3 and Docker are required by the runner.

The extension runs only in trusted workspaces. It reads the optional `.witcheck.yml` project policy. Generation requires choosing a scope and confirming the request. The policy must enable generation and set its limits. Reports, prompts and validated tests are written to the output directory shown in the WITCheck output channel.

[WITCheck documentation](https://marcelomamorim.github.io/wit-check/)
