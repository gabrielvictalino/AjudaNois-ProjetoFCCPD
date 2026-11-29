# AjudaNois — realização de atividades pelo aluno (MS6)

## Instalação
Copie `realizacao-chamada-aluno/` para a raiz do projeto e acrescente `<module>realizacao-chamada-aluno</module>` ao POM pai (atividade:ajudanois:1.0). Se já houver módulo com esse nome, substitua-o após backup; não mantenha dois módulos de mesmo artifactId. O cliente antigo pode permanecer separado.

O Dockerfile empacota o JAR 1.0-SNAPSHOT e target/dependency. O docker-compose.yml incluído é baseado no Compose fornecido anteriormente, com monitor e aluno, e reutiliza os oito bancos e volumes. Se houver alterações locais, incorpore apenas o bloco `aluno`. Não há Compose dentro do módulo.

Copie `database/ms6-respostas/90-aluno-integracao.sql` para o diretório correspondente na raiz. O DDL original do MS6 não foi fornecido; este complemento cria projeções com prefixo `aluno_`, sem apagar tabelas existentes. A tabela eventos_outbox deve possuir exatamente as colunas do padrão anterior; confira SHOW CREATE TABLE se já existir. Isso não migra registros de tabelas antigas automaticamente. Para volume existente, aplique explicitamente (faça backup):

```
docker compose exec -T db-respostas sh -c 'mysql -u"$MYSQL_USER" -p"$MYSQL_PASSWORD" "$MYSQL_DATABASE"' < database/ms6-respostas/90-aluno-integracao.sql
```

Mescle a topologia no definitions central (depois de incorporar a topologia do monitor):
```
python3 integracao/mesclar_definitions.py rabbitmq/definitions.json rabbitmq/definitions.novo.json
mv rabbitmq/definitions.novo.json rabbitmq/definitions.json
docker compose up -d --force-recreate rabbitmq
mvn clean install -pl realizacao-chamada-aluno -am
docker compose run --rm --build -e ALUNO_ID=11 aluno
```
`integracao/Publicador.java` é referência da biblioteca compartilhada já usada pelo monitor; não crie uma segunda classe dentro do módulo. Necessita `mensageria.ConexaoRabbitMQ.conectar()` e `Publicador(Channel)` com método `publicar(String id,String exchange,String routingKey,String payload)` com confirmações e mandatory. Confira host rabbitmq e credenciais do broker. ALUNO_ID é provisório para desenvolvimento, não autenticação; o futuro login deve fornecer uma identidade verificada. Não existe opção de troca de aluno.

## Eventos (exchange topic ajudanois.eventos)
Fila durável `aluno.respostas.eventos`, compartilhada pelo serviço inteiro; DLQ `aluno.respostas.eventos.erros`. O consumidor persiste eventos de todos os alunos, não apenas da sessão aberta. Mensagens precisam de messageId globalmente único.

| Routing key | Payload |
|---|---|
| aluno.criado / aluno.atualizado | {"id":11,"nome":"Ana"} |
| aluno.removido | {"id":11} |
| sala.criada / sala.atualizada | {"id":4,"nome":"Grafos"} |
| sala.removida | {"id":4} |
| matricula.criada / matricula.confirmada / matricula.atualizada | {"aluno_id":11,"sala_id":4} |
| matricula.removida / matricula.cancelada | {"aluno_id":11,"sala_id":4} |
| atividade.criada | {"id":1,"sala_id":4,"monitor_id":10,"data_envio":"2026-11-28T23:00:00Z","questoes":[{"id":7,"enunciado":"O que é BFS?","pontuacao":1.00}]} |
| atividade.finalizada | {"id":1,"sala_id":4,"monitor_id":10,"total_correcoes":1} |
| correcao.realizada | {"atividade_id":1,"sala_id":4,"monitor_id":10,"aluno_id":11,"resposta_id":"1b499b5d-6627-45fd-980b-1410b87561bb","enviada_em":"2026-11-28T23:00:00.120Z","correta":true,"posicao":1,"pontos":1.00} |

Publicação `resposta.enviada`: {"resposta_id":"1b499b5d-6627-45fd-980b-1410b87561bb","atividade_id":1,"aluno_id":11,"enviada_em":"2026-11-28T23:00:00.120Z","respostas":{"7":"Busca em largura"}}. O UUID e o instante são gerados pelo serviço, nunca pelo aluno. Os contratos de atividade/correção/resposta foram conferidos no código anterior do monitor. Os contratos de matrícula são propostas a alinhar com MS8; não recebemos o código dele. A fila precisa existir antes de eventos antigos serem publicados; para instalações existentes é necessário replay ou carga inicial das projeções.

## Funcionamento
Main é uma sessão de terminal com identidade fixa. Lista somente salas com perfil, sala e matrícula ativos. Lista atividades da sala, mostra enunciados e pesos, aceita uma resposta definitiva por aluno/atividade. Verifica matrícula e encerramento novamente na transação de envio. Registra resposta e outbox no mesmo commit. Exibe resultado, pontos, posição e status da publicação. A publicação não confirma processamento pelo monitor. O gabarito não é recebido nem persistido.

MensageriaAluno possui dois executores: recepção (1 s) e publicação (2 s). Cada um usa seu canal. Recepção confirma ACK após commit da alteração e ID de deduplicação; erros de validação vão para DLQ e falhas temporárias são reenfileiradas. Publicação usa Publisher Confirms e mandatory; só marca PUBLICADO depois de sucesso. Falha mantém PENDENTE. O lote para na primeira falha. Pode haver duplicatas após falhas; o monitor usa UUID para deduplicar.

## Testes manuais
1. Publicar aluno, sala e matrícula com messageId distintos e consultar menu R. Outra sala não deve aparecer.
2. Criar atividade pelo monitor e verificar que aparece na sala. Responder e verificar aluno_respostas e eventos_outbox.
3. Parar RabbitMQ antes de confirmar resposta a atividade já recebida; verificar PENDENTE. Religar broker e verificar PUBLICADO. Reiniciar aluno para testar recuperação.
4. Corrigir e finalizar atividade pelo monitor; verificar resultado/pontos no aluno. Reentregar mesmo evento e verificar ausência de duplicação. Tentar responder novamente e verificar bloqueio.
5. Cancelar matrícula e confirmar que a sala não aparece. Testar JSON inválido e DLQ.

## Limites
Uma instância publicadora e uma sessão de terminal por serviço no desenho atual; sair encerra workers. Para múltiplas sessões reais, separar frontend autenticado do worker permanente; não iniciar vários publicadores concorrentes sem reserva de outbox. Não existe garantia de ordem entre produtores independentes, nem sincronização retroativa automática. Encerramento concorrente no monitor pode rejeitar resposta em trânsito (DLQ); é necessário futuro protocolo de fechamento/aceitação para notificar aluno. Posição é calculada pelo monitor, não pelo cliente. Não há evento de confirmação de recebimento pelo monitor; PUBLICADO significa aceitação e roteamento pelo broker. A fila recebe correções de todos os alunos; terminal filtra resultados, mas credenciais/controle de acesso do broker e banco são necessários em produção. Não foi compilado ou executado com Maven/MySQL/RabbitMQ neste ambiente.
