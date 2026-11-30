# AjudaNois — realizacao-chamada-monitor

Módulo Java 21 para o monitor, com menu em terminal, banco próprio, recepção RabbitMQ com ACK manual, outbox transacional e Publisher Confirms. O nome do módulo segue o diretório existente no ZIP recebido (`realizacao-chamada-monitor`). A implementação substitui o protótipo `Servidor.java`, `Atividade.java` e `Resultado.java` locais, que usava três questões fixas, a fila `atividades` e uma pool para a correção automática. Não sobrescreva o módulo compartilhado `entidades` do projeto.

## 1. Arquitetura

- `Main.java`: identidade fixa da sessão recebida por `MONITOR_ID` (integração futura com login; **não é autenticação**), seleção de sala, elaboração, revisão e correção de respostas, pódio e finalização.
- `database/Conexao.java`: JDBC e transações.
- `database/AtividadeRepository.java`: acesso às salas vinculadas, gravação de atividades e questões, consultas, correção e fechamento; gravação da outbox nas transações de criação/finalização.
- `database/EventoRecebidoRepository.java`: atualização das cópias e armazenamento durável das respostas, com deduplicação por `messageId`.
- `database/OutboxRepository.java`: registros pendentes, confirmação e falhas, com as colunas fornecidas.
- `monitor/MensageriaMonitor.java`: dois executores independentes (recepção a cada 1 s e publicação a cada 2 s após o término de cada ciclo); conexão/canal exclusivos por tarefa. O consumidor usa `basicGet(fila, false)` e confirma somente depois do commit. Essa escolha simplifica controle de erro/ordem sem depender do antigo `Consumidor`, que rejeitava qualquer exceção sem reentrega. O publicador usa a biblioteca compartilhada `mensageria`.
- `monitor/RegraCorrecao.java`: sugestão de correção exata (ignora capitalização e espaços nas extremidades) e pesos do pódio.

Não foram criados DTOs compartilhados. Os records internos representam resultados de consultas e entrada do menu; os contratos de eventos são JSON explícitos (Map/JsonNode). As classes locais do protótipo não modelavam as chaves do SQL novo, e não é necessário alterar entidades dos demais serviços.

## 2. Instalação no projeto existente

1. Copie `realizacao-chamada-monitor/` para a raiz do repositório. Se já existir o módulo do protótipo, faça backup e substitua seus fontes antigos (há duas versões de `Servidor.java` no ZIP original). Não deixe ambas no mesmo diretório de compilação.
2. Inclua no POM pai (se ainda não estiver presente):

```xml
<module>realizacao-chamada-monitor</module>
```

O POM usa pai `atividade:ajudanois:1.0`, módulo `atividade:mensageria:1.0`, RabbitMQ Java Client 5.26.0, Jackson 2.20.1 e MySQL Connector/J 9.5.0, as versões discutidas anteriormente. Preserve as versões gerenciadas do seu projeto se forem diferentes e compatíveis. Não há dependência externa de terminal, threads ou JDBC.

3. Confira que a biblioteca `mensageria` tem as assinaturas discutidas:

```java
mensageria.ConexaoRabbitMQ.conectar(); // retorna com.rabbitmq.client.Connection
new mensageria.Publicador(canal);
publicador.publicar(String id, String exchange, String routingKey, String payload);
```

O `Publicador` **deve** habilitar `confirmSelect()`, publicar com `mandatory=true`, propriedades `messageId`, `deliveryMode=2`, `contentType=application/json`, esperar `waitForConfirmsOrDie(5000)` e lançar exceção quando houver retorno por falta de rota. O módulo considera sucesso somente se a chamada terminar normalmente. Não use o antigo publicador fire-and-forget. O módulo não inclui outra cópia da biblioteca; se você ainda não a atualizou, use a referência em `integracao/Publicador.java` e confira a conexão compartilhada. No Docker, o host da conexão deve ser o nome do serviço RabbitMQ (`rabbitmq`), com credenciais/vhost compatíveis. Para execução fora do Docker, ajuste a biblioteca para `localhost` ou use configuração por ambiente.

