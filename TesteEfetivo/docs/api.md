# Contrato REST

Base: `http://127.0.0.1:8080`. Sem autenticação; somente uso local. JSON em UTF-8.

## Documentos

### `POST /api/documents`

`multipart/form-data`, campo repetível **`files`**, entre 1 e 10 arquivos.

Novo documento individual: **202 Accepted**.

```json
{
  "duplicate": false,
  "document": {
    "id": "d47adad2-50aa-4a9f-97ea-d0f317473110",
    "name": "contract.txt",
    "mediaType": "text/plain",
    "byteSize": 320,
    "sha256": "<64 caracteres hexadecimais>",
    "state": "PENDING",
    "createdAt": "2026-12-04T10:00:00Z",
    "updatedAt": "2026-12-04T10:00:00Z"
  }
}
```

Duplicado: **200 OK**, `duplicate: true`, mesmo documento e estado atual. O nome original do primeiro registro permanece. Não há nova execução, inclusive quando o registro está `FAILED`.

Múltiplos arquivos: **200 OK**, com resultados na ordem de entrada:

```json
{
  "results": [
    { "index": 0, "status": 202, "duplicate": false, "document": { "id": "...", "state": "PENDING" } },
    { "index": 1, "status": 400, "error": { "code": "INVALID_PDF", "message": "File does not have a PDF signature." } }
  ]
}
```

O exemplo abrevia os metadados. Falhas individuais não revertem os outros registros. Uma violação do limite multipart global de 205 MB ocorre antes do controller e rejeita toda a requisição.

**Registro não significa processamento concluído.** O estado devolvido no registro é uma fotografia; consulte o documento para acompanhar.

### `GET /api/documents`

Retorna array de todos os registros, incluindo falhas, ordenados por criação e identificador. Não há paginação para o limite de dez documentos.

### `GET /api/documents/{id}`

Retorna o registro e, quando disponíveis:
- `pageCount` para PDF.
- `characterCount`.
- `limitation`, incluindo ausência de OCR.
- `failureCode` e `failureMessage`.

Não retorna conteúdo integral, binário nem caminho local. `storageName` nunca é serializado. Identificador inexistente retorna 404.

## Conversas

### `POST /api/conversations`

Sem corpo obrigatório. **201 Created**:

```json
{
  "conversationId": "31b489db-3905-4d8b-9f35-ea6ce1cdd0c0",
  "createdAt": "2026-12-04T10:00:00Z",
  "lastActivity": "2026-12-04T10:00:00Z",
  "turns": []
}
```

Não aceita seleção de documentos; cada pergunta considera todos os `READY` naquele momento. Não há garantia de armazenamento após reinício.

### `GET /api/conversations/{id}`

Retorna a conversa e os últimos dez turnos, cada um com `question`, `response` e `createdAt`. Consulta conta como atividade. Conversa expirada ou perdida após reinício retorna 404.

### `POST /api/conversations/{id}/questions`

```json
{ "question": "Qual é a multa por atraso?" }
```

Pergunta obrigatória, não vazia, até 2.000 caracteres. Resposta **200 OK**:

```json
{
  "conversationId": "31b489db-3905-4d8b-9f35-ea6ce1cdd0c0",
  "status": "ANSWERED",
  "answer": "A multa é de 2% sobre o valor da fatura. [1]",
  "references": [
    {
      "citation": 1,
      "documentId": "d47adad2-50aa-4a9f-97ea-d0f317473110",
      "documentName": "contract.txt",
      "chunkId": "0a0767af-44b3-4b69-8f76-c3b0c786a5d0",
      "lineStart": 1,
      "lineEnd": 6,
      "excerpt": "<fragmento real utilizado>"
    }
  ]
}
```

PDF usa `page` (base 1), sem linhas. TXT usa `lineStart`/`lineEnd` (base 1). A referência identifica o fragmento completo, não um intervalo exato de caracteres da afirmação.

`INSUFFICIENT_EVIDENCE` devolve explicação breve e referências vazias. `CONFLICTING_EVIDENCE` devolve os valores divergentes e suas fontes. Respostas acompanham o idioma da pergunta; os documentos pesquisados não são filtrados por idioma.

Falha de formato ou citação inventada resulta em **502**, sem publicar a resposta nem adicioná-la ao histórico. Uma referência válida não garante, por si só, sustentação semântica de toda afirmação.

## Erros

Respostas de erro e todas as respostas possuem `X-Request-Id`. Erro individual de batch está no envelope; seu identificador de requisição está no cabeçalho.

```json
{
  "code": "DOCUMENT_NOT_FOUND",
  "message": "Document not found.",
  "requestId": "1bdb1ec1-7c80-4d7c-aa99-c38035beae68"
}
```

| HTTP | Exemplos |
|---|---|
| 400 | Entrada inválida, PDF sem assinatura, TXT binário, arquivo vazio |
| 404 | Documento/conversa inexistente, conversa expirada |
| 405 | Método não suportado |
| 409 | Dez documentos atingidos, conversa ocupada, embeddings incompatíveis |
| 413 | Arquivo acima de 20 MB ou requisição acima do limite multipart |
| 415 | Formato diferente de PDF/TXT ou Content-Type REST incorreto |
| 429 | Cinco perguntas simultâneas ou vinte conversas ativas |
| 502 | Provedor rejeitou requisição, indisponível, resposta/citação inválida |
| 503 | Configuração de IA ausente ou requisição interrompida |
| 500 | Falha de armazenamento ou erro interno |

Erros de extração ocorrem em segundo plano e aparecem no documento `FAILED`, não como um segundo retorno do upload. Códigos incluem `PAGE_LIMIT_EXCEEDED`, `TEXT_LIMIT_EXCEEDED`, `NO_EXTRACTABLE_TEXT`, `PDF_PASSWORD_REQUIRED`, `INVALID_TEXT_ENCODING` e `PROCESSING_INTERRUPTED`.
