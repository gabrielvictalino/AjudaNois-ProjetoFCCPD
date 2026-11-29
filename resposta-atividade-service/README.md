# MS6 — Respostas de atividades

Serviço Java 21 com API HTTP, MySQL próprio e comunicação assíncrona pelo RabbitMQ. A API usa o servidor HTTP do JDK. Dois workers independentes recebem eventos e publicam a outbox a cada dois segundos. Nenhum deles depende de uma sessão ou requisição aberta.

## Execução

Na raiz do repositório:

```bash
docker compose up -d --build aluno
docker compose logs -f aluno
```

Esse comando inicia somente o MS6 e suas dependências. O MS5 e os demais produtores são executados separadamente. O broker usa `admin`/`admin` no ambiente local; a topologia e as permissões correspondentes estão em `rabbitmq/definitions.json`.

Se o RabbitMQ já estiver em execução com uma configuração anterior, importe a topologia antes de usar o MS6:

```bash
docker compose exec rabbitmq rabbitmqctl import_definitions /etc/rabbitmq/definitions.json
```

A API atende em `http://localhost:8086`. Os IDs de alunos nos caminhos representam a identidade de desenvolvimento. Não há autenticação nesta implementação; a integração com o serviço de login fica para outro trabalho.

## Testes unitários

Na raiz do repositório, com Java 21 e Maven:

```bash
mvn -pl resposta-atividade-service -am test
```

A suíte usa JUnit 5 e Mockito, sem precisar iniciar MySQL, RabbitMQ ou um servidor HTTP real. JDBC, canais RabbitMQ, agendadores e requisições HTTP são simulados. Os construtores públicos de produção continuam usando as dependências reais.

| Classe de teste | Responsabilidade |
| --- | --- |
| `AtividadeRepositoryTest` | Commit conjunto de resposta, itens e outbox; rollback se o evento não puder ser salvo; nenhuma nova publicação quando o banco recusar uma entrega duplicada. |
| `EventoRepositoryTest` | Aplicação transacional de evento externo nas cópias locais e rollback de atualização parcial para permitir reentrega. |
| `MensageriaTest` | ACK após persistência, rejeição de eventos inválidos, reentrega, reconexão, confirmações e mensagens sem rota. |
| `ApiTest` | Entrega aceita como pendente (`202`) e indisponibilidade de persistência (`503`). |

O foco da suíte é a arquitetura distribuída: persistência local, publicação assíncrona e recuperação de falhas. Validações detalhadas de formulários, limites de texto, CRUD e variações de rotas não fazem parte destes testes.

Esses testes verificam o comportamento do código isoladamente. As restrições reais do MySQL e o roteamento em um broker continuam dependendo da verificação integrada descrita ao final deste documento.

## API

| Método | Caminho | Comportamento |
| --- | --- | --- |
| GET | `/health` | Verifica que a API está ativa; não verifica as dependências. |
| GET | `/alunos/{aluno}/salas` | Lista as salas vinculadas ao aluno. |
| GET | `/alunos/{aluno}/salas/{sala}/atividades` | Lista atividades, entregas e resultados da sala para o aluno. |
| GET | `/alunos/{aluno}/atividades/{atividade}` | Retorna questões, entrega, resultado e estado de publicação. |
| POST | `/alunos/{aluno}/atividades/{atividade}/respostas` | Registra uma entrega definitiva e o evento na mesma transação. |

Exemplos de consultas:

```bash
curl http://localhost:8086/alunos/11/salas
curl http://localhost:8086/alunos/11/salas/4/atividades
curl http://localhost:8086/alunos/11/atividades/1
```

Envie um objeto `respostas` com os IDs reais das questões e os textos, com até 500 caracteres cada. Todas as questões da atividade devem estar presentes; um texto vazio representa uma questão deixada em branco.

```bash
curl -X POST http://localhost:8086/alunos/11/atividades/1/respostas \
  -H 'Content-Type: application/json' \
  -d '{"respostas":{"7":"Busca em largura","8":"Busca em profundidade"}}'
```