4. Banco de dados: `sql/01-schema.sql` contém as tabelas fornecidas. `sql/02-monitor-migracao.sql` é uma migração adicional **a executar somente uma vez**. Num volume novo, o Docker MySQL executará os dois em ordem. Se o banco já existe, faça backup e execute apenas a migração, conferindo se o índice `idx_outbox_pendentes` ou as colunas já existem. Em banco com dados de atividades antigas, revise/migre os estados e respostas antes de operar; a migração não inventa respostas históricas. Use InnoDB e sessão UTC.

5. Mescle a topologia, sem substituir o `definitions.json` inteiro:

```bash
python3 integracao/mesclar_definitions.py rabbitmq/definitions.json rabbitmq/definitions.novo.json
# revise as mudanças e depois:
mv rabbitmq/definitions.novo.json rabbitmq/definitions.json
```

O fragmento cria `monitor.eventos`, uma dead-letter exchange e `monitor.eventos.erros`, além dos bindings de entrada. A exchange topic `ajudanois.eventos` no vhost `/` deve existir na definição original. Não declara filas no código Java. Se `monitor.eventos` já existe com argumentos diferentes, o RabbitMQ não permite mudar a declaração por simples importação: migre/preserve as mensagens e ajuste a política/topologia sem apagar uma fila com mensagens. A importação de definitions não remove automaticamente filas/bindings antigos.

Os consumidores de outros serviços devem possuir bindings para `atividade.criada` e `correcao.realizada`. Sem uma fila de destino, `mandatory` devolve a mensagem e ela continua PENDENTE. A presença de uma fila de teste não substitui o vínculo do serviço responsável. Confira os contratos antes de conectar em produção.

6. A partir da raiz, compile e inicie:

```bash
mvn clean install -pl realizacao-chamada-monitor -am
# usar o arquivo extra de compose juntamente com o compose original:
docker compose -f docker-compose.yml -f integracao/compose.monitor.yml up -d --force-recreate rabbitmq
docker compose -f docker-compose.yml -f integracao/compose.monitor.yml up -d db-monitor
# sessão interativa do monitor (não execute um segundo monitor publicador simultaneamente):
docker compose -f docker-compose.yml -f integracao/compose.monitor.yml run --rm --build -e MONITOR_ID=10 realizacao-chamada-monitor
```

Adapte o nome do arquivo compose original se for diferente. O fragmento utiliza MySQL 8.4, volume `monitor_mysql_data`, porta local 3307 (remova o mapeamento se não precisar acesso local), `DB_URL`, `DB_USER` e `DB_PASSWORD`. Senhas de exemplo são apenas para desenvolvimento; use segredos e credenciais RabbitMQ por serviço, TLS e permissões restritas na implantação real. A biblioteca compartilhada deve configurar timeouts de conexão e não declarar outra topologia.

### Identidade do monitor e integração futura com login

A interface não solicita um ID nem permite trocar de monitor. `Main.java` lê `MONITOR_ID` uma única vez, antes de iniciar os workers; se estiver ausente, inválido ou não positivo, não abre o menu. A opção `0 - Sair` encerra a sessão; nos submenus, `0` continua voltando ao menu anterior. O ID corresponde a `monitores.aluno_id`; as consultas e operações continuam verificando vínculos ativos e propriedade da atividade no banco local.

O comando Docker acima fornece um ID **somente para desenvolvimento**. A variável de ambiente não comprova autenticação e pode ser manipulada por quem controla o processo. Quando o serviço de login estiver pronto, um inicializador confiável deverá autenticar o usuário, validar seu papel de monitor, fornecer seu ID e impedir que o usuário escolha/altere esse valor. Não aceite uma variável fornecida diretamente por um cliente não confiável como prova de identidade. Caso a arquitetura final use tokens ou sessões remotas, substitua a leitura de `MONITOR_ID` por validação de sessão/token no backend. A integração de autenticação, expiração e revogação ainda não foi implementada.

Nesta versão, os workers continuam vinculados ao processo do terminal; ao sair, encerram junto com a sessão. As pendências permanecem no MySQL/RabbitMQ. Para atender múltiplos monitores simultaneamente ou manter mensageria ativa sem sessão, separe o backend/worker único da interface de sessão e implemente autorização por requisição. Não inicie vários processos publicadores sobre a mesma outbox.

