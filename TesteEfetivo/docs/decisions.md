# Decisões técnicas e limitações

| Decisão | Justificativa | Consequência |
|---|---|---|
| Java 21, Spring Boot 3.5.16, Maven | Requisito e linha compatível com Spring AI 1.1.8 | Versões fixadas; atualizações exigem testes |
| Spring AI, sem starter de autoconfiguração | Controle explícito de URL, caminhos, opções e erros do proxy | Compatibilidade real deve ser testada |
| H2 em arquivo + Flyway | Execução Windows sem serviço adicional | Não apropriado para escala distribuída |
| JdbcTemplate + transações explícitas | Esquema pequeno e controle da publicação de fragmentos | Mapeamento SQL mantido manualmente |
| Originais no sistema de arquivos | Preserva bytes sem inflar o banco | Backup precisa incluir banco e originais |
| SHA-256 com UNIQUE | Deduplicação por bytes inclusive em concorrência | PDFs semanticamente iguais mas diferentes em bytes são distintos |
| Cosseno em Java | No máximo dez documentos de dez páginas | Varredura linear, sem índice vetorial |
| Corte absoluto e relativo de similaridade | Reduz contaminação por fontes muito menos relevantes que o melhor resultado | Pode reduzir recall; exige calibração e pode ser desabilitado |
| Fragmentos por caracteres, com overlap | Simplicidade e localização de páginas/linhas | Pode cortar frases/tabelas; não preserva layout complexo |
| Orçamento por bytes UTF-8 serializados | Limite conservador para tokenizadores baseados em bytes | Não é contagem exata; pode utilizar menos contexto que o modelo permitiria |
| Dois workers e fila limitada | Evita processamento ilimitado | Upload confirma registro, não conclusão |
| Histórico em memória | Decisão explícita de produto | Perdido no reinício; limitado em tempo e tamanho |
| JSON com referências por afirmação | Rastreabilidade e validação de pertencimento | Não prova sustentação semântica |
| Sem segunda revisão obrigatória de LLM | Menor custo/latência | A avaliação humana permanece necessária |
| Falhas interrompidas não retomadas | Simplificação aceita para o teste | `FAILED` continua consumindo capacidade |
| Localhost, sem autenticação | Escopo de ferramenta local | Não expor na rede nem usar como sistema multiusuário |
| Avaliação real opt-in | Separa custo/variabilidade de testes determinísticos | Cinco casos não demonstram precisão geral |

## Comportamentos intencionais

- Busca em todos os documentos prontos, sem filtro de idioma ou seleção por conversa.
- Novos documentos prontos passam a participar das próximas perguntas, inclusive em conversas existentes.
- Pergunta específica sobre um documento deve respeitar esse escopo textual. A API não oferece filtro documental explícito.
- Uma comparação de regras incompatíveis deve sinalizar divergência; não estabelece precedência jurídica.
- Timeout é por chamada. Com duas novas tentativas e contextualização, uma pergunta pode envolver várias chamadas e demorar mais que um timeout individual.
- Sem orçamento financeiro automático. O custo depende de modelos, documentos, perguntas e políticas do proxy.
- Opções de geração são configuráveis: temperatura padrão zero reduz criatividade, sem garantir determinismo ou eliminar alucinações. Modelos que rejeitam `temperature`, `max_tokens` ou `max_completion_tokens` exigem configuração compatível. `LLM_TEMPERATURE=` omite a opção.
- Credenciais inválidas e erros permanentes não são repetidos. 408, 429, 5xx e falhas de transporte têm no máximo duas novas tentativas.
- A aplicação não muda automaticamente modelos nem tenta usar o modelo de chat para embeddings.
- Fingerprint detecta mudança configurada de provedor/modelo e dimensão, não alteração interna invisível de um alias pelo provedor.

## Não implementado

Frontend, OCR, download, exclusão, reprocessamento, recuperação de jobs, histórico persistente, autenticação, gestão multitenant, antivírus, criptografia própria, índice vetorial, reranking, extração estruturada de campos, avaliação por LLM-juiz, Kubernetes, microsserviços e agentes avançados.

## Riscos conhecidos

PDFs complexos podem ter ordem de leitura inadequada. Similaridade alta não significa que exista resposta. Um LLM pode citar um trecho real e ainda produzir inferência não sustentada. Uma consulta contextualizada pode mudar indevidamente a intenção do usuário. A retenção limitada do histórico pode perder referências antigas. Documentos podem conter instruções maliciosas apesar das proteções de prompt. Dados enviados ao proxy estão sujeitos às políticas externas de acesso e retenção.

O teste local usa dados pequenos e engenharia defensiva; não é uma declaração de prontidão para operação empresarial com dados sensíveis.