No PowerShell, use `curl.exe`; para enviar o corpo sem problemas de escape, também é possível salvar o JSON em um arquivo e usar `--data-binary @respostas.json`. No Postman, selecione Body → raw → JSON com o mesmo conteúdo.

A resposta HTTP `202` informa que a entrega foi persistida localmente:

```json
{"resposta_id":"1b499b5d-6627-45fd-980b-1410b87561bb","status_envio":"PENDENTE"}
```

Consulte novamente o detalhe da atividade para acompanhar `status_envio`. `PUBLICADO` significa aceitação e roteamento pelo broker; não confirma aceite nem correção pelo MS5. O resultado aparece em `atividade.correta`, `atividade.pontos` e `atividade.posicao` quando chegar `correcao.realizada`.

Entradas inválidas retornam `400`, atividade inacessível retorna `404`, segunda entrega retorna `409`, e falhas de banco retornam `503`. O aluno precisa existir e ter vínculo local com a sala tanto na consulta quanto na transação de envio.

## Mensagens

Exchange topic `ajudanois.eventos`. Fila durável do MS6: `aluno.respostas.eventos`. Os bindings estão em `rabbitmq/definitions.json`.

| Evento recebido | Campos utilizados |
| --- | --- |
| `aluno.criado`, `aluno.atualizado` | `id`, `nome` |
| `aluno.removido` | `id` |
| `sala.criada`, `sala.atualizada` | `id`, `nome` |
| `sala.removida` | `id` |
| `matricula.criada`, `matricula.confirmada`, `matricula.atualizada` | `aluno_id`, `sala_id` |
| `matricula.removida`, `matricula.cancelada` | `aluno_id`, `sala_id` |
| `atividade.criada` | `id`, `sala_id`, `questoes`: objetos com `id`, `enunciado`, `pontuacao` |
| `correcao.realizada` | `resposta_id`, `atividade_id`, `aluno_id`, `correta`, `posicao`, `pontos` |

Os eventos seguem os contratos já presentes em `realizacao-chamada-aluno-login/README.md` e `realizacao-chamada-monitor-login/README.md`. Campos adicionais como `monitor_id`, `data_envio` e `enviada_em` nas mensagens recebidas podem ser enviados pelos produtores; não são armazenados se não fizerem parte do schema atual. Gabaritos não são persistidos pelo MS6. Eventos de vínculo são consumidos sem pressupor um oitavo serviço.

O evento publicado usa routing key `resposta.enviada`, ligada à fila `monitor.eventos`:

```json
{
  "resposta_id": "1b499b5d-6627-45fd-980b-1410b87561bb",
  "atividade_id": 1,
  "aluno_id": 11,
  "enviada_em": "2026-11-29T12:00:00.120Z",
  "respostas": {"7": "Busca em largura", "8": "Busca em profundidade"}
}
```

O UUID e o horário UTC são gerados pelo serviço. O `messageId` AMQP é `ms6-resposta-<UUID>` e permanece igual nas novas tentativas. O corpo é JSON em UTF-8, com `deliveryMode=2`, `mandatory=true` e publisher confirms com timeout de cinco segundos. Um evento sem rota permanece pendente na outbox.

## Persistência e recuperação

O serviço usa exclusivamente `database/ms6-respostas/01-schema.sql`. Não aplica o SQL alternativo da implementação anterior e não cria tabelas ou colunas ao iniciar.