## 3. Contratos de mensagens

Os nomes de eventos e JSON do aluno seguem o coordenador desenvolvido anteriormente. O ZIP não contém o POM, o definitions completo, os contratos dos serviços de sala/monitor/aluno nem a biblioteca `mensageria`; os demais contratos abaixo são propostas de integração, e devem ser alinhados com os produtores/consumidores reais. Todas as mensagens de entrada devem ter propriedade AMQP `message_id` estável e globalmente única (diferente do `id` do aluno/atividade). A propriedade `delivery_mode` deve ser 2; publique com confirmações. Preserve o mesmo `message_id` nas novas tentativas. Prefixos de serviço + ID da outbox são suficientes enquanto IDs não forem reutilizados após restauração/reset de banco; UUID é uma alternativa mais robusta.

Exchange: `ajudanois.eventos`. Fila de entrada: `monitor.eventos`.

| Routing key recebida | Payload exemplo | Efeito |
|---|---|---|
| `aluno.criado`, `aluno.atualizado` | `{"id":10,"nome":"Ana"}` | Atualiza cópia local |
| `aluno.removido` | `{"id":10}` | Desativa aluno |
| `sala.criada`, `sala.atualizada` | `{"id":4,"nome":"Grafos"}` | Atualiza cópia local |
| `sala.removida` | `{"id":4}` | Desativa sala |
| `monitor.designado`, `monitor.criado`, `monitor.atualizado` | `{"aluno_id":10,"sala_id":4}` | Ativa vínculo |
| `monitor.removido` | `{"aluno_id":10,"sala_id":4}` | Desativa vínculo |
| `resposta.enviada` | Ver abaixo | Salva resposta para correção |

A remoção lógica preserva o histórico e a FK `(monitor_id,sala_id)` de atividades. O acesso à sala exige aluno, sala e vínculo ativos. Uma mudança de sala deve enviar remoção do vínculo antigo e designação do novo. Os registros de cópia já existentes nos outros serviços precisam ser sincronizados por carga inicial/republicação; o RabbitMQ não reproduz eventos que foram publicados antes da criação da fila. Mantenha ordem causal por entidade ou evolua os contratos com versão para impedir atualização antiga após remoção. Não há controle de versão neste módulo.

Exemplo de envio pelo microsserviço dos alunos:

```json
{
  "resposta_id": "1b499b5d-6627-45fd-980b-1410b87561bb",
  "atividade_id": 1,
  "aluno_id": 11,
  "enviada_em": "2026-11-28T23:00:00.120Z",
  "respostas": {"7": "A", "8": "B"}
}
```

As chaves de `respostas` são IDs reais das questões publicados no evento da atividade, não índices sequenciais Q1/Q2/Q3. Respostas ausentes contam como incorretas na sugestão; IDs desconhecidos são rejeitados. Cada atividade aceita uma resposta por aluno; reentregas idênticas não duplicam. Envio posterior com outro UUID para o mesmo aluno/atividade é rejeitado. A data deve ser gerada pelo serviço confiável do aluno, não pelo terminal do usuário; o esquema usa precisão de milissegundos. O serviço de aluno é responsável por autenticar o aluno e validar matrícula/participação na sala; a tabela fornecida ao monitor não possui vínculos aluno-sala gerais. O monitor não pode verificar essa autorização por conta própria.

Eventos publicados pelo monitor:

`atividade.criada`:
```json
{"id":1,"sala_id":4,"monitor_id":10,"data_envio":"2026-11-28T23:00:00Z","questoes":[{"id":7,"enunciado":"Questão 1","pontuacao":1.00},{"id":8,"enunciado":"Questão 2","pontuacao":1.00}]}
```
Nunca publica `resposta`/gabarito. O serviço de alunos usa `sala_id` para distribuir a atividade; não precisa criar uma fila RabbitMQ por sala.

