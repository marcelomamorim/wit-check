# Apache Commons Lang · PR #121

O [PR #121](https://github.com/apache/commons-lang/pull/121/files) alterou apenas DiffBuilder.java. O que acontece quando o nome do campo é nulo e os valores são iguais? Antes, a operação podia terminar normalmente. O PR exige IllegalArgumentException antes de comparar os valores.

O WIT encontrou **fieldName == null** nas duas sobrecargas depois da mudança, com **maybe=false**. Antes, não havia entrada WIT para essas assinaturas. Os 39 testes de DiffBuilderTest e DiffResultTest passaram nas duas versões. Nenhum atingiu os dois lançamentos novos.

| Sobrecarga de append | Linha no PR | Testes existentes | Teste adicional antes → depois | Novo lançamento atingido |
|---|---:|---|---|---|
| [String, Object, Object](responses/e6753e7e99417af95613.txt) | 839 | 0/1 | Falhou → passou | 1/1 |
| [String, Object[], Object[]](responses/b61d11012070e034b7fc.txt) | 923 | 0/1 | Falhou → passou | 1/1 |

**Ganho observado** — com os dois testes adicionais, os lançamentos novos alcançados passam de 0/2 para 2/2. Cada teste chama a sobrecarga com um nome válido e repete a chamada mudando apenas o nome para null. Usar o mesmo valor nos dois lados evita que uma diferença entre objetos provoque outra exceção. Se a chamada inválida retornar normalmente, o teste lança AssertionError. O resultado BEHAVIOR_CHANGE confirma uma mudança intencional. O teste falharia se o comportamento antigo voltasse.

## Reproduzir

Na raiz do WITCheck, com Git, Docker, Bash e Python 3, execute:

~~~sh
bash examples/commons-lang-121/run.sh
~~~

O script confere as revisões e o único arquivo alterado, compila as dependências da base com a codificação do projeto, ISO-8859-1, e usa Java 17 com alvo Java 8. Os testes rodam em contêineres sem rede. Os resultados ficam na pasta wit-check-out-demo.* indicada no terminal. O WIT roda novamente. Os dois testes foram gerados pelo Codex para esta análise e são reproduzidos via --responses, sem chave ou chamada paga. Os prompts da estratégia hybrid ficam em cases/*/prompt.txt na saída. O caso não mede o efeito causal do prompt ou do WIT sobre um modelo.

## Auditoria

- [Resumo](evidence/wit-check-pr-comment.md) · [JUnit na base](evidence/junit-base.txt) · [Relatório JSON](evidence/wit-check-report.json).
- Em cada item de changes, compare before.wit, after.wit e wit_added. Localize a linha indicada por throwingLine em after.cfg. O nó 6 de cada método tem a instrução ATHROW, existing=false e generated=true. A cobertura registra o alcance e o teste verifica o tipo esperado. O [verificador](verify.py) confere essas evidências.
- Incluímos as duas classes que referenciam DiffBuilder diretamente em src/test. A conclusão vale para esse recorte. Não executamos a suíte inteira do Commons Lang.
- O GitHub registra o PR como fechado sem merge direto. Comparamos a [base](https://github.com/apache/commons-lang/commit/8bb3526317408fba3ae351719feb68703aa5fdbb) com a [proposta](https://github.com/apache/commons-lang/commit/bec30ff404ea52b822ee47d9e6271b789697c19c). O [commit do projeto](https://github.com/apache/commons-lang/commit/b212aa3c6fb91c34a0faccdf783a0a085d40be94) cita #122, mas contém as mesmas duas validações de #121 e acrescenta Javadoc.
- Os trechos do Apache Commons Lang no relatório são distribuídos sob a [licença Apache 2.0](LICENSE.txt). Veja [NOTICE](NOTICE.txt).
