# Document Intelligence — teste local

Monólito Java 21 / Spring Boot com REST, PDF/TXT, processamento assíncrono, embeddings persistidos em H2 e perguntas com histórico em memória. Não exige Docker, banco separado nem frontend.

## 1. Pré-requisitos no Windows

- JDK **21**, com `java` no `PATH` e `JAVA_HOME` configurado.
- Maven **3.9+**, com `mvn` no `PATH`.
- Acesso ao proxy SAP Hyperspace e credenciais válidas.
- Espaço local para originais, H2 e arquivos temporários.

Confira:

```powershell
java -version
mvn -version
```

Se necessário, configure apenas o terminal atual:

```powershell
$env:JAVA_HOME = 'C:\caminho\para\jdk-21'
$env:PATH = "$env:JAVA_HOME\bin;C:\caminho\para\apache-maven\bin;$env:PATH"
```

Execute os comandos a partir de `TesteEfetivo/`.

## 2. Configuração da IA

O `.env` existente pode permanecer fora do repositório. O script lê o caminho informado e **não imprime nem copia credenciais**. Formato: `NOME=valor`, opcionalmente com aspas; não há interpolação de variáveis nem suporte a valores multilinha.

Variáveis:

| Variável | Uso |
|---|---|
| `LLM_BASE_URL` | URL do proxy; HTTPS ou HTTP em loopback |
| `LLM_API_KEY` | Credencial, nunca versionada |
| `LLM_MODEL` | Modelo de geração disponível no proxy |
| `EMBEDDING_MODEL` | Modelo de embeddings; **não inferido do modelo de chat** |
| `LLM_CHAT_PATH` | Opcional: caminho da geração |
| `LLM_EMBEDDINGS_PATH` | Opcional: caminho dos embeddings |
| `APP_DATA_DIR` | Opcional: diretório de dados; padrão `./data` |
| `APP_PORT` | Opcional: porta; padrão `8080` |
| `RETRIEVAL_MIN_SCORE` | Opcional: limiar de similaridade; padrão `0.25`, requer avaliação |
| `RETRIEVAL_RELATIVE_SCORE` | Opcional: corte relativo ao melhor score; padrão `0.65`; `0` desabilita esse corte |
| `LLM_TEMPERATURE` | Opcional: padrão `0`; valor vazio omite a opção para modelos incompatíveis |

Se a URL termina em `/v1`, os caminhos padrão são `/chat/completions` e `/embeddings`. Caso contrário, são `/v1/chat/completions` e `/v1/embeddings`.

O proxy foi validado com `gpt-4.1-mini` e `text-embedding-3-small` (1.536 dimensões). O valor original `gpt-6.1-Terra` foi rejeitado pelo proxy com `INVALID_MODEL`. O `.env` original **não foi modificado**.

É possível substituir os modelos somente no processo:

```powershell
$envFile = Join-Path $env:USERPROFILE 'Documents\VagaGLO\.env'
./scripts/test-proxy.ps1 -EnvFile $envFile -ChatModel gpt-4.1-mini -EmbeddingModel text-embedding-3-small -Models -Chat -Embeddings
```

```powershell
./scripts/run.ps1 -EnvFile $envFile -ChatModel gpt-4.1-mini -EmbeddingModel text-embedding-3-small
```

O script executa `mvn verify` e inicia o JAR em `http://127.0.0.1:8080`. `-SkipBuild` usa o JAR já construído. Pare com `Ctrl+C`.

O Spring Boot não carrega `.env` sozinho. Alternativamente, configure as variáveis no terminal e execute:

```powershell
mvn --batch-mode --no-transfer-progress verify
java -jar target/document-intelligence-0.1.0.jar
```

Sem configuração de IA a API pode listar e registrar documentos, mas o processamento falha com código explícito. **Configure embeddings antes do primeiro upload**: não há reprocessamento nesta versão.

## 3. Fluxo de uso

### Upload e consulta

```powershell
curl.exe -sS -F 'files=@evaluation/fixtures/contract.txt' http://127.0.0.1:8080/api/documents
curl.exe -sS -F 'files=@evaluation/fixtures/contract.txt' -F 'files=@evaluation/fixtures/policy.txt' http://127.0.0.1:8080/api/documents
Invoke-RestMethod http://127.0.0.1:8080/api/documents
```

Upload individual novo retorna `202` com `{ duplicate: false, document: ... }`. Duplicado retorna `200`, `duplicate: true` e o registro existente. Upload múltiplo retorna `200` com resultados individuais e seus respectivos códigos.

Consulte `GET /api/documents/{id}` até o documento estar `READY` ou `FAILED`. Não há download: GET retorna metadados, estado, localização lógica e motivo de falha, sem caminho interno do arquivo.

### Criar conversa e perguntar