`correcao.realizada`:
```json
{"atividade_id":1,"sala_id":4,"monitor_id":10,"aluno_id":11,"resposta_id":"1b499b5d-6627-45fd-980b-1410b87561bb","enviada_em":"2026-11-28T23:00:00.120Z","correta":true,"posicao":1,"pontos":2.00}
```
Para incorretas, `posicao` é `null`, `pontos` é 0. Para corretas fora do pódio, posição é registrada, mas pontos são 0.

O monitor **não publica `atividade.finalizada`**. Nenhum serviço da pilha assina esse evento (o MS6 não tem estado de encerramento) e, sem fila de destino, o envio com `mandatory` volta: o evento ficaria `PENDENTE` para sempre e, como a outbox publica em ordem, travaria todos os eventos seguintes do monitor. O resultado da atividade já sai completo nos `correcao.realizada` da finalização.

Banco criado antes desta correção pode ter um `atividade.finalizada` preso na outbox. Para destravar:
```sql
UPDATE eventos_outbox SET status='DESCARTADO', ultimo_erro='atividade.finalizada sem consumidor'
WHERE routing_key='atividade.finalizada' AND status='PENDENTE';
```

O formato antigo do ZIP (`aluno`, `posicao`, `Q1`, `Q2`, `Q3` na fila `atividades`) não contém ID da atividade, UUID nem data. Não é possível adaptá-lo sem essas informações; o produtor de respostas precisa usar o contrato acima ou fornecer um adaptador confiável com todos os campos.

## 4. Como funciona a correção

1. O monitor recebe uma identidade fixa da sessão e seleciona uma sala na qual está designado. Cria as questões com enunciado, gabarito e peso; o banco gera IDs. A atividade, questões e evento `atividade.criada` são confirmados juntos no MySQL.
2. O worker de recepção armazena os envios em `respostas_recebidas` e registra `eventos_recebidos` na mesma transação. Só então envia `basicAck`. Uma falha de SQL retorna a entrega à fila e pausa até o próximo ciclo; payload inválido vai à DLQ (desde que configurada).
3. Na interface, o monitor vê respostas e gabaritos, aceita a sugestão automática ou marca a atividade inteira correta/incorreta. A tabela `correcoes` possui apenas uma flag de acerto por atividade/aluno, portanto não foi implementada nota parcial por questão. Antes do fechamento, posição é nula e pontos são 0 (provisórios).
4. O monitor finaliza após corrigir todas as respostas locais. A ordenação das corretas usa `enviada_em`, desempate estável pelo UUID. O protótipo do ZIP atribuía 1, 0,75 e 0,5 no pódio. Para usar `questoes.pontuacao`, esta implementação adota como regra **soma dos pesos × 1,00/0,75/0,50** aos três primeiros corretos, zero aos demais. O monitor decide o acerto geral; pesos não representam crédito parcial. Com soma dos pesos 1, a regra coincide com o pódio original. Essa escolha pode ser alterada em `RegraCorrecao.java`.
5. Fechamento, ranking, pontuação e eventos `correcao.realizada` são gravados na mesma transação. Novos envios para atividades finalizadas vão à DLQ. A finalização é local: confirme que o serviço de alunos já encerrou o recebimento e que não há mensagens em trânsito. Não há protocolo distribuído de encerramento; para produção é preciso coordenar prazo/fechamento com o serviço de alunos. Não há reabertura nem edição de correções depois de salvas; essa funcionalidade requer uma regra de negócio adicional.

## 5. Outbox e confirmações

