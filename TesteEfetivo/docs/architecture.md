# Arquitetura

## Contexto do produto

```mermaid
flowchart LR
    U[Usuário] -->|Upload PDF/TXT e perguntas REST| A[Document Intelligence Application]
    A -->|Resposta e fontes| U
    A <-->|Originais e conhecimento persistente| S[(Armazenamento local)]
    A <-->|Embeddings e geração| P[Proxy SAP Hyperspace → OpenAI]
```

## Monólito modular

```mermaid
flowchart TD
    API[Controllers REST — loopback] --> D[DocumentService]
    API --> C[ConversationService]
    D --> F[LocalDocumentStorage]
    D --> Q[Fila limitada — 2 workers]
    Q --> X[PDFBox / UTF-8]
    X --> K[Chunker — página ou linhas]
    K --> AI[AiGateway / Spring AI]
    Q --> DB[(H2 + Flyway)]
    C --> H[ConversationStore — memória]
    C --> A[QuestionAnswerer]
    A --> AI
    A --> R[SemanticRetriever — cosseno]
    R --> AI
    R --> DB
    A --> V[Validação de status e referências]
    V --> OUT[Resposta fundamentada]
```

### Fronteiras

- `document`: registro, metadados, armazenamento, deduplicação e reconciliação.
- `processing`: extração limitada, fragmentação e processamento assíncrono.
- `retrieval`: seleção semântica dos fragmentos prontos.
- `conversation`: histórico, concorrência, contextualização e referências.
- `ai`: interface substituível e adaptador OpenAI compatível.
- `shared`: configuração, identificadores de requisição e erros seguros.

Todos os módulos estão no mesmo processo e no mesmo artefato. H2 é embarcado, não um serviço.

## Fluxo de ingestão

```mermaid
sequenceDiagram
    participant U as Usuário
    participant API as REST
    participant F as Arquivos locais
    participant DB as H2
    participant W as Worker
    participant P as Proxy IA
    U->>API: POST /documents
    API->>F: Temporário limitado + SHA-256
    API->>DB: Consultar hash e capacidade
    alt Duplicado
        API-->>U: Registro existente, duplicate=true
    else Novo
        API->>F: Nome UUID controlado, movimento atômico quando disponível
        API->>DB: Registrar PENDING
        API->>W: Enfileirar UUID
        API-->>U: 202, duplicate=false
        W->>DB: PROCESSING
        W->>F: Extrair e fragmentar texto
        W->>P: Embeddings em lotes limitados
        W->>DB: Transação: configuração + fragmentos + READY
    end
```

Falhas de extração/IA terminam em `FAILED`. Fragmentos e `READY` são confirmados juntos. Uma transação SQL não cobre arquivos: o registro usa compensação e o reinício sinaliza inconsistências sem apagar arquivos arbitrariamente.

## Fluxo de pergunta

1. Adquirir exclusão por conversa e uma das cinco posições globais.
2. Selecionar histórico dentro dos limites.
3. Quando houver histórico utilizável, contextualizar a pergunta com o LLM.
4. Gerar embedding da consulta e comparar com vetores dos documentos `READY`.
5. Aplicar limiar absoluto, corte relativo ao melhor score, top-K e orçamento conservador do contexto serializado.
6. Gerar JSON com afirmações e IDs dos fragmentos.
7. Validar status, formato e pertencimento de todas as referências.
8. Montar referências a partir do armazenamento, nunca do texto inventado pelo modelo.
9. Registrar somente o turno concluído e liberar os limites.

O histórico do assistente não é evidência. O sistema não faz execução de ferramentas ou agentes.

## Reinício

A reconciliação ocorre antes do servidor aceitar requisições. `PENDING`/`PROCESSING` anteriores viram `FAILED`. Originais ausentes retiram o documento da busca. Arquivos órfãos/temporários são sinalizados para inspeção manual. Nenhum processamento é retomado e o histórico não é carregado.

## Dados

`documents` contém metadados e estado. `chunks` contém texto, localização e vetor binário. `embedding_configuration` fixa fingerprint de URL/caminho/modelo e dimensão. A credencial não integra o fingerprint nem é persistida.

O código garante unicidade de hash no H2 e serializa registro/capacidade dentro do monólito. O próprio H2 em arquivo impede duas instâncias comuns de abrirem o mesmo banco simultaneamente. Não há coordenação distribuída.
