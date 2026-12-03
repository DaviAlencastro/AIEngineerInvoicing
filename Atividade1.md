Exercício 1 — Document Registry
Java Core · Nível inicial
Contexto

Estamos desenvolvendo um sistema corporativo de processamento de documentos fiscais. Antes de permitir o processamento de um documento, precisamos validar sua entrada e garantir que ele não tenha sido recebido anteriormente.

Sua tarefa é desenvolver um pequeno componente Java responsável pelo registro inicial desses documentos.

Requisitos funcionais
1. Receber um documento contendo nome, tipo MIME e conteúdo binário.
2. Rejeitar documentos sem nome, sem conteúdo ou com tipo não permitido.
3. Identificar documentos duplicados, mesmo que tenham nomes diferentes.
4. Registrar documentos válidos com identificador único e data de recebimento.
5. Retornar um resultado indicando se o documento foi aceito, duplicado ou rejeitado.
Critérios de aceitação
Cenário	Resultado esperado
Documento válido	Aceito
Mesmo conteúdo enviado novamente	Duplicado
Mesmo conteúdo com outro nome	Duplicado
Conteúdo diferente	Aceito
Nome vazio	Rejeitado
Documento vazio	Rejeitado
Tipo não permitido	Rejeitado

Restrições técnicas
- Java 21.
- Utilize somente recursos do JDK para implementar a lógica.
- Não utilize Spring Boot neste exercício.
- Não utilize banco de dados.
- Os documentos serão mantidos em memória.
- Prepare testes automatizados com JUnit 5.