- Criação/finalização registra `PENDENTE` na mesma transação da alteração de negócio.
- Worker publica o JSON já serializado, com `messageId=monitor-<id>`.
- O publicador compartilhado espera a confirmação positiva e verifica retorno sem rota.
- Só depois `outbox.marcarPublicado(id)` executa `UPDATE ... SET status='PUBLICADO', publicado_em=CURRENT_TIMESTAMP, tentativas=tentativas+1, ultimo_erro=NULL`.
- NACK/timeout/sem rota: `registrarFalha` incrementa tentativas e registra erro, preservando `PENDENTE`; canal/ conexão são fechados antes da nova tentativa. Uma falha inicial de conexão fica visível no status, mas não aumenta `tentativas` de um evento individual.
- O código usa uma instância publicadora, uma receptora e o terminal principal. Não execute duas instâncias simultaneamente sem implementar reserva de eventos na outbox. Não compartilha canais entre threads. A interface não aguarda confirmação do RabbitMQ.
- Entrega pelo menos uma vez: falha entre confirmação RabbitMQ e atualização MySQL pode duplicar eventos; consumidores de saída devem deduplicar pela propriedade `message_id` e confirmar após commit. O status PUBLICADO não comprova que o aluno processou a mensagem nem que todas as filas pretendidas existem.
- Uma mensagem de saída inválida pode bloquear os eventos seguintes (preservação da ordem do lote). Monitore `ultimo_erro`, resolva a causa e deixe o worker retomar. Não altere status manualmente para PUBLICADO sem evidência. DLQ precisa de inspeção/reprocessamento; para garantias mais fortes de dead lettering, configure quorum queues e política apropriada. Há necessidade de retenção/limpeza controlada de outbox e IDs já processados, sem remover IDs ainda sujeitos a redelivery.

## 6. Roteiro de teste integrado (a executar no seu ambiente)

1. Após importar definitions, confira a fila `monitor.eventos`, a DLQ e os bindings. Antes de criar uma atividade, configure os bindings de saída nos consumidores reais; em ambiente isolado pode criar uma fila temporária de teste para os três tipos de saída.
2. Pela API/painel RabbitMQ (ou microsserviços produtores), publique `aluno.criado` para IDs 10 e 11, `sala.criada` para ID 4, `monitor.designado` para aluno 10/sala 4. Cada mensagem deve ter um `message_id` distinto. Confira as cópias e `eventos_recebidos`.
3. Inicie a sessão de desenvolvimento com `MONITOR_ID=10`, selecione sala 4, crie uma atividade com 2 questões. Confira que o evento de saída não tem gabaritos. Use os IDs reais no JSON de resposta e envie `resposta.enviada` como aluno 11. Reenvie a mesma mensagem com o mesmo `message_id` para testar deduplicação.
4. No menu de atividades, corrija a resposta, finalize e confira `correcoes`, o pódio e as mensagens de saída.
5. Desligue RabbitMQ antes de criar outra atividade. O cadastro e o evento local devem ser confirmados; o evento permanece PENDENTE. Ligue RabbitMQ e confira a transição para PUBLICADO. Teste também uma routing key sem binding em ambiente isolado; não deve marcar PUBLICADO.
6. Envie uma resposta inválida e confira `monitor.eventos.erros`. Envie resposta válida após finalização e confira DLQ. Reinicie o monitor para validar persistência.

Consultas úteis:
```sql
SELECT id, routing_key, status, tentativas, ultimo_erro, publicado_em FROM eventos_outbox ORDER BY id;
SELECT * FROM eventos_recebidos;
SELECT resposta_id, atividade_id, aluno_id, enviada_em FROM respostas_recebidas;
SELECT atividade_id, aluno_id, correta, posicao, pontos FROM correcoes;
```

## 7. Validação feita na entrega e limites

- Revisão da sessão: o menu não contém seleção/troca de monitor; a identidade é lida uma vez e propagada às operações já existentes. O login real ainda não está disponível. A integração Maven e os testes com infraestrutura permanecem pendentes.

- Java 21: teste isolado `TesteRegraCorrecao.java` executado com `javac/java`; 9 verificações passaram. Rode novamente:
```bash
mkdir -p /tmp/monitor-teste
javac -d /tmp/monitor-teste realizacao-chamada-monitor/src/main/java/monitor/RegraCorrecao.java realizacao-chamada-monitor/tests/TesteRegraCorrecao.java
java -cp /tmp/monitor-teste TesteRegraCorrecao
```
- POM, fragmento JSON e YAML validados sintaticamente; teste do script de mesclagem verificou preservação de usuários e idempotência em um arquivo sintético.
- Não foi possível obter o repositório completo, Maven, dependências binárias, Docker/MySQL ou RabbitMQ neste ambiente. A compilação Maven e o teste de ponta a ponta não foram realizados. A integração depende de confirmar contratos de sala/monitor/aluno e as assinaturas da biblioteca compartilhada, conforme acima.
