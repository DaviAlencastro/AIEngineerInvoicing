# Avaliação de qualidade — cinco casos

## Separação obrigatória

1. `mvn verify`: testes determinísticos, sem provedor real.
2. `scripts/evaluate.ps1`: execução explícita contra o provedor, com custo e envio de texto.
3. Revisão humana: valida afirmações, referências e suficiência das evidências.

O exemplo `evaluation/synthetic.json` tem `reviewedByUser: false`. É um ensaio técnico, não o aceite dos documentos reais.

## Manifesto privado

Crie um arquivo em `evaluation/private/`, ignorado pelo Git. O formato é o mesmo do exemplo sintético:

```json
{
  "reviewedByUser": true,
  "documents": ["documentos/contrato.pdf", "documentos/politica.txt"],
  "cases": [
    {
      "id": "direct",
      "conversation": "contract",
      "question": "Qual é o prazo de pagamento?",
      "retrievalQuestion": "Qual é o prazo de pagamento no contrato?",
      "expectedStatus": "ANSWERED",
      "expectedDocuments": ["contrato.pdf"],
      "expectedEvidence": ["30 dias"],
      "expectedAnswer": "Pagamento em até 30 dias após emissão."
    }
  ]
}
```

O exemplo abrevia os casos: **o arquivo executável deve conter exatamente cinco**. Documentos são resolvidos em relação à pasta do manifesto; caminhos absolutos também funcionam. `expectedDocuments` usa nomes de arquivo únicos. `expectedEvidence` contém trechos literais curtos para diagnóstico de recuperação. Não use correspondência textual como prova de fundamentação.

Casos na mesma `conversation` compartilham histórico e executam na ordem declarada. Para follow-up, `retrievalQuestion` é a consulta autossuficiente esperada para avaliar a recuperação separadamente. Essa consulta de diagnóstico é independente da contextualização efetivamente realizada no fluxo da conversa; não é uma transcrição de seu trace interno.

Cobertura:
- Resposta direta presente.
- Paráfrase sem palavras exatas.
- Follow-up dependente do histórico.
- Informação ausente.
- Combinação de documentos ou conflito, conforme o material.

Não marque `reviewedByUser: true` antes de revisar perguntas e evidências esperadas.

## Executar

```powershell
./scripts/evaluate.ps1 -EnvFile 'C:\caminho\config.env' -ChatModel gpt-4.1-mini -EmbeddingModel text-embedding-3-small -Manifest evaluation/private/cases.json -ConfirmExternalCalls
```

A avaliação utiliza H2 e originais em um diretório isolado `target/evaluation-<uuid>/`, sem alterar o conjunto de documentos usado pela aplicação normal. Um diretório novo é criado a cada execução; testes não apagam dados existentes.

O manifesto é executado como `EvaluationIT`, excluído dos padrões dos testes comuns. O script habilita explicitamente `RUN_REAL_EVALUATION=true`.

## Relatório e interpretação

`evaluation/results/report-<uuid>.json`, ignorado pelo Git, contém:
- Pergunta, status e resposta esperados.
- Fragmentos recuperados pela consulta de diagnóstico, com documentos e scores.
- Resposta real, referências e erros seguros.
- Correspondência de status.
- Presença dos documentos esperados nas citações.
- Presença dos trechos esperados na recuperação.
- `manualGroundingReview: PENDING_USER_REVIEW`.

O relatório contém texto documental e deve ser protegido como os originais. Não envie ao Git.

Quando o manifesto ainda não foi revisado, o processo pode concluir com divergências de expectativas, reportadas explicitamente. Isso **não significa aprovação de qualidade**. Quando `reviewedByUser` é verdadeiro, o teste exige correspondência das cinco expectativas automáticas. A aprovação de fundamentação continua sendo humana; o runner nunca marca a revisão como concluída.

Para cada resposta, revise:
1. A busca encontrou a evidência correta? Há trechos irrelevantes?
2. Cada afirmação é sustentada pelos trechos citados?
3. Documento e página/linhas permitem conferir a resposta?
4. O sistema se absteve quando necessário?
5. Follow-up preservou a intenção e o idioma?
6. Divergências foram explicadas sem inferir precedência?

Registre sua conclusão por caso em uma cópia privada do relatório. Não existe garantia geral de precisão a partir de cinco casos, nem uma métrica automática de sustentação semântica.
