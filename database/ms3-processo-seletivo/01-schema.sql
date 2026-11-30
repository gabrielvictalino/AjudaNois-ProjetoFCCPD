-- ---------------------------------------------------------------------
-- 1. CÓPIAS
-- Só mudam quando chega um evento do serviço dono (nunca por conta própria).
-- Sem chaves estrangeiras entre cópias: os eventos vêm de filas/serviços
-- diferentes e podem chegar fora de ordem.
-- ---------------------------------------------------------------------

-- Dono: MS1 (professor.*). Remoção lógica (ativo = FALSE).
CREATE TABLE IF NOT EXISTS professores (
    id    INT          PRIMARY KEY,
    nome  VARCHAR(150) NOT NULL,
    ativo BOOLEAN      NOT NULL DEFAULT TRUE
);

-- Dono: MS1 (aluno.*). Remoção lógica (ativo = FALSE).
CREATE TABLE IF NOT EXISTS alunos (
    id    INT          PRIMARY KEY,
    nome  VARCHAR(150) NOT NULL,
    ativo BOOLEAN      NOT NULL DEFAULT TRUE
);

-- Dono: MS2 (sala.*). professor_id é opcional no contrato do evento.
-- `versao` descarta atualização que chega atrasada; sala removida (ativo = FALSE) é definitiva.
CREATE TABLE IF NOT EXISTS salas (
    id             INT          PRIMARY KEY,
    nome           VARCHAR(150) NOT NULL,
    professor_id   INT          NULL,
    professor_nome VARCHAR(150) NULL,
    versao         INT          NOT NULL DEFAULT 0,
    ativo          BOOLEAN      NOT NULL DEFAULT TRUE
);

-- Dono: MS4 (inscricao.criada / inscricao.cancelada). O MS4 cria uma inscrição NOVA
-- (outro inscricao_id) quando o aluno se reinscreve, então CANCELADA é um estado final.
CREATE TABLE IF NOT EXISTS inscricoes (
    inscricao_id         BIGINT      PRIMARY KEY,
    aluno_id             INT         NOT NULL,
    processo_seletivo_id INT         NOT NULL,
    status               VARCHAR(20) NOT NULL,
    CONSTRAINT ck_inscricoes_status CHECK (status IN ('INSCRITO', 'CANCELADA')),
    INDEX idx_inscricoes_processo (processo_seletivo_id, aluno_id)
);

-- ---------------------------------------------------------------------
-- 2. DONO
-- Só o MS3 cria e altera estas tabelas. Mudou? Publica evento
-- (processo_seletivo.* e monitor.*).
-- ---------------------------------------------------------------------

-- max_vagas = quantos MONITORES o professor pode aceitar neste processo.
CREATE TABLE IF NOT EXISTS processos_seletivos (
    id           INT AUTO_INCREMENT PRIMARY KEY,
    sala_id      INT          NOT NULL,
    professor_id INT          NOT NULL,
    titulo       VARCHAR(200) NOT NULL,
    max_vagas    INT          NOT NULL,
    status       VARCHAR(20)  NOT NULL DEFAULT 'ABERTO',
    CONSTRAINT ck_processos_status CHECK (status IN ('ABERTO', 'ENCERRADO')),
    CONSTRAINT ck_processos_vagas  CHECK (max_vagas > 0),
    CONSTRAINT fk_processos_sala      FOREIGN KEY (sala_id)      REFERENCES salas (id),
    CONSTRAINT fk_processos_professor FOREIGN KEY (professor_id) REFERENCES professores (id)
);

-- Um aluno é monitor de uma sala no máximo uma vez (PK), mesmo que haja vários processos nela.
-- processo_seletivo_id guarda de qual processo ele saiu (e conta as vagas desse processo).
CREATE TABLE IF NOT EXISTS monitores (
    aluno_id             INT NOT NULL,
    sala_id              INT NOT NULL,
    processo_seletivo_id INT NOT NULL,
    PRIMARY KEY (aluno_id, sala_id),
    CONSTRAINT fk_monitores_processo FOREIGN KEY (processo_seletivo_id) REFERENCES processos_seletivos (id),
    CONSTRAINT fk_monitores_aluno    FOREIGN KEY (aluno_id)             REFERENCES alunos (id)
);

-- ---------------------------------------------------------------------
-- 3. MENSAGERIA
-- ---------------------------------------------------------------------

-- Saída: o evento é gravado aqui na MESMA transação da alteração do dado.
CREATE TABLE IF NOT EXISTS eventos_outbox (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    exchange_name VARCHAR(120) NOT NULL,
    routing_key VARCHAR(120) NOT NULL,
    payload TEXT NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDENTE',
    tentativas INT NOT NULL DEFAULT 0,
    ultimo_erro VARCHAR(500),
    criado_em TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    publicado_em TIMESTAMP NULL,
    INDEX idx_outbox_pendentes (status, id)
);

-- Entrada: guarda o messageId de cada evento já aplicado, na MESMA transação
-- que atualiza a cópia. Se o RabbitMQ reentregar, o duplicado é ignorado.
CREATE TABLE IF NOT EXISTS eventos_recebidos (
    message_id  VARCHAR(191) COLLATE utf8mb4_bin PRIMARY KEY,
    routing_key VARCHAR(120) NOT NULL,
    recebido_em TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);
