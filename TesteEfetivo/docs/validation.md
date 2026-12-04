# Validação executada

Data: 4 de dezembro de 2026. Ambiente: Windows, JDK 21.0.13.1 e Maven 3.9.11.

## Resultado

- Build e empacotamento: **sucesso**.
- **40 testes determinísticos**: sem falhas.
- Avaliação real adicional: **cinco de cinco expectativas automáticas correspondentes na última execução**.
- Total no comando combinado: **41 testes JUnit**, incluindo o teste que executa os cinco casos reais.
- Integração: SAP Hyperspace, `gpt-4.1-mini` e `text-embedding-3-small`, com 1.536 dimensões.
- Testes incluem H2 em arquivo fechado/reaberto, Tomcat real em loopback, concorrência, timeout, retries, deduplicação e validação de referências.

O `.env` original não foi modificado. O `LLM_MODEL` original foi rejeitado pelo proxy; modelos de teste foram substituídos apenas no processo.

## Observações de qualidade

As primeiras execuções detectaram divergências na classificação de conflitos e contaminação por evidência muito menos relevante. Foram refinadas as instruções de escopo/status, definida temperatura padrão zero e introduzido corte relativo de similaridade, configurável e desativável.

A última execução satisfez as expectativas de status, documentos citados e evidências recuperadas dos cinco casos sintéticos. Isso não demonstra qualidade geral nem garante estabilidade em todas as execuções. O corte relativo pode diminuir recall e precisa ser revisto com os documentos representativos do usuário.

**Pendência de aceite:** fornecer documentos representativos e revisar os cinco casos, incluindo a sustentação de cada afirmação. O conjunto sintético permanece com `reviewedByUser: false`; o runner não marca a revisão humana como concluída.

Relatórios completos estão em `evaluation/results/`, fora do Git. Relatórios JUnit estão em `target/surefire-reports/`. JAR em `target/document-intelligence-0.1.0.jar`.

## Ferramentas locais usadas nesta sessão

Java e Maven não estavam no PATH. Foram utilizadas distribuições portáteis no diretório temporário do OpenCode, sem modificar instalação global nem variáveis permanentes.

Para utilizá-las enquanto esse diretório existir:

```powershell
$tools = Join-Path $env:LOCALAPPDATA 'Temp\opencode\document-intelligence-tools'
$env:JAVA_HOME = Join-Path $tools 'java\jdk-21.0.13.1+2'
$mavenBin = Join-Path $tools 'maven\apache-maven-3.9.11\bin'
$env:PATH = "$env:JAVA_HOME\bin;$mavenBin;$env:PATH"
```

Depois, a partir de `TesteEfetivo/`:

```powershell
$envFile = Join-Path $env:USERPROFILE 'Documents\VagaGLO\.env'
./scripts/run.ps1 -EnvFile $envFile -ChatModel gpt-4.1-mini -EmbeddingModel text-embedding-3-small
```

Para uso contínuo, instale JDK 21 e Maven conforme as instruções do README; o diretório temporário pode ser removido pelo sistema.