```powershell
$base = 'http://127.0.0.1:8080'
$conversation = Invoke-RestMethod -Method Post "$base/api/conversations"
$id = $conversation.conversationId
$body = @{ question = 'Qual é o prazo de pagamento no contrato?' } | ConvertTo-Json
Invoke-RestMethod -Method Post "$base/api/conversations/$id/questions" -ContentType 'application/json; charset=utf-8' -Body ([Text.Encoding]::UTF8.GetBytes($body))
$body = @{ question = 'E qual é a multa se eu atrasar?' } | ConvertTo-Json
Invoke-RestMethod -Method Post "$base/api/conversations/$id/questions" -ContentType 'application/json; charset=utf-8' -Body ([Text.Encoding]::UTF8.GetBytes($body))
Invoke-RestMethod "$base/api/conversations/$id"
```

As respostas incluem `ANSWERED`, `INSUFFICIENT_EVIDENCE` ou `CONFLICTING_EVIDENCE`. Afirmações possuem marcadores `[1]`, `[2]`, associados às referências e aos trechos reais. Falhas do provedor retornam erro HTTP, não falsa ausência de evidências.

Veja o contrato completo em [docs/api.md](docs/api.md).

## 4. Testes

```powershell
mvn --batch-mode --no-transfer-progress verify
```

Testes comuns são determinísticos, usam fixtures sintéticas e servidor HTTP simulado para IA. Não acessam o proxy, não exigem credenciais nem Docker. O teste de reinício fecha e reabre um H2 em arquivo, verificando originais, embeddings, falhas e perda do histórico. Há também testes com Tomcat real em loopback para validar multipart e erros REST.

Relatórios: `target/surefire-reports/`. Artefato: `target/document-intelligence-0.1.0.jar`.

### Avaliação real, opcional e com custo

```powershell
./scripts/evaluate.ps1 -EnvFile $envFile -ChatModel gpt-4.1-mini -EmbeddingModel text-embedding-3-small -ConfirmExternalCalls
```

Executa cinco casos sintéticos, incluindo follow-up e conflito. Não usa nem altera os dados normais da aplicação. Gera relatório privado em `evaluation/results/` com recuperação, referências, resposta e expectativas.

O conjunto sintético **não substitui os cinco casos revisados pelo usuário**. Para usar seus documentos, crie um manifesto privado em `evaluation/private/` e passe `-Manifest`. Consulte [docs/evaluation.md](docs/evaluation.md).

## 5. Persistência e limites

- Até 10 documentos, incluindo `FAILED`; duplicados não consomem capacidade.
- Até 20 MB por documento; até 10 páginas por PDF; até 50 mil caracteres extraídos.
- Até 10 arquivos por requisição; limite total multipart de 205 MB. Acima do limite global, a requisição inteira é rejeitada antes da aplicação. Dentro dele, erros por arquivo são independentes.
- TXT em UTF-8, com BOM opcional. PDF com assinatura `%PDF-` no início.
- PDF digitalizado ou criptografado falha; PDF misto usa somente texto extraível e informa a ausência de OCR.
- Dois processamentos simultâneos e cinco perguntas simultâneas.
- Conversas: até 20, expiração em 60 minutos de inatividade, até 10 turnos, com orçamento de contexto adicional. GET da conversa conta como atividade.
- Uma pergunta por vez por conversa; falhas não são inseridas como respostas no histórico.
- Documentos e vetores sobrevivem ao reinício. Conversas não sobrevivem.
- Trabalhos interrompidos são marcados `FAILED` antes de aceitar requisições; não são retomados.
- Sem exclusão ou reprocessamento: reenviar documento com falha continua sendo duplicado.

H2 está em `data/database/`; originais em `data/documents/`. Flyway aplica as migrações automaticamente. Não execute duas instâncias sobre o mesmo diretório. Alterar URL/caminho/modelo/dimensão dos embeddings pode tornar os vetores incompatíveis; não há migração automática de embeddings. Para um conjunto de teste independente, configure outro `APP_DATA_DIR`, sem apagar o anterior.

Para backup, pare a aplicação e copie **todo** o diretório de dados, mantendo originais e banco juntos. Inconsistências e arquivos órfãos são sinalizados; não há remoção automática no reinício.

## 6. Segurança e limitações

Somente localhost, sem autenticação. Não exponha esta versão na rede. Documentos são enviados ao provedor para embeddings e, quando recuperados, geração. Armazenamento local **não significa processamento offline**.

Não há criptografia própria de arquivos/banco; proteja o diretório com permissões do Windows e criptografia de disco. Evite habilitar logs HTTP/IA em nível DEBUG/TRACE. Credenciais, originais reais e relatórios de avaliação não entram no Git.

Verificação de referências prova que o trecho foi fornecido, **não que cada afirmação é semanticamente sustentada**. A avaliação humana continua necessária. A busca não tem índice vetorial, o histórico é limitado e cinco casos não demonstram precisão geral. Um modelo que não respeite o JSON solicitado produz `INVALID_GROUNDED_RESPONSE`.

Arquitetura: [docs/architecture.md](docs/architecture.md). Decisões: [docs/decisions.md](docs/decisions.md). Validação executada e ferramentas locais: [docs/validation.md](docs/validation.md).