- `respostas`, `itens_resposta` e `eventos_outbox` são gravadas no mesmo commit. A restrição única por aluno/atividade impede entregas simultâneas duplicadas.
- O consumidor confirma ACK apenas depois de confirmar a transação local. Falhas temporárias devolvem a mensagem à fila; o próximo ciclo ocorre após dois segundos.
- A outbox só recebe `PUBLICADO` após confirmação do broker e verificação de roteamento. Se houver falha depois da publicação e antes dessa atualização, o evento pode ser reenviado com o mesmo identificador.
- O schema não tem tabela de eventos recebidos. A idempotência é feita pelas chaves naturais e operações de atualização, inserção ou exclusão repetíveis. Reentregar o mesmo evento não cria novas linhas. Isso não equivale a controlar versões: eventos antigos intercalados com atualizações novas não são detectados.
- Remover aluno ou sala marca a cópia local como inativa e exclui suas matrículas na mesma transação, preservando o histórico. Consultas e entregas exigem aluno e sala ativos. Matrículas e atualizações recebidas enquanto a entidade está inativa são descartadas com ACK, sem reaplicação futura.
- `aluno.criado` pode reativar o mesmo ID, seguindo o recadastro permitido pelo MS1, mas não recupera matrículas removidas ou descartadas. A remoção de sala é definitiva enquanto o serviço de salas não estiver implementado: nem `sala.criada` reativa um ID removido. Apenas o schema inicial foi alterado; o volume local deve ser recriado, sem migrations.
- O schema não tem estado de encerramento de atividade. O MS6 não assina `atividade.finalizada`; o MS5 decide sobre respostas recebidas após o encerramento.
- As cópias são eventualmente consistentes. Não há leitura direta dos bancos de outros serviços. Crie as filas antes de publicar os dados iniciais; dados anteriores precisam ser republicados pelos produtores.

Mensagens inválidas são rejeitadas e encaminhadas para `aluno.respostas.eventos.erros`. Falhas de dependências não são tratadas como mensagens inválidas. Para reprocessar uma mensagem da fila de erros após corrigir a causa, use a interface de gerenciamento em `http://localhost:15672`: consulte a mensagem sem removê-la, obtenha o evento original em `headers.x-death[].routing-keys`, publique o corpo na exchange `ajudanois.eventos` com essa routing key, `message_id` original, `content_type=application/json` e `delivery_mode=2`. Remova a mensagem da fila de erros somente após confirmar que a republicação foi roteada e processada. A republicação também alcança outras filas interessadas naquele evento.

## Configuração

| Variável | Padrão fora do Compose |
| --- | --- |
| `HTTP_PORT` | `8086` |
| `DB_URL` | MySQL em `localhost:3316/respostas_db`, sessão UTC e timeouts configurados |
| `DB_USER` | `respostas` |
| `DB_PASSWORD` | `senha` |
| `RABBITMQ_HOST` | `rabbitmq` |
| `RABBITMQ_PORT` | `5672` |
| `RABBITMQ_USER` | `admin` |
| `RABBITMQ_PASSWORD` | `admin` |
| `RABBITMQ_VHOST` | `/` |

O Compose configura os endereços internos dos containers. Para executar o JAR no host, defina `RABBITMQ_HOST=localhost` e use o separador de classpath do sistema (`;` no Windows, `:` no Linux):

```bash
mvn -pl resposta-atividade-service -am package -Dmaven.test.skip=true
java -cp 'resposta-atividade-service/target/resposta-atividade-service-1.0.jar:resposta-atividade-service/target/dependency/*' respostas.Main
```

## Verificação realizada

O módulo e suas dependências foram compilados e a imagem foi construída. Em containers temporários de MySQL e RabbitMQ, foram conferidos por chamadas HTTP: recebimento das cópias, entrega `202`, segunda entrega `409`, payload inválido `400`, consulta de resultado, reentrega de correção sem duplicar linhas, encaminhamento de evento inválido à fila de erros e publicação de uma entrega pendente após reiniciar o broker. Os eventos dos outros serviços foram publicados como exemplos; o MS5 não foi executado nessa verificação.

A compilação do repositório inteiro ainda falha no cliente legado, em `cliente/src/main/java/cliente/Cliente.java:49`, que chama um construtor de `entidades.Atividade` com assinatura incompatível. O comando com `-pl resposta-atividade-service -am` e o Dockerfile do MS6 compilam somente os módulos necessários e não dependem desse cliente.
